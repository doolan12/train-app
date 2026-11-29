package com.doolan.train.macros

import kotlin.math.max
import kotlin.math.roundToInt

enum class Sex(val label: String) { MALE("Male"), FEMALE("Female") }

enum class ActivityLevel(val label: String, val multiplier: Double) {
    SEDENTARY("Sedentary – desk job, little exercise", 1.2),
    LIGHT("Light – 1 to 3 sessions a week", 1.375),
    MODERATE("Moderate – 3 to 5 sessions a week", 1.55),
    VERY("Very active – 6 to 7 sessions a week", 1.725),
    EXTRA("Extra active – physical job plus training", 1.9),
}

enum class Goal(val label: String, val factor: Double) {
    LOSE("Lose fat (−20%)", 0.80),
    LOSE_SLOW("Lose fat slowly (−10%)", 0.90),
    MAINTAIN("Maintain", 1.00),
    GAIN("Build muscle (+10%)", 1.10),
}

data class Profile(
    val age: Int,
    val sex: Sex,
    val heightCm: Double,
    val weightKg: Double,
    val activity: ActivityLevel,
    val goal: Goal,
    val trainingDays: Int,
)

data class MacroTargets(
    val calories: Int,
    val proteinG: Int,
    val fatG: Int,
    val carbsG: Int,
)

data class MacroResult(
    val bmr: Int,
    val maintenance: Int,
    /** What the formula gives before any floor is applied. */
    val rawTarget: Int,
    val floor: Int,
    /** True when the formula's target is under the floor. */
    val belowFloor: Boolean,
    /** The targets actually used. */
    val targets: MacroTargets,
)

object MacroCalculator {
    const val PROTEIN_G_PER_KG = 2.0
    const val FAT_SHARE = 0.25
    private const val KCAL_PER_G_PROTEIN = 4.0
    private const val KCAL_PER_G_CARB = 4.0
    private const val KCAL_PER_G_FAT = 9.0

    fun calorieFloor(sex: Sex): Int = when (sex) {
        Sex.MALE -> 1500
        Sex.FEMALE -> 1200
    }

    /** Mifflin-St Jeor resting energy, kcal per day. */
    fun bmr(p: Profile): Double {
        val base = 10.0 * p.weightKg + 6.25 * p.heightCm - 5.0 * p.age
        return base + if (p.sex == Sex.MALE) 5.0 else -161.0
    }

    /**
     * @param allowBelowFloor set true only after the user has seen the warning
     *        and chosen to use the lower number anyway.
     */
    /** Rough energy cost of running: about 1 kcal per kg of bodyweight per km. */
    const val RUN_KCAL_PER_KG_PER_KM = 1.0

    /**
     * Activity level from weights and sport sessions in a week. Runs are left out here
     * because their calories are added separately from distance.
     */
    fun activityFromSessions(nonRunSessions: Int): ActivityLevel = when {
        nonRunSessions <= 0 -> ActivityLevel.SEDENTARY
        nonRunSessions <= 3 -> ActivityLevel.LIGHT
        nonRunSessions <= 5 -> ActivityLevel.MODERATE
        nonRunSessions <= 7 -> ActivityLevel.VERY
        else -> ActivityLevel.EXTRA
    }

    /** Running calories for the week, spread evenly over 7 days. */
    fun runKcalPerDay(weightKg: Double, weeklyKm: Double): Double =
        weightKg * weeklyKm * RUN_KCAL_PER_KG_PER_KM / 7.0

    /**
     * @param extraKcalPerDay added to maintenance before the goal is applied (e.g. running).
     */
    fun calculate(p: Profile, allowBelowFloor: Boolean = false, extraKcalPerDay: Double = 0.0): MacroResult {
        val bmr = bmr(p)
        val maintenance = bmr * p.activity.multiplier + extraKcalPerDay
        val raw = maintenance * p.goal.factor
        val floor = calorieFloor(p.sex)
        val below = raw < floor
        val calories = if (below && !allowBelowFloor) floor.toDouble() else raw
        return MacroResult(
            bmr = bmr.roundToInt(),
            maintenance = maintenance.roundToInt(),
            rawTarget = raw.roundToInt(),
            floor = floor,
            belowFloor = below,
            targets = split(calories, p.weightKg),
        )
    }

    /** Protein from bodyweight, fat as a share of calories, carbs fill the rest. */
    fun split(calories: Double, weightKg: Double): MacroTargets {
        val proteinG = PROTEIN_G_PER_KG * weightKg
        val fatKcal = calories * FAT_SHARE
        val carbKcal = max(0.0, calories - proteinG * KCAL_PER_G_PROTEIN - fatKcal)
        return MacroTargets(
            calories = calories.roundToInt(),
            proteinG = proteinG.roundToInt(),
            fatG = (fatKcal / KCAL_PER_G_FAT).roundToInt(),
            carbsG = (carbKcal / KCAL_PER_G_CARB).roundToInt(),
        )
    }

    /** Checks the typed-in values. Returns the profile, or a plain-English problem. */
    fun parseProfile(
        age: String,
        sex: Sex,
        heightCm: String,
        weightKg: String,
        activity: ActivityLevel,
        goal: Goal,
        trainingDays: Int,
    ): Pair<Profile?, String?> {
        val a = age.trim().toIntOrNull()
        val h = heightCm.trim().toDoubleOrNull()
        val w = weightKg.trim().toDoubleOrNull()
        return when {
            a == null || h == null || w == null -> null to "Fill in age, height and weight."
            a !in 16..90 -> null to "Age must be between 16 and 90."
            h < 120 || h > 230 -> null to "Height must be between 120 and 230 cm."
            w < 35 || w > 250 -> null to "Weight must be between 35 and 250 kg."
            trainingDays !in 1..7 -> null to "Training days must be 1 to 7."
            else -> Profile(a, sex, h, w, activity, goal, trainingDays) to null
        }
    }
}
