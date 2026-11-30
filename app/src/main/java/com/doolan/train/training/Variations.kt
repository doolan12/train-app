package com.doolan.train.training

/** An easier (regression) and harder (progression) version of an exercise, each with why. */
data class Variation(
    val easierId: String? = null,
    val easierWhy: String? = null,
    val harderId: String? = null,
    val harderWhy: String? = null,
)

/**
 * Regressions and progressions for every exercise the programmes use. A regression is the same
 * movement made easier to control (more support, a machine, less range); a progression makes it more
 * demanding (free weights, more balance, more range). Swap down when form slips, it hurts, or you're
 * learning; swap up when you're strong and steady at the top of the rep range.
 */
object Variations {

    private val MAP: Map<String, Variation> = mapOf(
        // ---- Legs ----
        "Hack_Squat" to Variation(
            "Leg_Press", "Back fully supported and less balance needed.",
            "Front_Barbell_Squat", "Free bar: your core and upper back work much harder.",
        ),
        "Leg_Press" to Variation(
            "Goblet_Squat", "Light, simple squat pattern to learn depth and control.",
            "Hack_Squat", "Deeper knee bend with your body moving, not just the sled.",
        ),
        "Goblet_Squat" to Variation(
            "Bodyweight_Squat", "No weight: just master depth and balance.",
            "Split_Squat_with_Dumbbells", "One leg at a time: more balance and more quad work.",
        ),
        "Split_Squat_with_Dumbbells" to Variation(
            "Split_Squats", "Bodyweight only, hold a rack for balance if needed.",
            "Dumbbell_Rear_Lunge", "Stepping back each rep adds balance and control.",
        ),
        "Leg_Extensions" to Variation(
            null, null,
            "Single-Leg_Leg_Extension", "One leg at a time fixes left-right differences.",
        ),
        "Romanian_Deadlift" to Variation(
            "Pull_Through", "Cable keeps the load off your lower back while you learn the hip hinge.",
            "Stiff-Legged_Barbell_Deadlift", "Longer range from a stretch for more hamstring work.",
        ),
        "Barbell_Deadlift" to Variation(
            "Trap_Bar_Deadlift", "Handles at your sides: easier on the lower back.",
            "Deficit_Deadlift", "Standing on a small plate adds range and strength off the floor.",
        ),
        "Lying_Leg_Curls" to Variation(
            "Seated_Leg_Curl", "More stable and easier to keep the hips still.",
            "Glute_Ham_Raise", "Your bodyweight as the load: very demanding on the hamstrings.",
        ),
        "Seated_Leg_Curl" to Variation(
            "Ball_Leg_Curl", "Light, controlled curl using an exercise ball.",
            "Lying_Leg_Curls", "Hips extended, so the hamstrings work at a longer length.",
        ),
        "Barbell_Hip_Thrust" to Variation(
            "Butt_Lift_Bridge", "Bodyweight bridge from the floor to learn the glute squeeze.",
            "Single_Leg_Glute_Bridge", "One leg at a time: much harder and fixes imbalances.",
        ),
        "Standing_Calf_Raises" to Variation(
            "Seated_Calf_Raise", "Seated and supported, easier to control.",
            "Calf_Raise_On_A_Dumbbell", "Single leg with a full stretch at the bottom.",
        ),
        "Seated_Calf_Raise" to Variation(
            "Calf_Press_On_The_Leg_Press_Machine", "Fully supported on the leg press.",
            "Standing_Calf_Raises", "Straight knee works the bigger calf muscle harder.",
        ),
        // ---- Chest ----
        "Barbell_Bench_Press_-_Medium_Grip" to Variation(
            "Dumbbell_Bench_Press", "Each arm moves freely: easier on the shoulders.",
            "Close-Grip_Barbell_Bench_Press", "Narrower grip loads the triceps and needs tighter control.",
        ),
        "Dumbbell_Bench_Press" to Variation(
            "Leverage_Chest_Press", "Machine guides the path, so you just push.",
            "Barbell_Bench_Press_-_Medium_Grip", "Heavier loading for strength.",
        ),
        "Leverage_Chest_Press" to Variation(
            "Incline_Push-Up", "Hands on a bench: an easier push-up.",
            "Dumbbell_Bench_Press", "Free weights need more control from your shoulders.",
        ),
        "Incline_Dumbbell_Press" to Variation(
            "Leverage_Incline_Chest_Press", "Machine guides the path, so you just push.",
            "Arnold_Dumbbell_Press", "Steeper angle with a twist: more shoulder and upper chest.",
        ),
        "Incline_Cable_Flye" to Variation(
            "Butterfly", "Pec deck machine: fixed path, easy to feel the chest.",
            "Incline_Dumbbell_Flyes", "Free weights with a bigger stretch at the bottom.",
        ),
        "Cable_Crossover" to Variation(
            "Butterfly", "Pec deck machine: fixed path, easy to feel the chest.",
            "Dumbbell_Flyes", "Free weights with a bigger stretch at the bottom.",
        ),
        // ---- Back ----
        "Seated_Cable_Rows" to Variation(
            "Leverage_Iso_Row", "Chest-supported machine: no lower-back strain.",
            "T-Bar_Row_with_Handle", "Heavier row that also trains you to hold your torso still.",
        ),
        "Wide-Grip_Lat_Pulldown" to Variation(
            "Band_Assisted_Pull-Up", "A band takes some of your weight.",
            "Pullups", "Lifting your own bodyweight: the classic back builder.",
        ),
        "Close-Grip_Front_Lat_Pulldown" to Variation(
            "Wide-Grip_Lat_Pulldown", "A grip many people find easier to feel.",
            "Chin-Up", "Bodyweight with palms facing you: back and biceps.",
        ),
        "Bent_Over_Barbell_Row" to Variation(
            "Dumbbell_Incline_Row", "Chest on a bench: no lower-back strain.",
            "T-Bar_Row_with_Handle", "Heavier loading through a fixed bar path.",
        ),
        "One-Arm_Dumbbell_Row" to Variation(
            "Seated_Cable_Rows", "Seated and stable, both arms together.",
            "Bent_Over_Barbell_Row", "Both arms, heavier, with your torso unsupported.",
        ),
        "Dumbbell_Incline_Row" to Variation(
            "Leverage_Iso_Row", "Machine guides the path.",
            "One-Arm_Dumbbell_Row", "One arm at a time with more weight and range.",
        ),
        // ---- Shoulders ----
        "Dumbbell_Shoulder_Press" to Variation(
            "Leverage_Shoulder_Press", "Machine guides the path: easier on the shoulders.",
            "Standing_Dumbbell_Press", "Standing makes your core work to keep you steady.",
        ),
        "Barbell_Shoulder_Press" to Variation(
            "Dumbbell_Shoulder_Press", "Seated with dumbbells: more comfortable for most shoulders.",
            "Standing_Military_Press", "Standing, full-body strength press.",
        ),
        "Side_Lateral_Raise" to Variation(
            "Lateral_Raise_-_With_Bands", "Bands are lightest at the bottom, so it's easier to start.",
            "Cable_Seated_Lateral_Raise", "Cable keeps tension on the whole way.",
        ),
        "Reverse_Flyes" to Variation(
            "Reverse_Machine_Flyes", "Machine version: easy to keep good form.",
            "Face_Pull", "Adds outward rotation, great for shoulder health and posture.",
        ),
        "Face_Pull" to Variation(
            "Reverse_Machine_Flyes", "Machine version: easy to keep good form.",
            "Cable_Rope_Rear-Delt_Rows", "Heavier row aimed at the rear shoulders.",
        ),
        // ---- Arms ----
        "Triceps_Pushdown_-_Rope_Attachment" to Variation(
            "Triceps_Pushdown", "Straight bar: easier to push more steadily.",
            "Dips_-_Triceps_Version", "Your bodyweight: a big step up.",
        ),
        "Cable_Rope_Overhead_Triceps_Extension" to Variation(
            "Triceps_Pushdown_-_Rope_Attachment", "Arms by your sides: easier on the elbows.",
            "EZ-Bar_Skullcrusher", "Free weight lying on a bench: more load on the long head.",
        ),
        "Dumbbell_Bicep_Curl" to Variation(
            "Machine_Bicep_Curl", "Machine keeps your elbows in place.",
            "Incline_Dumbbell_Curl", "Arms behind you for a bigger stretch on the biceps.",
        ),
        "Hammer_Curls" to Variation(
            "Cable_Hammer_Curls_-_Rope_Attachment", "Cable gives smooth, even resistance.",
            "Incline_Hammer_Curls", "Leaning back stops you swinging and adds stretch.",
        ),
        "EZ-Bar_Curl" to Variation(
            "Dumbbell_Bicep_Curl", "Each arm free, easier on the wrists.",
            "Barbell_Curl", "Straight bar allows the heaviest curl.",
        ),
    )

    /** The easier and harder options for [exerciseId]. Swapped-in exercises point back the way they came. */
    fun of(exerciseId: String): Variation? {
        val own = MAP[exerciseId]
        val cameFromEasier = MAP.entries.firstOrNull { it.value.harderId == exerciseId }
        val cameFromHarder = MAP.entries.firstOrNull { it.value.easierId == exerciseId }
        val v = Variation(
            easierId = own?.easierId ?: cameFromEasier?.key,
            easierWhy = own?.easierWhy ?: cameFromEasier?.let { "Back to the version you came from." },
            harderId = own?.harderId ?: cameFromHarder?.key,
            harderWhy = own?.harderWhy ?: cameFromHarder?.let { "Back up to the version you came from." },
        )
        return if (v.easierId == null && v.harderId == null) null else v
    }

    /** Every exercise id used, for checking against the bundled list. */
    fun allIds(): Set<String> = MAP.keys + MAP.values.flatMap { listOfNotNull(it.easierId, it.harderId) }

    const val WHEN_EASIER = "Go easier if your form breaks down, something hurts, or you're still learning the movement."
    const val WHEN_HARDER =
        "Go harder when you hit the top of the rep range with good form for 2 sessions running and it feels too easy."
}
