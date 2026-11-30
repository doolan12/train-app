package com.doolan.train.training

import kotlinx.serialization.Serializable

/** One exercise from the bundled Free Exercise DB (public domain). */
@Serializable
data class Exercise(
    val id: String,
    val name: String,
    val category: String = "",
    val equipment: String? = null,
    val mechanic: String? = null,
    val level: String = "",
    val primaryMuscles: List<String> = emptyList(),
    val secondaryMuscles: List<String> = emptyList(),
    val instructions: List<String> = emptyList(),
    /** Start and end photos, e.g. "Hack_Squat/0.jpg". */
    val images: List<String> = emptyList(),
)

enum class LiftGoal(val label: String) {
    STRENGTH("Strength"),
    HYPERTROPHY("Muscle building"),
}

enum class SlotRole { MAIN, SECONDARY, ACCESSORY }

/** How the week's workouts are split up. */
enum class Split(val label: String, val detail: String) {
    AUTO("Best for my days", "Full body for 1–3 days, upper/lower for 4, push/pull/legs for 5–6."),
    FULL_BODY("Full body", "Every muscle each session. Most muscle growth per session for 1–3 days a week."),
    UPPER_LOWER("Upper / lower", "Alternate upper and lower body days."),
    PUSH_PULL_LEGS("Push / pull / legs", "Push (chest, shoulders, triceps), pull (back, biceps), legs. Longer, more focused sessions."),
}

enum class Experience(val label: String, val detail: String) {
    BEGINNER("Beginner", "Under a year of regular lifting"),
    INTERMEDIATE("Intermediate", "1 to 3 years"),
    ADVANCED("Advanced", "3+ years of consistent training"),
}

/** Muscle groups you can prioritise for extra weekly sets. */
enum class MuscleGroup(val label: String, val lower: Boolean) {
    CHEST("Chest", false),
    BACK("Back", false),
    SHOULDERS("Shoulders", false),
    ARMS("Arms", false),
    QUADS("Quads", true),
    HAMSTRINGS_GLUTES("Hamstrings & glutes", true),
    CALVES("Calves", true),
}

/** Movements to leave out, e.g. because of an old injury. Barbell back squat is never used. */
enum class Avoid(val label: String) {
    DEADLIFT("Deadlifts from the floor"),
    OVERHEAD("Overhead pressing"),
    BARBELL_BENCH("Barbell bench press"),
    BENT_ROW("Bent-over rows"),
    SPLIT_SQUAT("Lunges and split squats"),
}

/** How the programme was tailored. Older saved programmes get these defaults. */
@Serializable
data class ProgramOptions(
    val experience: Experience = Experience.INTERMEDIATE,
    val sessionMinutes: Int = 75,
    val priority: List<MuscleGroup> = emptyList(),
    val avoid: List<Avoid> = emptyList(),
    val split: Split = Split.AUTO,
    /** Your running plan, filled in from the Run tab so the weights can work around it. */
    val running: RunTarget? = null,
    /** Average planned running km a week. */
    val runKmPerWeek: Double = 0.0,
    /** ISO date of your race, if you have one. */
    val raceDate: String? = null,
    /** Use supersets and drop sets to fit the work into shorter sessions. */
    val timeSavers: Boolean = true,
)

/** One exercise in a programme day, with its sets, rep range and weight step. */
@Serializable
data class Slot(
    val exerciseId: String,
    val role: SlotRole,
    val lowerBody: Boolean = false,
    val sets: Int,
    val repMin: Int,
    val repMax: Int,
    val incrementKg: Double,
    /** Rest between sets, in seconds. */
    val restSec: Int = 90,
    /** Gets extra sets because it trains a priority muscle. */
    val priority: Boolean = false,
    /** Superset number within the day: slots with the same number are done back to back, then one rest. */
    val pair: Int? = null,
    /** Finish the last set with a drop set (lighter weight, straight away, to failure). */
    val dropSet: Boolean = false,
)

@Serializable
data class WorkoutDay(val name: String, val slots: List<Slot>)

@Serializable
data class Program(
    val goal: LiftGoal,
    val daysPerWeek: Int,
    /** ISO date, e.g. 2026-11-29 */
    val startDate: String,
    val weeks: Int = 8,
    val days: List<WorkoutDay>,
    val options: ProgramOptions = ProgramOptions(),
    /** Extra (or fewer) sets per muscle group from the recovery check, keyed by MuscleGroup name. */
    val setAdjust: Map<String, Int> = emptyMap(),
)

@Serializable
data class SetLog(
    val weightKg: Double,
    /** Reps, or seconds for a timed hold like a plank. */
    val reps: Int,
    /** Reps you had left in the tank, if you noted it. */
    val rir: Int? = null,
    /** A drop set: lighter weight straight after the set before. */
    val drop: Boolean = false,
)

@Serializable
data class ExerciseLog(
    val exerciseId: String,
    val targetSets: Int,
    val repMin: Int,
    val repMax: Int,
    val sets: List<SetLog>,
    /** Held for time (seconds) instead of counted reps. */
    val timed: Boolean = false,
)

@Serializable
data class Session(
    /** ISO date, e.g. 2026-11-29 */
    val date: String,
    val dayIndex: Int,
    val dayName: String,
    val week: Int,
    val exercises: List<ExerciseLog>,
    /** How long the workout took. */
    val minutes: Int? = null,
)

/** A workout in progress. Fields are kept as typed text so nothing is lost mid-edit. */
@Serializable
data class DraftSet(
    val weight: String = "",
    val reps: String = "",
    val done: Boolean = false,
    /** Reps left in the tank: "" (not noted), "0" … "4" (4 means 4 or more). */
    val rir: String = "",
    val drop: Boolean = false,
)

@Serializable
data class DraftExercise(
    val exerciseId: String,
    val sets: List<DraftSet>,
    /** Which programme exercise this is (so the list can be reordered); -1 = added just for today. */
    val slotIndex: Int? = null,
    /** Exercises with the same group number are a superset, done back to back. */
    val group: Int? = null,
)

@Serializable
data class Draft(
    val dayIndex: Int,
    val date: String,
    val exercises: List<DraftExercise>,
    /** When the workout started (local date-time), for the workout timer. */
    val startedAt: String? = null,
)

/** 60.0 -> "60", 62.5 -> "62.5" */
fun formatKg(kg: Double): String =
    if (kg % 1.0 == 0.0) kg.toLong().toString() else kg.toString()
