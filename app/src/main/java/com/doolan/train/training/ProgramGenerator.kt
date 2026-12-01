package com.doolan.train.training

import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Builds 8-week programmes from coach-style templates. No AI. The split depends on days per week,
 * sets and reps on the goal and each exercise's role, then the programme is tailored to your
 * experience, priority muscles, movements to avoid and session length.
 *
 * The 8 weeks are planned like a coach would: effort builds over weeks 1-3, week 4 is a deload,
 * weeks 5-7 build again a little harder, and week 8 is another deload before the next block.
 */
object ProgramGenerator {

    private class T(val id: String, val role: SlotRole, val lower: Boolean = false)

    private class DayTemplate(val name: String, val items: List<T>)

    private fun day(name: String, vararg items: T) = DayTemplate(name, items.toList())

    private val MAIN = SlotRole.MAIN
    private val SEC = SlotRole.SECONDARY
    private val ACC = SlotRole.ACCESSORY

    // Squat pattern uses hack squat and leg press rather than barbell back squat.
    private val FULL_A = day(
        "Full body A",
        T("Hack_Squat", MAIN, true),
        T("Barbell_Bench_Press_-_Medium_Grip", MAIN),
        T("Seated_Cable_Rows", SEC),
        T("Romanian_Deadlift", SEC, true),
        T("Side_Lateral_Raise", ACC),
        T("Standing_Calf_Raises", ACC, true),
    )
    private val FULL_B = day(
        "Full body B",
        T("Leg_Press", MAIN, true),
        T("Dumbbell_Shoulder_Press", MAIN),
        T("Wide-Grip_Lat_Pulldown", SEC),
        T("Incline_Dumbbell_Press", SEC),
        T("Lying_Leg_Curls", ACC, true),
        T("Triceps_Pushdown_-_Rope_Attachment", ACC),
        T("Seated_Calf_Raise", ACC, true),
    )
    private val FULL_C = day(
        "Full body C",
        T("Barbell_Deadlift", MAIN, true),
        T("Dumbbell_Bench_Press", SEC),
        T("One-Arm_Dumbbell_Row", SEC),
        T("Leg_Extensions", ACC, true),
        T("Dumbbell_Bicep_Curl", ACC),
        T("Standing_Calf_Raises", ACC, true),
    )
    private val UPPER_1 = day(
        "Upper A",
        T("Barbell_Bench_Press_-_Medium_Grip", MAIN),
        T("Bent_Over_Barbell_Row", SEC),
        T("Dumbbell_Shoulder_Press", SEC),
        T("Wide-Grip_Lat_Pulldown", SEC),
        T("Side_Lateral_Raise", ACC),
        T("Triceps_Pushdown_-_Rope_Attachment", ACC),
    )
    private val LOWER_1 = day(
        "Lower A",
        T("Hack_Squat", MAIN, true),
        T("Romanian_Deadlift", SEC, true),
        T("Leg_Extensions", ACC, true),
        T("Lying_Leg_Curls", ACC, true),
        T("Standing_Calf_Raises", ACC, true),
    )
    private val UPPER_2 = day(
        "Upper B",
        T("Barbell_Shoulder_Press", MAIN),
        T("Incline_Dumbbell_Press", SEC),
        T("Seated_Cable_Rows", SEC),
        T("Incline_Cable_Flye", ACC),
        T("Face_Pull", ACC),
        T("Dumbbell_Bicep_Curl", ACC),
    )
    private val LOWER_2 = day(
        "Lower B",
        T("Barbell_Deadlift", MAIN, true),
        T("Leg_Press", SEC, true),
        T("Split_Squat_with_Dumbbells", SEC, true),
        T("Seated_Leg_Curl", ACC, true),
        T("Seated_Calf_Raise", ACC, true),
    )
    private val PUSH_1 = day(
        "Push A",
        T("Barbell_Bench_Press_-_Medium_Grip", MAIN),
        T("Incline_Dumbbell_Press", SEC),
        T("Dumbbell_Shoulder_Press", SEC),
        T("Incline_Cable_Flye", ACC),
        T("Side_Lateral_Raise", ACC),
        T("Triceps_Pushdown_-_Rope_Attachment", ACC),
    )
    private val PULL_1 = day(
        "Pull A",
        T("Bent_Over_Barbell_Row", MAIN),
        T("Wide-Grip_Lat_Pulldown", SEC),
        T("Seated_Cable_Rows", SEC),
        T("Face_Pull", ACC),
        T("Dumbbell_Bicep_Curl", ACC),
        T("Hammer_Curls", ACC),
    )
    private val LEGS_1 = day(
        "Legs A",
        T("Hack_Squat", MAIN, true),
        T("Romanian_Deadlift", SEC, true),
        T("Leg_Extensions", ACC, true),
        T("Lying_Leg_Curls", ACC, true),
        T("Standing_Calf_Raises", ACC, true),
    )
    private val PUSH_2 = day(
        "Push B",
        T("Barbell_Shoulder_Press", MAIN),
        T("Dumbbell_Bench_Press", SEC),
        T("Cable_Crossover", ACC),
        T("Side_Lateral_Raise", ACC),
        T("Triceps_Pushdown_-_Rope_Attachment", ACC),
    )
    private val PULL_2 = day(
        "Pull B",
        T("Barbell_Deadlift", MAIN, true),
        T("One-Arm_Dumbbell_Row", SEC),
        T("Wide-Grip_Lat_Pulldown", SEC),
        T("Face_Pull", ACC),
        T("Hammer_Curls", ACC),
    )
    private val LEGS_2 = day(
        "Legs B",
        T("Leg_Press", MAIN, true),
        T("Split_Squat_with_Dumbbells", SEC, true),
        T("Seated_Leg_Curl", ACC, true),
        T("Leg_Extensions", ACC, true),
        T("Seated_Calf_Raise", ACC, true),
    )

    /** Sets, lowest reps, highest reps. */
    fun scheme(goal: LiftGoal, role: SlotRole): Triple<Int, Int, Int> = when (goal) {
        LiftGoal.STRENGTH -> when (role) {
            SlotRole.MAIN -> Triple(5, 3, 5)
            SlotRole.SECONDARY -> Triple(3, 6, 8)
            SlotRole.ACCESSORY -> Triple(3, 8, 12)
        }
        LiftGoal.HYPERTROPHY -> when (role) {
            SlotRole.MAIN -> Triple(4, 6, 10)
            SlotRole.SECONDARY -> Triple(3, 8, 12)
            SlotRole.ACCESSORY -> Triple(3, 10, 15)
        }
    }

    /** Calves and side raises grow well with lighter weights and more reps. */
    private val HIGH_REP = setOf("Standing_Calf_Raises", "Seated_Calf_Raise", "Side_Lateral_Raise")

    /** 12 to 20 reps for calves and side raises when building muscle; null means use [scheme]. */
    fun highRepRange(id: String, goal: LiftGoal, role: SlotRole): Pair<Int, Int>? =
        if (goal == LiftGoal.HYPERTROPHY && role == SlotRole.ACCESSORY && id in HIGH_REP) 12 to 20 else null

    /** Rest between sets: longer for heavy compound lifts. */
    fun restSec(goal: LiftGoal, role: SlotRole): Int = when (role) {
        SlotRole.MAIN -> if (goal == LiftGoal.STRENGTH) 180 else 150
        SlotRole.SECONDARY -> if (goal == LiftGoal.STRENGTH) 150 else 120
        SlotRole.ACCESSORY -> 75
    }

    /** Weight to add once every set reaches the top of the rep range. */
    fun increment(role: SlotRole, lowerBody: Boolean): Double = when {
        role == SlotRole.ACCESSORY -> 2.5
        lowerBody -> 5.0
        else -> 2.5
    }

    // ---- What each exercise mainly trains ----

    private val GROUP: Map<String, MuscleGroup> = mapOf(
        "Hack_Squat" to MuscleGroup.QUADS,
        "Leg_Press" to MuscleGroup.QUADS,
        "Leg_Extensions" to MuscleGroup.QUADS,
        "Split_Squat_with_Dumbbells" to MuscleGroup.QUADS,
        "Goblet_Squat" to MuscleGroup.QUADS,
        "Romanian_Deadlift" to MuscleGroup.HAMSTRINGS_GLUTES,
        "Barbell_Deadlift" to MuscleGroup.HAMSTRINGS_GLUTES,
        "Lying_Leg_Curls" to MuscleGroup.HAMSTRINGS_GLUTES,
        "Seated_Leg_Curl" to MuscleGroup.HAMSTRINGS_GLUTES,
        "Barbell_Hip_Thrust" to MuscleGroup.HAMSTRINGS_GLUTES,
        "Standing_Calf_Raises" to MuscleGroup.CALVES,
        "Seated_Calf_Raise" to MuscleGroup.CALVES,
        "Barbell_Bench_Press_-_Medium_Grip" to MuscleGroup.CHEST,
        "Dumbbell_Bench_Press" to MuscleGroup.CHEST,
        "Incline_Dumbbell_Press" to MuscleGroup.CHEST,
        "Incline_Cable_Flye" to MuscleGroup.CHEST,
        "Cable_Crossover" to MuscleGroup.CHEST,
        "Leverage_Chest_Press" to MuscleGroup.CHEST,
        "Seated_Cable_Rows" to MuscleGroup.BACK,
        "Wide-Grip_Lat_Pulldown" to MuscleGroup.BACK,
        "Bent_Over_Barbell_Row" to MuscleGroup.BACK,
        "One-Arm_Dumbbell_Row" to MuscleGroup.BACK,
        "Dumbbell_Incline_Row" to MuscleGroup.BACK,
        "Close-Grip_Front_Lat_Pulldown" to MuscleGroup.BACK,
        "Dumbbell_Shoulder_Press" to MuscleGroup.SHOULDERS,
        "Barbell_Shoulder_Press" to MuscleGroup.SHOULDERS,
        "Side_Lateral_Raise" to MuscleGroup.SHOULDERS,
        "Face_Pull" to MuscleGroup.SHOULDERS,
        "Reverse_Flyes" to MuscleGroup.SHOULDERS,
        "Triceps_Pushdown_-_Rope_Attachment" to MuscleGroup.ARMS,
        "Cable_Rope_Overhead_Triceps_Extension" to MuscleGroup.ARMS,
        "Dumbbell_Bicep_Curl" to MuscleGroup.ARMS,
        "Hammer_Curls" to MuscleGroup.ARMS,
        "EZ-Bar_Curl" to MuscleGroup.ARMS,
    )

    fun groupOf(exerciseId: String): MuscleGroup? = GROUP[exerciseId]

    /** Extra exercises added for a priority muscle, best first. Second item is "trains lower body". */
    private val EXTRAS: Map<MuscleGroup, List<Pair<String, Boolean>>> = mapOf(
        MuscleGroup.CHEST to listOf("Incline_Cable_Flye" to false, "Cable_Crossover" to false, "Incline_Dumbbell_Press" to false),
        MuscleGroup.BACK to listOf("Close-Grip_Front_Lat_Pulldown" to false, "Dumbbell_Incline_Row" to false),
        MuscleGroup.SHOULDERS to listOf("Side_Lateral_Raise" to false, "Reverse_Flyes" to false),
        MuscleGroup.ARMS to listOf("EZ-Bar_Curl" to false, "Cable_Rope_Overhead_Triceps_Extension" to false),
        MuscleGroup.QUADS to listOf("Leg_Extensions" to true, "Leg_Press" to true),
        MuscleGroup.HAMSTRINGS_GLUTES to listOf("Seated_Leg_Curl" to true, "Barbell_Hip_Thrust" to true),
        MuscleGroup.CALVES to listOf("Seated_Calf_Raise" to true, "Standing_Calf_Raises" to true),
    )

    /** Replacements for movements you'd rather avoid, best first. */
    private val SUBSTITUTES: Map<Avoid, Map<String, List<String>>> = mapOf(
        Avoid.DEADLIFT to mapOf("Barbell_Deadlift" to listOf("Romanian_Deadlift", "Barbell_Hip_Thrust", "Seated_Leg_Curl")),
        Avoid.OVERHEAD to mapOf(
            "Barbell_Shoulder_Press" to listOf("Incline_Dumbbell_Press", "Leverage_Chest_Press"),
            "Dumbbell_Shoulder_Press" to listOf("Side_Lateral_Raise", "Reverse_Flyes"),
        ),
        Avoid.BARBELL_BENCH to mapOf("Barbell_Bench_Press_-_Medium_Grip" to listOf("Dumbbell_Bench_Press", "Leverage_Chest_Press")),
        Avoid.BENT_ROW to mapOf("Bent_Over_Barbell_Row" to listOf("Dumbbell_Incline_Row", "Seated_Cable_Rows")),
        Avoid.SPLIT_SQUAT to mapOf("Split_Squat_with_Dumbbells" to listOf("Leg_Press", "Goblet_Squat", "Leg_Extensions")),
    )

    private fun templateFor(daysPerWeek: Int, split: Split = Split.AUTO): List<DayTemplate> {
        val d = daysPerWeek.coerceIn(1, 7)
        return when (split) {
            Split.AUTO -> autoTemplate(d)
            Split.FULL_BODY -> List(minOf(d, 6)) { listOf(FULL_A, FULL_B, FULL_C)[it % 3] }.let { days ->
                if (d <= 3) days else days.mapIndexed { i, t -> if (i >= 3) DayTemplate(t.name + " (2)", t.items) else t }
            }
            Split.UPPER_LOWER -> when (d) {
                1 -> listOf(FULL_A)
                2 -> listOf(UPPER_1, LOWER_1)
                3 -> listOf(UPPER_1, LOWER_1, UPPER_2)
                4 -> listOf(UPPER_1, LOWER_1, UPPER_2, LOWER_2)
                else -> listOf(UPPER_1, LOWER_1, UPPER_2, LOWER_2, UPPER_1, LOWER_1).take(minOf(d, 6))
                    .mapIndexed { i, t -> if (i >= 4) DayTemplate(t.name + " (2)", t.items) else t }
            }
            Split.PUSH_PULL_LEGS -> when (d) {
                1, 2 -> autoTemplate(d)
                3 -> listOf(PUSH_1, PULL_1, LEGS_1)
                4 -> listOf(PUSH_1, PULL_1, LEGS_1, UPPER_2)
                5 -> listOf(PUSH_1, PULL_1, LEGS_1, PUSH_2, PULL_2)
                else -> listOf(PUSH_1, PULL_1, LEGS_1, PUSH_2, PULL_2, LEGS_2)
            }
        }
    }

    /** Which splits make sense for this many days a week. */
    fun splitsFor(days: Int): List<Split> = when {
        days <= 1 -> listOf(Split.AUTO)
        days == 2 -> listOf(Split.AUTO, Split.UPPER_LOWER)
        else -> Split.entries.toList()
    }

    private fun autoTemplate(daysPerWeek: Int): List<DayTemplate> = when (daysPerWeek.coerceIn(1, 7)) {
        1 -> listOf(FULL_A)
        2 -> listOf(FULL_A, FULL_B)
        3 -> listOf(FULL_A, FULL_B, FULL_C)
        4 -> listOf(UPPER_1, LOWER_1, UPPER_2, LOWER_2)
        5 -> listOf(PUSH_1, PULL_1, LEGS_1, UPPER_2, LOWER_2)
        else -> listOf(PUSH_1, PULL_1, LEGS_1, PUSH_2, PULL_2, LEGS_2) // 7 days uses 6 plus a rest day
    }

    /** About how many minutes a normal week's session takes: 6 minutes warming up, then each set plus its rest. */
    /**
     * Rough session length: about 40 s per set plus rest. A superset round is both exercises
     * back to back with one rest. A drop set adds about 30 s.
     */
    fun estimateMinutes(day: WorkoutDay): Int {
        var seconds = 0
        day.slots.filter { it.pair == null }.forEach { s -> seconds += s.sets * (s.restSec + 40) }
        day.slots.filter { it.pair != null }.groupBy { it.pair }.values.forEach { group ->
            val rounds = group.minOf { it.sets }
            seconds += rounds * (group.maxOf { it.restSec } + 40 * group.size)
            group.forEach { s -> seconds += (s.sets - rounds) * (s.restSec + 40) }
        }
        seconds += day.slots.count { it.dropSet } * 30
        return 6 + ceil(seconds / 60.0).toInt()
    }

    fun generate(
        goal: LiftGoal,
        daysPerWeek: Int,
        startDate: LocalDate,
        options: ProgramOptions = ProgramOptions(),
    ): Program {
        var days = templateFor(daysPerWeek, options.split).map { t ->
            // 1. Swap out movements to avoid (never repeating an exercise within a day).
            val ids = mutableListOf<String>()
            val items = t.items.map { item ->
                val subs = options.avoid.firstNotNullOfOrNull { SUBSTITUTES[it]?.get(item.id) }
                val id = subs?.firstOrNull { it !in ids && t.items.none { other -> other.id == it } }
                    ?: subs?.firstOrNull { it !in ids }
                    ?: item.id
                ids += id
                T(id, item.role, item.lower)
            }.distinctBy { it.id }
            WorkoutDay(t.name, items.map { slotFor(it.id, it.role, it.lower, goal, options) })
        }

        // 2. Make sure each priority muscle is trained on at least two days a week (or every day if fewer).
        for (group in options.priority) {
            val wanted = min(2, days.size)
            var have = days.count { d -> d.slots.any { groupOf(it.exerciseId) == group } }
            val candidates = days.indices
                .filter { i -> days[i].slots.none { groupOf(it.exerciseId) == group } }
                .sortedWith(
                    compareBy<Int> { i -> if (days[i].slots.any { it.lowerBody } == group.lower) 0 else 1 }
                        .thenBy { i -> estimateMinutes(days[i]) },
                )
            for (i in candidates) {
                if (have >= wanted) break
                val pick = EXTRAS[group]?.firstOrNull { (id, _) -> days[i].slots.none { it.exerciseId == id } } ?: continue
                val added = slotFor(pick.first, SlotRole.ACCESSORY, pick.second, goal, options)
                days = days.mapIndexed { j, d -> if (j == i) d.copy(slots = d.slots + added) else d }
                have++
            }
        }

        // 3. Fit each day into the session length.
        days = days.map { fitToTime(it, options.sessionMinutes, goal, options.timeSavers) }

        return Program(
            goal = goal,
            daysPerWeek = daysPerWeek.coerceIn(1, 7),
            startDate = startDate.toString(),
            days = days,
            options = options,
        )
    }

    private fun slotFor(id: String, role: SlotRole, lower: Boolean, goal: LiftGoal, options: ProgramOptions): Slot {
        val (baseSets, schemeMin, schemeMax) = scheme(goal, role)
        val (min, max) = highRepRange(id, goal, role) ?: (schemeMin to schemeMax)
        val priority = groupOf(id)?.let { it in options.priority } == true
        var sets = when (options.experience) {
            // Beginners recover from and learn best with less volume.
            Experience.BEGINNER -> if (role == SlotRole.MAIN) min(baseSets, 3) else max(2, baseSets - 1)
            Experience.INTERMEDIATE -> baseSets
            // Advanced lifters need a bit more volume to keep progressing.
            Experience.ADVANCED -> if (role == SlotRole.SECONDARY) baseSets + 1 else baseSets
        }
        if (priority) sets = min(sets + 1, 5)
        return Slot(
            exerciseId = id,
            role = role,
            lowerBody = lower,
            sets = sets,
            repMin = min,
            repMax = max,
            incrementKg = increment(role, lower),
            restSec = restSec(goal, role),
            priority = priority,
        )
    }

    /** Trims a day that would run over: first non-priority extras, then sets on smaller exercises. */
    fun fitToTime(day: WorkoutDay, minutes: Int, goal: LiftGoal = LiftGoal.HYPERTROPHY, timeSavers: Boolean = true): WorkoutDay {
        var d = day
        // Short on time? Keep the work and cut the waiting: supersets first, then drop sets.
        if (timeSavers) {
            while (estimateMinutes(d) > minutes) d = addSuperset(d) ?: break
            if (goal != LiftGoal.STRENGTH) {
                while (estimateMinutes(d) > minutes) d = addDropSet(d) ?: break
            }
        }
        while (estimateMinutes(d) > minutes) {
            val accessories = d.slots.filter { it.role == SlotRole.ACCESSORY && !it.priority }
            if (accessories.size > 1) {
                d = tidyPairs(d.copy(slots = d.slots - accessories.last()))
                continue
            }
            val trim = d.slots.lastOrNull { it.role != SlotRole.MAIN && !it.priority && it.sets > 2 }
                ?: d.slots.lastOrNull { it.role != SlotRole.MAIN && it.sets > 2 }
                ?: d.slots.lastOrNull { it.sets > 3 }
                ?: break
            d = d.copy(slots = d.slots.map { if (it === trim) it.copy(sets = it.sets - 1) else it })
        }
        return d
    }

    /**
     * Pairs two exercises that don't use the same muscles (e.g. chest with back, or calves with arms),
     * so one rests while the other works. Smaller exercises are paired first; the main lift is never
     * paired. Returns null if nothing more can be paired.
     */
    fun addSuperset(day: WorkoutDay): WorkoutDay? {
        val free = day.slots.withIndex().filter { it.value.pair == null && it.value.role != SlotRole.MAIN }
        val order = free.sortedByDescending { it.value.role.ordinal }
        for (a in order) {
            val ga = groupOf(a.value.exerciseId)
            val b = order.firstOrNull { b ->
                b.index != a.index && b.value.role.ordinal >= SlotRole.SECONDARY.ordinal &&
                    groupOf(b.value.exerciseId).let { gb -> gb == null || ga == null || gb != ga } &&
                    // Two heavy leg exercises back to back is too tiring.
                    !(a.value.lowerBody && b.value.lowerBody && a.value.role == SlotRole.SECONDARY && b.value.role == SlotRole.SECONDARY)
            } ?: continue
            val id = (day.slots.mapNotNull { it.pair }.maxOrNull() ?: 0) + 1
            val first = minOf(a.index, b.index)
            val second = maxOf(a.index, b.index)
            val slots = day.slots.toMutableList()
            val moved = slots.removeAt(second).copy(pair = id)
            slots[first] = slots[first].copy(pair = id)
            slots.add(first + 1, moved)
            return day.copy(slots = slots)
        }
        return null
    }

    /** Swaps one set of a small exercise for a drop set on its last set. Returns null if none left. */
    fun addDropSet(day: WorkoutDay): WorkoutDay? {
        val target = day.slots.lastOrNull { it.role == SlotRole.ACCESSORY && !it.dropSet && it.sets >= 3 }
            ?: day.slots.lastOrNull { it.role == SlotRole.SECONDARY && !it.lowerBody && !it.dropSet && it.sets >= 3 }
            ?: return null
        return day.copy(slots = day.slots.map { if (it === target) it.copy(sets = it.sets - 1, dropSet = true) else it })
    }

    /** A superset needs both exercises: if one was cut, the other goes back to normal. */
    fun tidyPairs(day: WorkoutDay): WorkoutDay {
        val counts = day.slots.mapNotNull { it.pair }.groupingBy { it }.eachCount()
        return day.copy(slots = day.slots.map { if (it.pair != null && counts[it.pair] != 2) it.copy(pair = null) else it })
    }

    /** "Superset with …" / "drop set" note for a slot, or null. */
    fun techniqueText(day: WorkoutDay, slot: Slot, name: (String) -> String): String? {
        val partner = slot.pair?.let { p -> day.slots.firstOrNull { it.pair == p && it !== slot } }
        return listOfNotNull(
            partner?.let { "Superset with ${name(it.exerciseId)}: do one set of each back to back, then rest." },
            if (slot.dropSet) "Last set: drop set. Straight after, take off about 20% and go again until you can't." else null,
        ).joinToString(" ").ifEmpty { null }
    }

    // ---- The 8-week cycle ----

    /** How one week of the block is run. [rir] is reps left in the tank at the end of each set. */
    data class WeekScheme(val rir: String, val deload: Boolean, val extraSet: Boolean, val note: String)

    fun week(program: Program, week: Int): WeekScheme {
        val beginner = program.options.experience == Experience.BEGINNER
        val strength = program.goal == LiftGoal.STRENGTH
        return when (week.coerceIn(1, program.weeks)) {
            1 -> WeekScheme("3", false, false, "Week 1: find your working weights. Stop each set with about 3 good reps left.")
            2 -> WeekScheme("2", false, false, "Week 2: push a little closer. About 2 reps left on each set.")
            3 -> WeekScheme("2", false, !beginner,
                if (beginner) "Week 3: same effort, aim to beat last week's reps or weight."
                else "Week 3: one extra set on the smaller exercises to build more muscle.")
            4 -> WeekScheme("4", true, false,
                "Deload week: half the sets at the same weights, nice and easy. This is when your body catches up " +
                    "and gets stronger, so don't skip it or add more.")
            5 -> WeekScheme("2", false, false, "Week 5: back to normal sets. You should feel fresh and beat your week 3 numbers.")
            6 -> WeekScheme(if (beginner) "2" else "1", false, !beginner,
                "Week 6: harder now. About ${if (beginner) 2 else 1} rep left in the tank" +
                    if (beginner) "." else ", plus an extra set on the smaller exercises.")
            7 -> WeekScheme(if (beginner) "2" else if (strength) "1" else "0–1", false, !beginner,
                if (beginner) "Week 7: your hardest week. Keep form tidy and about 2 reps left."
                else "Week 7: the hardest week of the block. Main lifts 1 rep left; small exercises can go to near failure.")
            else -> WeekScheme("4", true, false,
                "Deload week to finish the block: half the sets, easy effort. Then start a new block feeling fresh.")
        }
    }

    /** Sets to do for [slot] in [week]: half on deload weeks, one more on build weeks for smaller exercises. */
    fun setsFor(program: Program, slot: Slot, week: Int): Int {
        val w = week(program, week)
        if (w.deload) return max(1, ceil(slot.sets / 2.0).toInt())
        val base = if (w.extraSet && slot.role != SlotRole.MAIN) slot.sets + 1 else slot.sets
        // Recovery check: sore muscles get a set less, ones that barely felt it get one more.
        val adj = groupOf(slot.exerciseId)?.let { program.setAdjust[it.name] } ?: 0
        var sets = (base + adj).coerceIn(1, base + 2)
        if (slot.lowerBody) {
            when (runLoad(program, week)) {
                // Race in the next 2 weeks: keep the legs fresh. Half the sets, keep the weight.
                RunLoad.TAPER -> sets = max(1, ceil(sets / 2.0).toInt())
                // Lots of running: one less set on the smaller leg exercises, the main lift stays.
                RunLoad.HIGH -> if (slot.role != SlotRole.MAIN) sets = max(2, sets - 1)
                RunLoad.LOW, RunLoad.NONE -> Unit
            }
        }
        return sets
    }

    enum class RunLoad { NONE, LOW, HIGH, TAPER }

    /** How much your running should hold back leg training in a given weights week. */
    fun runLoad(program: Program, week: Int): RunLoad {
        val o = program.options
        val target = o.running ?: return RunLoad.NONE
        val race = o.raceDate?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
        if (race != null) {
            val weekEnd = java.time.LocalDate.parse(program.startDate).plusWeeks(week.toLong()).minusDays(1)
            val daysToRace = java.time.temporal.ChronoUnit.DAYS.between(weekEnd, race)
            if (daysToRace in -6..14) return RunLoad.TAPER
        }
        val big = target == RunTarget.HALF || target == RunTarget.MARATHON
        return if (big || o.runKmPerWeek >= 30) RunLoad.HIGH else RunLoad.LOW
    }

    /** One line explaining how running changes this week's weights, or null. */
    fun runningNote(program: Program, week: Int): String? = when (runLoad(program, week)) {
        RunLoad.NONE -> null
        RunLoad.LOW -> "Running and lifting together: leg days are kept away from your hard and long runs."
        RunLoad.HIGH -> "Adjusted for your ${program.options.running?.label} running: one less set on smaller leg " +
            "exercises so your legs recover for runs. Upper body is unchanged. Leg days are kept at least 2 days before long runs."
        RunLoad.TAPER -> "Race coming up: leg sets halved (same weight, fewer sets) and no leg drop sets, so you're fresh on race day."
    }

    /** Copies your running plan's details into the weights programme. */
    fun withRunning(program: Program, run: RunProgram?): Program = withHighReps(program).copy(
        options = program.options.copy(
            running = run?.target,
            runKmPerWeek = run?.weeks?.takeIf { it.isNotEmpty() }?.map { it.totalKm }?.average() ?: 0.0,
            raceDate = run?.raceDate,
        ),
    )

    /** Moves calves and side raises in a saved plan from 10-15 to 12-20 reps. */
    fun withHighReps(program: Program): Program = program.copy(
        days = program.days.map { day ->
            day.copy(slots = day.slots.map { s ->
                val range = highRepRange(s.exerciseId, program.goal, s.role)
                if (range != null && s.repMin == 10 && s.repMax == 15) s.copy(repMin = range.first, repMax = range.second) else s
            })
        },
    )

    fun isDeloadWeek(week: Int): Boolean = week == 4 || week == 8

    /** One plain-English line on why an exercise is in the plan. */
    fun why(slot: Slot): String {
        val base = when (slot.role) {
            SlotRole.MAIN -> "Main lift: your heaviest work, done first while you're fresh."
            SlotRole.SECONDARY -> "Supports the main lift and adds muscle from a different angle."
            SlotRole.ACCESSORY -> "Smaller exercise for extra muscle and balanced, healthy joints."
        }
        return if (slot.priority) "$base Priority muscle, so it gets an extra set." else base
    }

    fun restText(sec: Int): String = when {
        sec % 60 == 0 -> "${sec / 60} min"
        sec > 60 -> "${sec / 60} min ${sec % 60} s"
        else -> "$sec s"
    }

    /** For each day of the split, whether it trains legs. Used to keep hard runs away from leg days. */
    fun legDays(daysPerWeek: Int, split: Split = Split.AUTO): List<Boolean> =
        templateFor(daysPerWeek, split).map { d -> d.items.any { it.lower } }

    /** Every exercise id the generator can use, for checking against the bundled list. */
    fun allTemplateIds(): Set<String> =
        (1..7).flatMap { templateFor(it) }.flatMap { d -> d.items.map { it.id } }.toSet() +
            EXTRAS.values.flatten().map { it.first } +
            SUBSTITUTES.values.flatMap { it.values.flatten() } +
            GROUP.keys
}
