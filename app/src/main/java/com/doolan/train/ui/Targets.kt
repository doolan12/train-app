package com.doolan.train.ui

import com.doolan.train.data.ProfileStore
import com.doolan.train.data.TrainingStore
import com.doolan.train.macros.MacroCalculator
import com.doolan.train.macros.MacroTargets
import com.doolan.train.training.RunPlanner
import java.time.LocalDate

/**
 * Today's targets from saved settings, worked out the same way as the Macros screen:
 * your own targets if switched on, otherwise the calculator (using the Week plan if switched on).
 */
fun savedTargets(profileStore: ProfileStore, trainingStore: TrainingStore, today: LocalDate): MacroTargets? {
    if (profileStore.useCustom) profileStore.loadCustom()?.let { return it }
    val profile = profileStore.loadProfile() ?: return null
    val week = trainingStore.loadWeekPlan()
    val run = trainingStore.loadRunProgram()
    val planActive = week != null && profileStore.useWeekPlan
    val activity = if (week != null && planActive) {
        MacroCalculator.activityFromSessions(week.liftDays + profileStore.sportSessions)
    } else {
        profile.activity
    }
    val weeklyKm = if (week != null && planActive && week.runsPerWeek > 0 && run != null) {
        run.weeks[RunPlanner.weekNumber(run, today).coerceIn(1, run.weeks.size) - 1].totalKm
    } else {
        0.0
    }
    return MacroCalculator.calculate(
        profile.copy(activity = activity),
        profileStore.allowBelowFloor,
        MacroCalculator.runKcalPerDay(profile.weightKg, weeklyKm),
    ).targets
}
