@file:OptIn(ExperimentalMaterial3Api::class)

package com.doolan.train.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.doolan.train.coach.ChatMessage
import com.doolan.train.coach.CoachApi
import com.doolan.train.coach.CoachException
import com.doolan.train.coach.DayPlan
import com.doolan.train.coach.MealPlan
import com.doolan.train.coach.MealPlanner
import com.doolan.train.coach.PlannedFood
import com.doolan.train.data.CoachStore
import com.doolan.train.data.FoodStore
import com.doolan.train.data.TrainingStore
import com.doolan.train.food.AustralianFoods
import com.doolan.train.food.FoodApi
import com.doolan.train.food.FoodApiException
import com.doolan.train.food.FoodEntry
import com.doolan.train.food.FoodMath
import com.doolan.train.food.Meal
import com.doolan.train.macros.MacroTargets
import com.doolan.train.training.RunPlanner
import com.doolan.train.training.SessionKind
import com.doolan.train.training.formatKm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private val DAY_LABEL = DateTimeFormatter.ofPattern("EEE d")
private val DAY_LONG = DateTimeFormatter.ofPattern("EEEE d MMM")

/** What training is planned for [day], in words, or null. */
private fun trainingOn(day: LocalDate, trainingStore: TrainingStore): String? {
    val week = trainingStore.loadWeekPlan() ?: return null
    val planned = week.days.firstOrNull { it.dayOfWeek == day.dayOfWeek.value } ?: return null
    val kind = planned.kind
    return when (kind) {
        null -> "rest day"
        SessionKind.LIFT -> {
            val days = trainingStore.loadProgram()?.days.orEmpty()
            "weights" + if (days.isEmpty()) "" else " (${days[(planned.liftOrder ?: 0) % days.size].name})"
        }
        else -> {
            val plan = trainingStore.loadRunProgram()
            val run = plan?.let {
                val wk = RunPlanner.weekNumber(it, day).coerceIn(1, it.weeks.size)
                planned.runIndex?.let { i -> it.weeks[wk - 1].runs.getOrNull(i) }
            }
            run?.let { "${it.type.label.lowercase()}, ${formatKm(it.distanceKm)} km" } ?: kind.label.lowercase()
        }
    }
}

private fun n(d: Double) = d.roundToInt().toString()

/**
 * Plans one day or a whole week of meals with the AI.
 * [onSave] adds the entries to the diary, first removing any already logged for the (date, meal) pairs in the set.
 */
@Composable
fun MealPlanScreen(
    day: LocalDate,
    entries: List<FoodEntry>,
    targets: MacroTargets?,
    foodStore: FoodStore,
    trainingStore: TrainingStore,
    onBack: () -> Unit,
    onSave: (List<FoodEntry>, Set<Pair<String, Meal>>) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val coach = remember { CoachStore(context) }
    val scope = rememberCoroutineScope()

    val dayEntries = entries.filter { it.date == day.toString() }
    val eaten = FoodMath.total(dayEntries)
    val emptyMeals = Meal.entries.filter { m -> dayEntries.none { it.meal == m } }
    val canPlanRest = dayEntries.isNotEmpty() && emptyMeals.isNotEmpty()

    var days by remember { mutableStateOf(foodStore.loadMealWeek()) }
    var weekMode by remember { mutableStateOf(days.size > 1) }
    var selected by remember {
        mutableIntStateOf(days.indexOfFirst { it.date == day.toString() }.coerceAtLeast(0))
    }
    var restOnly by remember { mutableStateOf(canPlanRest) }
    var prefs by remember { mutableStateOf(foodStore.mealPrefs) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var requestId by remember { mutableIntStateOf(0) }
    var attempt by remember { mutableIntStateOf(0) }
    var showShopping by remember { mutableStateOf(false) }
    var pendingSave by remember { mutableStateOf<List<DayPlan>?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    fun update(list: List<DayPlan>) {
        days = list
        foodStore.saveMealWeek(list)
    }

    val weekDates = (0L..6L).map { day.plusDays(it).toString() }
    val singleMeals = if (restOnly && !weekMode) emptyMeals else Meal.entries
    val singleTarget: MacroTargets? = targets?.let { t ->
        if (weekMode || !restOnly) {
            t
        } else {
            MacroTargets(
                calories = max(0, (t.calories - eaten.kcal).roundToInt()),
                proteinG = max(0, (t.proteinG - eaten.protein).roundToInt()),
                fatG = max(0, (t.fatG - eaten.fat).roundToInt()),
                carbsG = max(0, (t.carbsG - eaten.carbs).roundToInt()),
            )
        }
    }

    /** One AI call for [meals] on [date]. Throws with a readable message if it fails. */
    suspend fun ask(target: MacroTargets, meals: List<Meal>, date: LocalDate, avoid: List<String>, myRequest: Int): MealPlan {
        attempt++
        val result = CoachApi.chatDetailed(
            coach.baseUrl,
            coach.apiKey,
            coach.model,
            MealPlanner.systemPrompt(target, meals, prefs, trainingOn(date, trainingStore), avoid),
            listOf(ChatMessage("user", "Plan my meals for ${date.format(DAY_LONG)}. Make it different from any earlier plan (try $attempt).")),
            onAttempt = { m -> if (myRequest == requestId) status = (status?.substringBefore(" · ") ?: "") + " · asking $m" },
        )
        val parsed = MealPlanner.parsePlan(result.text)
            ?: throw CoachException("The AI's answer couldn't be read. Try again.")
        return MealPlanner.fitToCalories(parsed, target.calories).first
    }

    fun ready(): Boolean {
        error = when {
            targets == null -> "Set your targets first: tap Edit targets on the Food tab."
            !coach.isSetUp -> "Connect the AI first: Week tab, then Coach, then Settings."
            else -> null
        }
        return error == null
    }

    fun launchTask(block: suspend (Int) -> Unit) {
        foodStore.mealPrefs = prefs
        busy = true
        error = null
        notice = null
        val myRequest = ++requestId
        scope.launch {
            runCatching { block(myRequest) }.onFailure { if (myRequest == requestId) error = it.message ?: "Something went wrong." }
            if (myRequest == requestId) {
                busy = false
                status = null
            }
        }
    }

    /** Plans every day of the week that isn't planned yet, one day at a time. */
    fun planWeek(fresh: Boolean) {
        if (!ready()) return
        val t = targets ?: return
        var list = if (fresh) emptyList() else days.filter { it.date in weekDates }
        update(list)
        launchTask { myRequest ->
            for ((i, date) in weekDates.withIndex()) {
                if (list.any { it.date == date }) continue
                val d = LocalDate.parse(date)
                status = "Planning ${d.format(DAY_LONG)} (${i + 1} of 7)…"
                val plan = try {
                    ask(t, Meal.entries, d, MealPlanner.foodsElsewhere(list, date), myRequest)
                } catch (e: Exception) {
                    throw CoachException(
                        "Stopped at ${d.format(DAY_LONG)}: ${e.message} The days already planned are kept. " +
                            "Tap Finish the week to carry on.",
                    )
                }
                if (myRequest != requestId) return@launchTask
                list = (list + DayPlan(date, plan)).sortedBy { it.date }
                update(list)
                selected = list.indexOfFirst { it.date == date }
            }
        }
    }

    fun planOneDay() {
        if (!ready()) return
        val t = singleTarget ?: return
        when {
            singleMeals.isEmpty() -> { error = "Every meal already has food logged for this day."; return }
            t.calories < 100 -> { error = "There's almost nothing left to plan for today."; return }
        }
        launchTask { myRequest ->
            status = "Planning your meals…"
            val plan = ask(t, singleMeals, day, emptyList(), myRequest)
            if (myRequest != requestId) return@launchTask
            update(listOf(DayPlan(day.toString(), plan)))
            selected = 0
        }
    }

    fun redoDay(index: Int) {
        if (!ready()) return
        val t = (if (weekMode) targets else singleTarget) ?: return
        val dp = days.getOrNull(index) ?: return
        val meals = dp.plan.items.map { it.meal }.distinct().ifEmpty { Meal.entries }
        launchTask { myRequest ->
            status = "Re-planning ${LocalDate.parse(dp.date).format(DAY_LONG)}…"
            val plan = ask(t, meals, LocalDate.parse(dp.date), MealPlanner.foodsElsewhere(days, dp.date), myRequest)
            if (myRequest != requestId) return@launchTask
            update(days.map { if (it.date == dp.date) DayPlan(dp.date, plan) else it })
        }
    }

    fun redoMeal(index: Int, meal: Meal) {
        if (!ready()) return
        val dp = days.getOrNull(index) ?: return
        val t = MealPlanner.mealTarget(dp.plan, meal)
        if (t.calories < 50) return
        val current = dp.plan.items.filter { it.meal == meal }.map { it.food.name }
        launchTask { myRequest ->
            status = "New ${meal.label.lowercase()}…"
            val fresh = ask(t, listOf(meal), LocalDate.parse(dp.date), current + MealPlanner.foodsElsewhere(days, dp.date), myRequest)
            if (myRequest != requestId) return@launchTask
            val plan = MealPlanner.replaceMeal(dp.plan, meal, fresh)
            update(days.map { if (it.date == dp.date) it.copy(plan = plan, saved = false) else it })
        }
    }

    fun checkValues(index: Int) {
        val dp = days.getOrNull(index) ?: return
        launchTask { _ ->
            val key = foodStore.usdaKey
            val auFoods = withContext(Dispatchers.Default) { AustralianFoods.load(context) }
            var limitHit = false
            var failures = 0
            val toCheck = dp.plan.items.count { !it.checked }
            var done = 0
            val updated = dp.plan.items.map { item ->
                if (item.checked || limitHit) return@map item
                done++
                status = "Checking $done of $toCheck…"
                // Australian database first (offline, no limits); USDA only if nothing close is found.
                val au = MealPlanner.chooseMatch(item.food, AustralianFoods.bestMatches(auFoods, item.food.name))
                if (au != null) return@map MealPlanner.applyMatch(item, au)
                val result = runCatching { FoodApi.searchUsda(MealPlanner.usdaQuery(item.food.name), key) }
                val code = (result.exceptionOrNull() as? FoodApiException)?.code
                if (code == 403 || code == 429) limitHit = true
                if (result.isFailure) failures++
                result.getOrNull()?.let { MealPlanner.applyMatch(item, MealPlanner.chooseMatch(item.food, it)) } ?: item
            }
            val kcal = MealPlanner.totals(dp.plan).kcal.roundToInt()
            val fitted = MealPlanner.fitToCalories(MealPlan(updated, dp.plan.note), kcal).first
            update(days.map { if (it.date == dp.date) it.copy(plan = fitted, saved = false) else it })
            when {
                limitHit -> throw CoachException(
                    "USDA's search limit was reached, so some foods weren't checked. " +
                        "Add your own free USDA key on the food search screen (Food tab, + Add).",
                )
                failures == toCheck && toCheck > 0 -> throw CoachException("Couldn't reach USDA. Check your internet and try again.")
            }
        }
    }

    fun doSave(list: List<DayPlan>, replace: Boolean) {
        val newEntries = list.flatMap { MealPlanner.toEntries(it.plan, it.date) }
        val replacing = if (replace) list.flatMap { d -> d.plan.items.map { d.date to it.meal } }.toSet() else emptySet()
        onSave(newEntries, replacing)
        val dates = list.map { it.date }.toSet()
        update(days.map { if (it.date in dates) it.copy(saved = true) else it })
        notice = if (list.size == 1) {
            "Saved ${LocalDate.parse(list[0].date).format(DAY_LONG)} to your diary."
        } else {
            "Saved ${list.size} days to your diary."
        }
    }

    /** Saves straight away, or asks first if any planned meal already has food logged. */
    fun save(list: List<DayPlan>) {
        val clash = list.any { d -> d.plan.items.any { item -> entries.any { it.date == d.date && it.meal == item.meal } } }
        if (clash) pendingSave = list else doSave(list, replace = false)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Plan my meals") },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Back") } },
                actions = {
                    if (days.isNotEmpty() && !busy) TextButton(onClick = { confirmClear = true }) { Text("Clear") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionTitle("Plan")
            ChipRow(listOf("One day", "7 days"), if (weekMode) 1 else 0) { weekMode = it == 1 }
            if (!weekMode && canPlanRest) {
                ChipRow(listOf("What's left today", "The whole day"), if (restOnly) 0 else 1) { restOnly = it == 0 }
            }
            val t = if (weekMode) targets else singleTarget
            t?.let {
                Text(
                    (if (weekMode) "Each day, from ${day.format(DAY_LONG)}: " else "Aiming for: ") +
                        "${it.calories} kcal · protein ${it.proteinG} g · fat ${it.fatG} g · carbs ${it.carbsG} g",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            OutlinedTextField(
                value = prefs,
                onValueChange = { prefs = it.take(500) },
                label = { Text("Food preferences (likes, dislikes, things to avoid)") },
                placeholder = { Text("e.g. no berries, like salmon, quick breakfasts, cook dinner in bulk") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )

            if (weekMode) {
                val planned = days.count { it.date in weekDates }
                Button(onClick = { planWeek(fresh = true) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (planned == 0) "Plan 7 days" else "Plan a new week")
                }
                if (planned in 1..6 && !busy) {
                    OutlinedButton(onClick = { planWeek(fresh = false) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Finish the week (${7 - planned} days left)")
                    }
                }
            } else {
                Button(onClick = { planOneDay() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (days.isEmpty()) "Make a plan" else "Make a new plan for ${day.format(DAY_LABEL)}")
                }
            }

            if (busy) {
                Text(
                    (status ?: "Working…") + "\nEach day can take up to a minute.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = {
                    requestId++ // any answer still on its way is ignored
                    busy = false
                    status = null
                }) { Text("Cancel") }
            }
            error?.let { WarningText(it) }
            notice?.let { Text(it, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) }

            if (days.isNotEmpty()) {
                val index = selected.coerceIn(0, days.size - 1)
                val dp = days[index]
                if (days.size > 1) {
                    ChipRow(
                        days.map { LocalDate.parse(it.date).format(DAY_LABEL) + if (it.saved) " ✓" else "" },
                        index,
                    ) { selected = it }
                }
                Text(
                    LocalDate.parse(dp.date).format(DAY_LONG) + if (dp.saved) " · saved to diary" else "",
                    style = MaterialTheme.typography.titleLarge,
                )
                trainingOn(LocalDate.parse(dp.date), trainingStore)?.let {
                    Text("Training: $it", style = MaterialTheme.typography.bodySmall)
                }
                PlanPreview(
                    plan = dp.plan,
                    target = t,
                    busy = busy,
                    onRemove = { item ->
                        update(days.map { if (it.date == dp.date) it.copy(plan = it.plan.copy(items = it.plan.items - item), saved = false) else it })
                    },
                    onRedoMeal = { meal -> redoMeal(index, meal) },
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { redoDay(index) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text("Redo day")
                    }
                    if (dp.plan.items.any { !it.checked }) {
                        OutlinedButton(onClick = { checkValues(index) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                            Text("Check values")
                        }
                    }
                }
                if (dp.plan.items.any { !it.checked }) {
                    Text(
                        "Check values swaps the AI's guesses for figures from the Australian food database " +
                            "(or USDA if there's no match).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                Button(
                    onClick = { save(listOf(dp)) },
                    enabled = !busy && dp.plan.items.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (dp.saved) "Save this day again" else "Save ${LocalDate.parse(dp.date).format(DAY_LABEL)} to diary") }
                val unsaved = days.filter { !it.saved && it.plan.items.isNotEmpty() }
                if (days.size > 1 && unsaved.isNotEmpty()) {
                    Button(onClick = { save(unsaved) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Save all ${unsaved.size} unsaved days")
                    }
                }

                val shopping = MealPlanner.shoppingList(days)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Shopping list · ${shopping.size} items · ${days.size} ${if (days.size == 1) "day" else "days"}",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { showShopping = !showShopping }) { Text(if (showShopping) "Hide" else "Show") }
                        }
                        if (showShopping) {
                            shopping.forEach { s ->
                                Row {
                                    Text(s.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                    Text(MealPlanner.amount(s.grams), fontWeight = FontWeight.SemiBold)
                                }
                            }
                            OutlinedButton(onClick = {
                                clipboard.setText(AnnotatedString(MealPlanner.shoppingText(shopping)))
                                notice = "Shopping list copied. Paste it into Notes or a message."
                            }) { Text("Copy list") }
                            Text(
                                "Amounts are as planned (raw or cooked, as each food says).",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                Text(
                    "Nutrition values are AI estimates until checked. You can change amounts in the diary afterwards.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }

    pendingSave?.let { list ->
        val clashes = list.flatMap { d ->
            d.plan.items.map { it.meal }.distinct().filter { m -> entries.any { it.date == d.date && it.meal == m } }
                .map { "${LocalDate.parse(d.date).format(DAY_LABEL)} ${it.label.lowercase()}" }
        }
        AlertDialog(
            onDismissRequest = { pendingSave = null },
            title = { Text("Some meals already have food") },
            text = {
                Text(
                    "Already logged: ${clashes.joinToString(", ")}.\n\nReplace those meals with the plan, " +
                        "or add the plan on top?",
                )
            },
            confirmButton = {
                TextButton(onClick = { doSave(list, replace = true); pendingSave = null }) { Text("Replace") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { pendingSave = null }) { Text("Cancel") }
                    TextButton(onClick = { doSave(list, replace = false); pendingSave = null }) { Text("Add") }
                }
            },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear the meal plan?") },
            text = { Text("This removes the plan from this screen. Anything already saved stays in your diary.") },
            confirmButton = {
                TextButton(onClick = {
                    update(emptyList())
                    selected = 0
                    confirmClear = false
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PlanPreview(
    plan: MealPlan,
    target: MacroTargets?,
    busy: Boolean,
    onRemove: (PlannedFood) -> Unit,
    onRedoMeal: (Meal) -> Unit,
) {
    val t = MealPlanner.totals(plan)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Day total", fontWeight = FontWeight.Bold)
            Text(
                "${n(t.kcal)} kcal · protein ${n(t.protein)} g · fat ${n(t.fat)} g · carbs ${n(t.carbs)} g",
                fontWeight = FontWeight.SemiBold,
            )
            target?.let {
                val off = if (it.calories > 0) abs(t.kcal - it.calories) / it.calories else 0.0
                Text(
                    "Target: ${it.calories} kcal · protein ${it.proteinG} g · fat ${it.fatG} g · carbs ${it.carbsG} g" +
                        if (off > 0.1) " (this day is ${n(off * 100)}% off)" else "",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            plan.note?.let { Text("Tip: $it", style = MaterialTheme.typography.bodySmall) }
        }
    }
    Meal.entries.forEach { meal ->
        val items = plan.items.filter { it.meal == meal }
        if (items.isNotEmpty()) {
            val mealKcal = items.sumOf { FoodMath.forGrams(it.food, it.grams).kcal }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${meal.label} · ${n(mealKcal)} kcal",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onRedoMeal(meal) }, enabled = !busy) { Text("New ${meal.label.lowercase()}") }
            }
            items.forEach { item ->
                val m = FoodMath.forGrams(item.food, item.grams)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${item.food.name} · ${formatKm(item.grams)} g")
                        Text(
                            "${n(m.kcal)} kcal · P ${n(m.protein)} · F ${n(m.fat)} · C ${n(m.carbs)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (item.checked) {
                            Text(
                                item.usdaMatch ?: "AI estimate (no close database match)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    TextButton(onClick = { onRemove(item) }, enabled = !busy) { Text("Remove") }
                }
            }
        }
    }
}
