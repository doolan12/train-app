package com.doolan.train.coach

import com.doolan.train.macros.MacroTargets
import com.doolan.train.training.Program
import com.doolan.train.training.RunProgram
import com.doolan.train.training.SessionKind
import com.doolan.train.training.WeekPlan
import com.doolan.train.training.WeekPlanner
import com.doolan.train.training.formatKm
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs
import kotlin.math.roundToInt

/** A change the coach suggests. Nothing happens until the user taps Apply. */
sealed interface CoachAction {
    data class SwapExercise(val day: String?, val from: String, val to: String) : CoachAction
    data class SetTargets(val targets: MacroTargets) : CoachAction
    data class ChangeRun(val week: Int, val run: Int, val km: Double) : CoachAction
    /** Days are 1 = Monday … 7 = Sunday. */
    data class MoveDay(val from: Int, val to: Int) : CoachAction
    /** Monday to Sunday; null = rest. */
    data class SetWeek(val days: List<SessionKind?>) : CoachAction
}

/** What the app holds now, for checking and applying a change. */
data class AppState(
    val program: Program?,
    val week: WeekPlan?,
    val runPlan: RunProgram?,
    val targets: MacroTargets?,
)

/** A checked change: the new versions of whatever it touches. */
data class Change(
    val summary: String,
    val program: Program? = null,
    val week: WeekPlan? = null,
    val runPlan: RunProgram? = null,
    val targets: MacroTargets? = null,
)

/** Either a change ready to apply, or the reason it can't be. */
data class Prepared(val change: Change? = null, val problem: String? = null)

object CoachActions {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val TAG = Regex("<actions>(.*?)</actions>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

    /** Splits a reply into the text to show and the raw actions JSON (if any). */
    fun split(reply: String): Pair<String, String?> {
        val m = TAG.find(reply) ?: return reply.trim() to null
        val text = reply.removeRange(m.range).trim()
        return text to m.groupValues[1].trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    }

    fun parse(raw: String?): List<CoachAction> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: return emptyList()
        val list = when (arr) {
            is JsonArray -> arr.toList()
            is JsonObject -> listOf(arr)
            else -> emptyList()
        }
        return list.mapNotNull { (it as? JsonObject)?.let(::one) }
    }

    private fun one(o: JsonObject): CoachAction? = when (o.str("type")?.lowercase()) {
        "swap_exercise" -> {
            val from = o.str("from")
            val to = o.str("to")
            if (from == null || to == null) null else CoachAction.SwapExercise(o.str("day")?.takeIf { it != "null" }, from, to)
        }
        "set_targets" -> {
            val c = o.num("calories")
            val p = o.num("protein")
            val f = o.num("fat")
            val carbs = o.num("carbs")
            if (c == null || p == null || f == null || carbs == null) null
            else CoachAction.SetTargets(MacroTargets(c.roundToInt(), p.roundToInt(), f.roundToInt(), carbs.roundToInt()))
        }
        "change_run" -> {
            val w = o.num("week")?.toInt()
            val r = o.num("run")?.toInt()
            val km = o.num("km")
            if (w == null || r == null || km == null) null else CoachAction.ChangeRun(w, r, km)
        }
        "move_day" -> {
            val from = dayNumber(o.str("from"))
            val to = dayNumber(o.str("to"))
            if (from == null || to == null) null else CoachAction.MoveDay(from, to)
        }
        "set_week" -> {
            val days = (o["days"] as? JsonArray)?.map { (it as? JsonPrimitive)?.content }
            if (days == null || days.size != 7) null
            else {
                val kinds = days.map { kind(it) }
                if (kinds.any { it == Bad }) null else CoachAction.SetWeek(kinds.map { (it as Known).kind })
            }
        }
        else -> null
    }

    private sealed interface KindResult
    private data class Known(val kind: SessionKind?) : KindResult
    private data object Bad : KindResult

    private fun kind(text: String?): KindResult {
        val t = text?.lowercase()?.replace('_', ' ')?.trim() ?: return Known(null)
        return when {
            t.isEmpty() || t == "null" || t.startsWith("rest") || t == "off" -> Known(null)
            t.contains("weight") || t.contains("lift") || t.contains("gym") -> Known(SessionKind.LIFT)
            t.contains("long") -> Known(SessionKind.LONG_RUN)
            t.contains("hard") || t.contains("quality") || t.contains("tempo") || t.contains("interval") -> Known(SessionKind.QUALITY_RUN)
            t.contains("easy") || t == "run" -> Known(SessionKind.EASY_RUN)
            else -> Bad
        }
    }

    /** "Mon", "monday", "3" → 1…7. */
    fun dayNumber(text: String?): Int? {
        val t = text?.trim()?.lowercase() ?: return null
        t.toIntOrNull()?.let { return it.takeIf { n -> n in 1..7 } }
        if (t.length < 3) return null
        val i = WeekPlanner.DAY_NAMES.indexOfFirst { it.lowercase().startsWith(t.take(3)) }
        return if (i >= 0) i + 1 else null
    }

    /**
     * Checks [action] against the app as it is now and builds the change.
     * [findExercise] turns a name into a library exercise id; [name] turns an id into its name.
     */
    fun prepare(
        action: CoachAction,
        state: AppState,
        findExercise: (String) -> String?,
        name: (String) -> String,
    ): Prepared = when (action) {
        is CoachAction.SwapExercise -> swap(action, state, findExercise, name)
        is CoachAction.SetTargets -> targets(action.targets)
        is CoachAction.ChangeRun -> changeRun(action, state)
        is CoachAction.MoveDay -> moveDay(action, state)
        is CoachAction.SetWeek -> setWeek(action, state)
    }

    private fun swap(a: CoachAction.SwapExercise, s: AppState, find: (String) -> String?, name: (String) -> String): Prepared {
        val program = s.program ?: return Prepared(problem = "You don't have a weights programme yet.")
        val ids = program.days.flatMap { d -> d.slots.map { it.exerciseId } }.distinct()
        val fromId = matchName(a.from, ids, name)
            ?: return Prepared(problem = "\"${a.from}\" isn't in your programme.")
        val toId = find(a.to) ?: return Prepared(problem = "Couldn't find \"${a.to}\" in the exercise library.")
        if (toId == fromId) return Prepared(problem = "That's the same exercise.")
        val having = program.days.filter { d -> d.slots.any { it.exerciseId == fromId } }
        val dayFilter = a.day?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val chosen = having.filter { d ->
            dayFilter == null || d.name.lowercase().contains(dayFilter) || dayFilter.contains(d.name.lowercase())
        }.ifEmpty { having }
        val names = chosen.map { it.name }.toSet()
        val updated = program.copy(
            days = program.days.map { d ->
                if (d.name !in names) d
                else d.copy(slots = d.slots.map { if (it.exerciseId == fromId) it.copy(exerciseId = toId) else it })
            },
        )
        val where = if (chosen.size == having.size) "" else " on ${names.joinToString()}"
        return Prepared(Change("Swap ${name(fromId)} for ${name(toId)}$where", program = updated))
    }

    /** Exact name match first, then the shortest name containing the text. */
    fun matchName(text: String, ids: List<String>, name: (String) -> String): String? {
        val t = text.trim().lowercase()
        if (t.isEmpty()) return null
        ids.firstOrNull { name(it).lowercase() == t || it.lowercase() == t }?.let { return it }
        return ids.filter { name(it).lowercase().contains(t) || t.contains(name(it).lowercase()) }
            .minByOrNull { name(it).length }
    }

    private fun targets(t: MacroTargets): Prepared {
        if (t.calories !in 1000..6000) return Prepared(problem = "${t.calories} kcal is outside a safe range, so it can't be applied.")
        if (t.proteinG !in 30..400 || t.fatG !in 20..300 || t.carbsG !in 0..900) {
            return Prepared(problem = "Those macros look wrong, so they can't be applied.")
        }
        val fromMacros = t.proteinG * 4 + t.fatG * 9 + t.carbsG * 4
        if (abs(fromMacros - t.calories) > t.calories * 0.15) {
            return Prepared(problem = "The macros add up to $fromMacros kcal, not ${t.calories}. Ask the coach to fix them.")
        }
        return Prepared(
            Change(
                "Set targets: ${t.calories} kcal, protein ${t.proteinG} g, fat ${t.fatG} g, carbs ${t.carbsG} g",
                targets = t,
            ),
        )
    }

    private fun changeRun(a: CoachAction.ChangeRun, s: AppState): Prepared {
        val plan = s.runPlan ?: return Prepared(problem = "You don't have a running plan yet.")
        val week = plan.weeks.getOrNull(a.week - 1) ?: return Prepared(problem = "Week ${a.week} isn't in your running plan.")
        val run = week.runs.getOrNull(a.run - 1) ?: return Prepared(problem = "Week ${a.week} doesn't have a run ${a.run}.")
        if (a.km !in 0.5..60.0) return Prepared(problem = "${formatKm(a.km)} km doesn't look right.")
        val km = (a.km * 2).roundToInt() / 2.0
        val runs = week.runs.toMutableList().also { it[a.run - 1] = run.copy(distanceKm = km) }
        val newWeek = week.copy(runs = runs, totalKm = runs.sumOf { it.distanceKm })
        val weeks = plan.weeks.toMutableList().also { it[a.week - 1] = newWeek }
        return Prepared(
            Change(
                "Week ${a.week}: ${run.type.label} ${formatKm(run.distanceKm)} km → ${formatKm(km)} km",
                runPlan = plan.copy(weeks = weeks),
            ),
        )
    }

    private fun moveDay(a: CoachAction.MoveDay, s: AppState): Prepared {
        val week = s.week ?: return Prepared(problem = "Plan your week first on the Week tab.")
        if (a.from == a.to) return Prepared(problem = "That's the same day.")
        val from = week.days.first { it.dayOfWeek == a.from }
        val to = week.days.first { it.dayOfWeek == a.to }
        val fromKind = from.kind ?: return Prepared(problem = "${dayName(a.from)} is already a rest day.")
        val days = week.days.map { d ->
            when (d.dayOfWeek) {
                a.from -> d.copy(kind = to.kind, liftOrder = to.liftOrder, runIndex = to.runIndex, available = d.available || to.kind != null)
                a.to -> d.copy(kind = fromKind, liftOrder = from.liftOrder, runIndex = from.runIndex, available = true)
                else -> d
            }
        }
        val toKind = to.kind
        val summary = if (toKind == null) {
            "Move ${fromKind.label} from ${dayName(a.from)} to ${dayName(a.to)}"
        } else {
            "Swap ${dayName(a.from)} (${fromKind.label}) with ${dayName(a.to)} (${toKind.label})"
        }
        return Prepared(Change(summary, week = week.copy(days = days)))
    }

    private fun setWeek(a: CoachAction.SetWeek, s: AppState): Prepared {
        val week = s.week ?: return Prepared(problem = "Plan your week first on the Week tab.")
        val order = WeekPlanner.runKinds(week.runsPerWeek)
        val lifts = a.days.count { it == SessionKind.LIFT }
        val runs = a.days.filterNotNull().filter { it != SessionKind.LIFT }.sortedBy { it.ordinal }
        if (lifts != week.liftDays || runs != order.sortedBy { it.ordinal }) {
            return Prepared(
                problem = "That changes how many sessions you do. Use \"Re-plan my week\" on the Week tab for that.",
            )
        }
        var liftOrder = 0
        val days = a.days.mapIndexed { i, k ->
            val old = week.days.first { it.dayOfWeek == i + 1 }
            old.copy(
                kind = k,
                available = old.available || k != null,
                liftOrder = if (k == SessionKind.LIFT) liftOrder++ else null,
                runIndex = k?.let { order.indexOf(it) }?.takeIf { it >= 0 },
            )
        }
        val summary = "New week: " + a.days.mapIndexed { i, k -> "${dayName(i + 1).take(3)} ${k?.label ?: "rest"}" }.joinToString(", ")
        return Prepared(Change(summary, week = week.copy(days = days)))
    }

    private fun dayName(n: Int) = WeekPlanner.DAY_NAMES[n - 1]

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.content
    private fun JsonObject.num(key: String): Double? = (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull()
}
