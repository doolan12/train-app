package com.doolan.train.training

import java.time.LocalDate
import java.time.temporal.ChronoUnit

object Progression {

    /** The most recent logged sets for an exercise. */
    fun lastLog(exerciseId: String, sessions: List<Session>): ExerciseLog? =
        sessions.asReversed().firstNotNullOfOrNull { s ->
            s.exercises.firstOrNull { it.exerciseId == exerciseId && it.sets.isNotEmpty() }
        }

    /**
     * Rule: if last time every programmed set reached the top of the rep range,
     * add the slot's increment to the first set's weight. Otherwise repeat it.
     * Returns null when the exercise has never been logged.
     */
    fun suggestedWeight(slot: Slot, sessions: List<Session>): Double? {
        val last = lastLog(slot.exerciseId, sessions) ?: return null
        val working = last.sets.first().weightKg
        return if (hitTopOfRange(slot, last)) working + slot.incrementKg else working
    }

    fun hitTopOfRange(slot: Slot, last: ExerciseLog): Boolean =
        last.sets.size >= slot.sets && last.sets.all { it.reps >= slot.repMax }

    /** Sessions logged since this programme started. */
    fun sessionsInProgram(program: Program, sessions: List<Session>): List<Session> =
        sessions.filter { it.date >= program.startDate }

    /** Rotates through the programme's days in order. */
    fun nextDayIndex(program: Program, sessions: List<Session>): Int {
        val last = sessionsInProgram(program, sessions).lastOrNull() ?: return 0
        return (last.dayIndex + 1) % program.days.size
    }

    fun weekNumber(program: Program, today: LocalDate): Int {
        val start = LocalDate.parse(program.startDate)
        val days = ChronoUnit.DAYS.between(start, today).coerceAtLeast(0)
        return (days / 7).toInt() + 1
    }

    fun blockFinished(program: Program, today: LocalDate): Boolean =
        weekNumber(program, today) > program.weeks

    /** Starts a workout, filling in suggested weights. */
    fun newDraft(program: Program, dayIndex: Int, sessions: List<Session>, today: LocalDate): Draft =
        Draft(
            dayIndex = dayIndex,
            date = today.toString(),
            exercises = program.days[dayIndex].slots.map { slot ->
                val w = suggestedWeight(slot, sessions)?.let(::formatKg) ?: ""
                DraftExercise(slot.exerciseId, List(slot.sets) { DraftSet(weight = w) })
            },
        )

    /** Turns a finished draft into a session. Only ticked sets with numbers are kept. */
    fun toSession(program: Program, draft: Draft): Session {
        val day = program.days[draft.dayIndex]
        val logs = draft.exercises.mapIndexedNotNull { i, ex ->
            val slot = day.slots.getOrNull(i) ?: return@mapIndexedNotNull null
            val sets = ex.sets.mapNotNull { s ->
                val w = s.weight.toDoubleOrNull()
                val r = s.reps.toIntOrNull()
                if (s.done && w != null && r != null && r > 0) SetLog(w, r) else null
            }
            if (sets.isEmpty()) null else ExerciseLog(ex.exerciseId, slot.sets, slot.repMin, slot.repMax, sets)
        }
        return Session(
            date = draft.date,
            dayIndex = draft.dayIndex,
            dayName = day.name,
            week = weekNumber(program, LocalDate.parse(draft.date)),
            exercises = logs,
        )
    }
}
