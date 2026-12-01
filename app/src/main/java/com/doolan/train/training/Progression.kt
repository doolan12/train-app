package com.doolan.train.training

import java.time.LocalDate
import java.time.temporal.ChronoUnit

object Progression {

    /** The most recent logged sets for an exercise. */
    fun lastLog(exerciseId: String, sessions: List<Session>): ExerciseLog? =
        sessions.asReversed().firstNotNullOfOrNull { s ->
            s.exercises.firstOrNull { it.exerciseId == exerciseId && it.sets.isNotEmpty() }
        }

    /** Today's weight and, when it changed for a reason, a short explanation. */
    data class Suggestion(val weightKg: Double, val note: String? = null)

    /**
     * Double progression, like most coaches use:
     *  - every set hit the top of the rep range last time → add the slot's increment;
     *  - stuck at the same weight for 3 normal sessions with no more reps → drop 10% and build back up;
     *  - otherwise repeat the weight and aim for more reps.
     * Deload-week sessions are ignored. Returns null when the exercise has never been logged.
     */
    fun suggestion(slot: Slot, sessions: List<Session>): Suggestion? {
        val history = sessions.filter { !ProgramGenerator.isDeloadWeek(it.week) }
            .mapNotNull { s -> s.exercises.firstOrNull { it.exerciseId == slot.exerciseId && it.sets.isNotEmpty() } }
            .map(::straight)
        val last = history.lastOrNull() ?: lastLog(slot.exerciseId, sessions)?.let(::straight) ?: return null
        val working = last.sets.first().weightKg
        if (hitTopOfRange(slot, last)) {
            // Triple progression: when the next weight is a big jump, earn it with an extra set first.
            if (Analytics.bigJump(working, slot.incrementKg) && last.sets.size <= slot.sets) {
                return Suggestion(
                    working,
                    "You hit every rep. The next weight is a big jump, so first do one extra set at " +
                        "${formatKg(working)} kg (tap + Set), then go up next time.",
                )
            }
            return Suggestion(working + slot.incrementKg, "You hit every rep last time, so +${formatKg(slot.incrementKg)} kg.")
        }
        // Autoregulation: if you noted 4+ reps left on average, the weight was too light.
        val rirs = last.sets.mapNotNull { it.rir }
        if (rirs.size >= (last.sets.size + 1) / 2 && rirs.average() >= 4 && working > 0) {
            return Suggestion(
                working + slot.incrementKg,
                "Last time felt easy (about ${rirs.average().toInt()} reps left), so +${formatKg(slot.incrementKg)} kg.",
            )
        }
        if (stalled(slot, history)) {
            val step = if (slot.incrementKg > 0) slot.incrementKg / 2 else 1.25
            val reset = (Math.floor(working * 0.9 / step) * step).coerceAtLeast(step)
            return Suggestion(
                reset,
                "Stuck at ${formatKg(working)} kg for 3 sessions, so drop 10% and build back up. " +
                    "This usually breaks the plateau within a few weeks.",
            )
        }
        return Suggestion(working)
    }

    fun suggestedWeight(slot: Slot, sessions: List<Session>): Double? = suggestion(slot, sessions)?.weightKg

    /** The main working sets only (drop sets left out), so they don't drag progress decisions down. */
    private fun straight(e: ExerciseLog): ExerciseLog = e.copy(sets = e.sets.filter { !it.drop }.ifEmpty { e.sets })

    /** The same weight 3 sessions running, never reaching the top of the range, and no more total reps. */
    fun stalled(slot: Slot, history: List<ExerciseLog>): Boolean {
        val lastThree = history.takeLast(3)
        if (lastThree.size < 3) return false
        val w = lastThree.first().sets.first().weightKg
        if (lastThree.any { it.sets.first().weightKg != w || hitTopOfRange(slot, it) }) return false
        return lastThree.last().sets.sumOf { it.reps } <= lastThree.first().sets.sumOf { it.reps }
    }

    fun hitTopOfRange(slot: Slot, last: ExerciseLog): Boolean =
        last.sets.size >= minOf(slot.sets, last.targetSets.coerceAtLeast(1)) && last.sets.all { it.reps >= slot.repMax }

    /**
     * Warm-up sets before a heavy lift (not logged): building up so the working sets feel smooth.
     * Barbell lifts start with the empty 20 kg bar.
     */
    fun warmups(exerciseId: String, workKg: Double): List<SetLog> {
        if (workKg < 30) return emptyList()
        val barbell = exerciseId.contains("Barbell") || exerciseId.contains("Deadlift")
        val steps = listOf(0.4 to 10, 0.6 to 6, 0.8 to 3)
        val sets = steps.map { (pct, reps) -> SetLog(roundPlate(workKg * pct), reps) }
        val first = if (barbell) listOf(SetLog(20.0, 10)) else emptyList()
        return (first + sets).filter { it.weightKg < workKg && (!barbell || it.weightKg >= 20) }.distinctBy { it.weightKg }
    }

    private fun roundPlate(kg: Double) = Math.round(kg / 2.5) * 2.5

    /**
     * Applies an edit to set [index] and copies the new weight or reps down to the later sets that
     * aren't ticked and are still blank or still showed the old value, so one entry fills the rest.
     * Sets you've already changed or ticked off are left alone.
     */
    fun fillDown(sets: List<DraftSet>, index: Int, new: DraftSet): List<DraftSet> {
        val old = sets.getOrNull(index) ?: return sets
        return sets.mapIndexed { j, s ->
            when {
                j == index -> new
                j < index || s.done || s.drop != new.drop -> s
                else -> s.copy(
                    weight = if (new.weight != old.weight && (s.weight.isBlank() || s.weight == old.weight)) new.weight else s.weight,
                    reps = if (new.reps != old.reps && (s.reps.isBlank() || s.reps == old.reps)) new.reps else s.reps,
                )
            }
        }
    }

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
            exercises = program.days[dayIndex].slots.mapIndexed { index, slot ->
                val week = weekNumber(program, today)
                val sets = ProgramGenerator.setsFor(program, slot, week)
                var draftSets = prefill(slot, sessions, sets)
                // No drop sets in an easy (deload) week.
                val taper = slot.lowerBody && ProgramGenerator.runLoad(program, week) == ProgramGenerator.RunLoad.TAPER
                if (slot.dropSet && !ProgramGenerator.isDeloadWeek(week) && !taper) {
                    draftSets = draftSets + SetTricks.dropSet(draftSets.last())
                }
                DraftExercise(slot.exerciseId, draftSets, slotIndex = index, group = slot.pair)
            },
            startedAt = java.time.LocalDateTime.now().withNano(0).toString(),
        )

    /** The programme slot for draft exercise [i] (null for an exercise added just for today). */
    fun slotFor(program: Program, draft: Draft, i: Int): Slot? {
        val ex = draft.exercises.getOrNull(i) ?: return null
        return program.days[draft.dayIndex].slots.getOrNull(ex.slotIndex ?: i)
    }

    /**
     * Today's sets filled in from your previous workout of this exercise:
     *  - same weight as last time → last time's reps for each set, so you just try to beat them;
     *  - weight going up (or dropping after a stall) → the bottom of the rep range at the new weight;
     *  - never done before → left blank.
     * Nothing counts until you tick the set, so you only change what's different.
     */
    fun prefill(slot: Slot, sessions: List<Session>, setCount: Int): List<DraftSet> {
        val weight = suggestedWeight(slot, sessions) ?: return List(setCount) { DraftSet() }
        val last = lastLog(slot.exerciseId, sessions)
        val w = formatKg(weight)
        val sameWeight = last != null && last.sets.first().weightKg == weight
        return List(setCount) { i ->
            val reps = if (sameWeight) {
                last!!.sets.getOrNull(i)?.reps ?: last.sets.last().reps
            } else {
                slot.repMin
            }
            DraftSet(weight = w, reps = reps.toString())
        }
    }

    /** Turns a finished draft into a session. Only ticked sets with numbers are kept. */
    /**
     * Turns a finished draft into a session. Only ticked sets with numbers are kept.
     * [timedIds] are exercises held for time, where the "reps" box holds seconds and no weight is needed.
     */
    fun toSession(
        program: Program,
        draft: Draft,
        timedIds: Set<String> = emptySet(),
        now: java.time.LocalDateTime = java.time.LocalDateTime.now(),
    ): Session {
        val day = program.days[draft.dayIndex]
        val week = weekNumber(program, LocalDate.parse(draft.date))
        val logs = draft.exercises.mapIndexedNotNull { i, ex ->
            val slot = slotFor(program, draft, i)
            val timed = ex.exerciseId in timedIds
            val sets = ex.sets.mapNotNull { s ->
                val w = s.weight.toDoubleOrNull() ?: if (timed) 0.0 else null
                val r = s.reps.toIntOrNull()
                if (s.done && w != null && r != null && r > 0) SetLog(w, r, s.rir.toIntOrNull(), s.drop) else null
            }
            if (sets.isEmpty()) return@mapIndexedNotNull null
            if (slot == null) {
                ExerciseLog(ex.exerciseId, sets.size, 8, 12, sets, timed)
            } else {
                ExerciseLog(ex.exerciseId, ProgramGenerator.setsFor(program, slot, week), slot.repMin, slot.repMax, sets, timed)
            }
        }
        val minutes = draft.startedAt?.let {
            runCatching { java.time.Duration.between(java.time.LocalDateTime.parse(it), now).toMinutes().toInt() }.getOrNull()
        }?.takeIf { it in 1..600 }
        return Session(
            date = draft.date,
            dayIndex = draft.dayIndex,
            dayName = day.name,
            week = week,
            exercises = logs,
            minutes = minutes,
        )
    }
}
