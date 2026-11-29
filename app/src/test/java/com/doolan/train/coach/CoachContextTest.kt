package com.doolan.train.coach

import com.doolan.train.food.FoodEntry
import com.doolan.train.food.FoodItem
import com.doolan.train.food.Meal
import com.doolan.train.macros.ActivityLevel
import com.doolan.train.macros.Goal
import com.doolan.train.macros.MacroTargets
import com.doolan.train.macros.Profile
import com.doolan.train.macros.Sex
import com.doolan.train.training.LiftGoal
import com.doolan.train.training.ProgramGenerator
import com.doolan.train.training.RunLog
import com.doolan.train.training.RunPlanner
import com.doolan.train.training.RunTarget
import com.doolan.train.training.RunType
import com.doolan.train.training.WeekPlanner
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CoachContextTest {

    private val today = LocalDate.of(2026, 11, 29)
    private val oats = FoodItem("Oats", "USDA", 380.0, 13.0, 6.0, 68.0)

    private fun data() = CoachData(
        today = today,
        profile = Profile(34, Sex.MALE, 180.0, 84.0, ActivityLevel.MODERATE, Goal.LOSE_SLOW, 3),
        targets = MacroTargets(2511, 168, 70, 290),
        week = WeekPlanner.build(
            setOf(1, 2, 4, 5, 6),
            WeekPlanner.fit(true, 3, true, 5),
            ProgramGenerator.legDays(3),
            null,
            null,
        ),
        program = ProgramGenerator.generate(LiftGoal.STRENGTH, 3, today),
        sessions = emptyList(),
        runPlan = RunPlanner.generate(RunTarget.MARATHON, 20.0, today, 2),
        runs = listOf(RunLog("2026-11-28", 1, 0, RunType.TEMPO, 8.0, 8.0, 2400)),
        food = listOf(
            FoodEntry("2026-11-29", Meal.BREAKFAST, oats, 100.0),
            FoodEntry("2026-11-28", Meal.BREAKFAST, oats, 200.0),
        ),
        exerciseName = { it.replace('_', ' ') },
    )

    @Test
    fun summaryCoversEverything() {
        val s = CoachContext.summary(data())
        assertTrue(s, s.contains("34, male, 180 cm, 84 kg"))
        assertTrue(s, s.contains("2511 kcal, protein 168 g"))
        assertTrue(s, s.contains("Mon not training"))
        assertTrue(s, s.contains("Sun Long run"))
        assertTrue(s, s.contains("Weights: Strength, 3 days a week, week 1 of 8"))
        assertTrue(s, s.contains("Hack Squat 5x3-5"))
        assertTrue(s, s.contains("Marathon plan, 2 runs a week, week 1 of 8"))
        assertTrue(s, s.contains("Tempo run 8 km in 40:00 (5:00 /km)"))
        assertTrue(s, s.contains("Food today so far: 380 kcal"))
        assertTrue(s, s.contains("last 7 days (1 days logged), daily average: 760 kcal"))
    }

    @Test
    fun emptyAppStillWorks() {
        val s = CoachContext.summary(
            CoachData(today, null, null, null, null, emptyList(), null, emptyList(), emptyList()) { it },
        )
        assertTrue(s, s.contains("not filled in yet"))
    }

    @Test
    fun systemPromptSetsSafeRules() {
        val p = CoachContext.systemPrompt(data())
        assertTrue(p.contains("GP or physio"))
        assertTrue(p.contains("USER DATA"))
        assertTrue(p.contains("Today is 2026-11-29 (Sunday)"))
    }
}
