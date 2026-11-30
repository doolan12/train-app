package com.doolan.train.food

import org.junit.Assert.assertEquals
import org.junit.Test

class FoodMathTest {

    private val chicken = FoodItem("Chicken breast, cooked", "USDA", 165.0, 31.0, 3.6, 0.0)
    private val rice = FoodItem("Rice, white, cooked", "USDA", 130.0, 2.7, 0.3, 28.0)

    @Test
    fun scalesByGrams() {
        val t = FoodMath.forGrams(chicken, 200.0)
        assertEquals(330.0, t.kcal, 1e-9)
        assertEquals(62.0, t.protein, 1e-9)
        assertEquals(7.2, t.fat, 1e-9)
    }

    @Test
    fun totalsAddUp() {
        val entries = listOf(
            FoodEntry("2026-11-29", Meal.LUNCH, chicken, 150.0),
            FoodEntry("2026-11-29", Meal.LUNCH, rice, 200.0),
        )
        val t = FoodMath.total(entries)
        assertEquals(247.5 + 260.0, t.kcal, 1e-9)
        assertEquals(46.5 + 5.4, t.protein, 1e-9)
        assertEquals(56.0, t.carbs, 1e-9)
    }

    @Test
    fun recentFoodsAreNewestFirstWithoutRepeats() {
        val entries = listOf(
            FoodEntry("2026-11-28", Meal.LUNCH, chicken, 150.0),
            FoodEntry("2026-11-28", Meal.LUNCH, rice, 200.0),
            FoodEntry("2026-11-29", Meal.DINNER, chicken, 180.0),
        )
        assertEquals(listOf(chicken, rice), FoodMath.recentFoods(entries))
    }

    @Test
    fun caloriesFromMacros() {
        assertEquals(4 * 10 + 4 * 20 + 9 * 5.0, FoodMath.kcalFromMacros(10.0, 5.0, 20.0), 1e-9)
    }

    @Test
    fun streakCountsDaysInARow() {
        val today = java.time.LocalDate.of(2026, 11, 30)
        fun e(d: String) = FoodEntry(d, Meal.LUNCH, rice, 100.0)
        assertEquals(3, FoodMath.streak(listOf(e("2026-11-30"), e("2026-11-29"), e("2026-11-28"), e("2026-11-26")), today))
        // Today not logged yet still keeps yesterday's streak.
        assertEquals(2, FoodMath.streak(listOf(e("2026-11-29"), e("2026-11-28")), today))
        assertEquals(0, FoodMath.streak(listOf(e("2026-11-27")), today))
    }
}
