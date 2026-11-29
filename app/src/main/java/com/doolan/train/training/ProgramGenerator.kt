package com.doolan.train.training

import java.time.LocalDate

/**
 * Builds 8-week programmes from fixed templates. No AI: the split depends on
 * days per week, and sets/reps depend on the goal and each exercise's role.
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

    private fun templateFor(daysPerWeek: Int): List<DayTemplate> = when (daysPerWeek.coerceIn(1, 7)) {
        1 -> listOf(FULL_A)
        2 -> listOf(FULL_A, FULL_B)
        3 -> listOf(FULL_A, FULL_B, FULL_C)
        4 -> listOf(UPPER_1, LOWER_1, UPPER_2, LOWER_2)
        5 -> listOf(PUSH_1, PULL_1, LEGS_1, UPPER_2, LOWER_2)
        else -> listOf(PUSH_1, PULL_1, LEGS_1, PUSH_2, PULL_2, LEGS_2) // 7 days uses 6 plus a rest day
    }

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

    /** Weight to add once every set reaches the top of the rep range. */
    fun increment(role: SlotRole, lowerBody: Boolean): Double = when {
        role == SlotRole.ACCESSORY -> 2.5
        lowerBody -> 5.0
        else -> 2.5
    }

    fun generate(goal: LiftGoal, daysPerWeek: Int, startDate: LocalDate): Program {
        val days = templateFor(daysPerWeek).map { t ->
            WorkoutDay(
                name = t.name,
                slots = t.items.map { item ->
                    val (sets, min, max) = scheme(goal, item.role)
                    Slot(
                        exerciseId = item.id,
                        role = item.role,
                        lowerBody = item.lower,
                        sets = sets,
                        repMin = min,
                        repMax = max,
                        incrementKg = increment(item.role, item.lower),
                    )
                },
            )
        }
        return Program(
            goal = goal,
            daysPerWeek = daysPerWeek.coerceIn(1, 7),
            startDate = startDate.toString(),
            days = days,
        )
    }

    /** For each day of the split, whether it trains legs. Used to keep hard runs away from leg days. */
    fun legDays(daysPerWeek: Int): List<Boolean> =
        templateFor(daysPerWeek).map { d -> d.items.any { it.lower } }

    /** Every exercise id the templates use, for checking against the bundled list. */
    fun allTemplateIds(): Set<String> =
        (1..7).flatMap { templateFor(it) }.flatMap { d -> d.items.map { it.id } }.toSet()
}
