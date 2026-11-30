package com.doolan.train.food

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AustralianFoodsTest {

    private fun f(name: String, kcal: Double = 100.0) = FoodItem(name, AustralianFoods.SOURCE, kcal, 1.0, 1.0, 1.0)

    private val sample = listOf(
        f("Sauce, pasta, bolognese, homemade using beef mince"),
        f("Beef, mince, lower fat, raw", 129.0),
        f("Beef, mince, lower fat, stir-fried, no added fat", 160.0),
        f("Egg, chicken, whole, raw"),
        f("Tomato, common, raw"),
        f("Chicken, breast, lean flesh, grilled, no added fat"),
    )

    @Test
    fun pluralsAndWordOrderMatch() {
        assertEquals("Egg, chicken, whole, raw", AustralianFoods.search(sample, "eggs").first().name)
        assertEquals("Tomato, common, raw", AustralianFoods.search(sample, "tomatoes").first().name)
        assertEquals(
            "Chicken, breast, lean flesh, grilled, no added fat",
            AustralianFoods.search(sample, "breast chicken").first().name,
        )
    }

    @Test
    fun namesStartingWithTheWordComeFirst() {
        val hits = AustralianFoods.search(sample, "mince")
        assertEquals("Beef, mince, lower fat, raw", hits.first().name)
        assertEquals("Sauce, pasta, bolognese, homemade using beef mince", hits.last().name)
    }

    @Test
    fun mealPlanMatchingPrefersCookedWhenAsked() {
        val hits = AustralianFoods.bestMatches(sample, "Beef mince 5% fat, cooked")
        assertEquals("Beef, mince, lower fat, stir-fried, no added fat", hits.first().name)
        val raw = AustralianFoods.bestMatches(sample, "Beef mince, raw")
        assertEquals("Beef, mince, lower fat, raw", raw.first().name)
        assertTrue(AustralianFoods.bestMatches(sample, "Kangaroo steak").isEmpty())
    }

    @Test
    fun bundledDatabaseLoads() {
        val all = AustralianFoods.parse(File("src/main/assets/afcd.json").readText())
        assertTrue(all.size > 1500)
        assertTrue(AustralianFoods.search(all, "vegemite").isNotEmpty())
        assertTrue(AustralianFoods.search(all, "kangaroo").isNotEmpty())
        val rice = AustralianFoods.search(all, "rice white cooked")
        assertTrue(rice.none { "uncooked" in it.name.lowercase() })
        val breast = AustralianFoods.search(all, "chicken breast raw").first()
        assertTrue(breast.protein100 in 18.0..26.0)
        assertTrue(breast.kcal100 in 80.0..140.0)
    }

    @Test
    fun plainFoodBeatsProcessed() {
        fun f(n: String) = FoodItem(name = n, source = "Australia (FSANZ)", kcal100 = 100.0, protein100 = 1.0, fat100 = 0.0, carbs100 = 20.0)
        val list = listOf(f("Banana chip"), f("Banana, frozen"), f("Banana, cavendish, peeled, raw"), f("Bread, banana"))
        assertEquals("Banana, cavendish, peeled, raw", AustralianFoods.search(list, "banana").first().name)
    }
}
