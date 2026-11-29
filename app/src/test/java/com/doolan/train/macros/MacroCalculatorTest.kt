package com.doolan.train.macros

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroCalculatorTest {

    private val man = Profile(
        age = 34, sex = Sex.MALE, heightCm = 180.0, weightKg = 81.0,
        activity = ActivityLevel.MODERATE, goal = Goal.MAINTAIN, trainingDays = 3,
    )

    @Test
    fun bmrMatchesMifflinStJeorForMen() {
        // 10*81 + 6.25*180 - 5*34 + 5 = 1770
        assertEquals(1770.0, MacroCalculator.bmr(man), 0.001)
    }

    @Test
    fun bmrMatchesMifflinStJeorForWomen() {
        val woman = man.copy(sex = Sex.FEMALE)
        // 1770 - 5 - 161 = 1604
        assertEquals(1604.0, MacroCalculator.bmr(woman), 0.001)
    }

    @Test
    fun maintainSplitsMacrosCorrectly() {
        val r = MacroCalculator.calculate(man)
        // 1770 * 1.55 = 2743.5
        assertEquals(2744, r.maintenance)
        assertEquals(2744, r.targets.calories)
        assertEquals(162, r.targets.proteinG)   // 2.0 * 81
        assertEquals(76, r.targets.fatG)        // 2743.5 * 0.25 / 9 = 76.2
        assertEquals(352, r.targets.carbsG)     // (2743.5 - 648 - 685.9) / 4 = 352.4
        assertFalse(r.belowFloor)
    }

    @Test
    fun loseAndGainAdjustCalories() {
        assertEquals(2195, MacroCalculator.calculate(man.copy(goal = Goal.LOSE)).targets.calories)
        // 2743.5 * 0.9 = 2469.15
        assertEquals(2469, MacroCalculator.calculate(man.copy(goal = Goal.LOSE_SLOW)).targets.calories)
        assertEquals(3018, MacroCalculator.calculate(man.copy(goal = Goal.GAIN)).targets.calories)
    }

    private val smallWoman = Profile(
        age = 60, sex = Sex.FEMALE, heightCm = 150.0, weightKg = 50.0,
        activity = ActivityLevel.SEDENTARY, goal = Goal.LOSE, trainingDays = 2,
    )

    @Test
    fun floorIsAppliedByDefault() {
        // 500 + 937.5 - 300 - 161 = 976.5; *1.2 = 1171.8; *0.8 = 937.4
        val r = MacroCalculator.calculate(smallWoman)
        assertTrue(r.belowFloor)
        assertEquals(937, r.rawTarget)
        assertEquals(1200, r.targets.calories)
    }

    @Test
    fun floorCanBeOverriddenOnPurpose() {
        val r = MacroCalculator.calculate(smallWoman, allowBelowFloor = true)
        assertTrue(r.belowFloor)
        assertEquals(937, r.targets.calories)
    }

    @Test
    fun activityComesFromWeightsAndSportSessions() {
        assertEquals(ActivityLevel.SEDENTARY, MacroCalculator.activityFromSessions(0))
        assertEquals(ActivityLevel.LIGHT, MacroCalculator.activityFromSessions(3))
        assertEquals(ActivityLevel.MODERATE, MacroCalculator.activityFromSessions(5)) // 3 weights + 2 soccer
        assertEquals(ActivityLevel.VERY, MacroCalculator.activityFromSessions(6))
        assertEquals(ActivityLevel.EXTRA, MacroCalculator.activityFromSessions(8))
    }

    @Test
    fun runningCaloriesAreAddedBeforeTheGoal() {
        // 81 kg * 20 km / 7 = 231.4 kcal a day
        assertEquals(231.43, MacroCalculator.runKcalPerDay(81.0, 20.0), 0.01)
        val extra = MacroCalculator.runKcalPerDay(81.0, 20.0)
        val maintain = MacroCalculator.calculate(man, extraKcalPerDay = extra)
        assertEquals(2975, maintain.maintenance) // 2743.5 + 231.4
        assertEquals(2975, maintain.targets.calories)
        val cut = MacroCalculator.calculate(man.copy(goal = Goal.LOSE_SLOW), extraKcalPerDay = extra)
        assertEquals(2677, cut.targets.calories) // 2974.9 * 0.9
    }

    @Test
    fun carbsNeverGoNegative() {
        val t = MacroCalculator.split(calories = 1000.0, weightKg = 150.0)
        assertEquals(0, t.carbsG)
    }

    @Test
    fun parsingRejectsBadInput() {
        val (p, err) = MacroCalculator.parseProfile("12", Sex.MALE, "180", "81", ActivityLevel.MODERATE, Goal.MAINTAIN, 3)
        assertNull(p)
        assertNotNull(err)
        val (ok, noErr) = MacroCalculator.parseProfile("34", Sex.MALE, "180", "81.5", ActivityLevel.MODERATE, Goal.MAINTAIN, 3)
        assertNotNull(ok)
        assertNull(noErr)
    }
}
