package com.doolan.train.coach

import com.doolan.train.food.FoodItem
import com.doolan.train.food.Meal
import com.doolan.train.macros.MacroTargets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MealPlannerTest {

    private val reply = """
        Here's your plan:
        ```json
        {"meals":[
          {"meal":"Breakfast","items":[
            {"name":"Rolled oats, raw","grams":80,"kcal_100g":379,"protein_100g":13.2,"fat_100g":6.5,"carbs_100g":67.7},
            {"name":"Milk, skim","grams":"250","kcal_100g":35,"protein_100g":3.5,"fat_100g":0.1,"carbs_100g":5}
          ]},
          {"meal":"Dinner","items":[
            {"name":"Salmon, cooked","grams":180,"protein_100g":25,"fat_100g":12,"carbs_100g":0},
            {"name":"","grams":100,"kcal_100g":100},
            {"name":"Rice","grams":0,"kcal_100g":130}
          ]},
          {"meal":"Snack","items":[{"name":"Greek yoghurt","grams":172,"kcal_100g":97,"protein_100g":9,"fat_100g":5,"carbs_100g":4}]},
          {"meal":"Supper","items":[{"name":"Toast","grams":35,"kcal_100g":250}]}
        ],"note":"Prep the rice ahead."}
        ```
    """.trimIndent()

    @Test
    fun readsAReplyWrappedInTextAndCodeFences() {
        val plan = MealPlanner.parsePlan(reply)!!
        assertEquals(4, plan.items.size) // blank name, zero grams and unknown meal skipped
        assertEquals("Prep the rice ahead.", plan.note)
        assertEquals(Meal.SNACKS, plan.items.last().meal)
        assertEquals(250.0, plan.items[1].grams, 0.0) // grams sent as text
        assertEquals(170.0, plan.items.last().grams, 0.0) // rounded to 5 g
        val salmon = plan.items[2].food
        assertEquals(25 * 4 + 12 * 9.0, salmon.kcal100, 1e-9) // kcal worked out when missing
        assertEquals(MealPlanner.SOURCE, salmon.source)
    }

    @Test
    fun junkGivesNoPlan() {
        assertNull(MealPlanner.parsePlan("Sorry, I can't help with that."))
        assertNull(MealPlanner.parsePlan("""{"meals":[]}"""))
        assertNull(MealPlanner.parsePlan("{ not json }"))
    }

    @Test
    fun mealNames() {
        assertEquals(Meal.SNACKS, MealPlanner.mealFrom("Snacks"))
        assertEquals(Meal.DINNER, MealPlanner.mealFrom(" dinner "))
        assertNull(MealPlanner.mealFrom("elevenses"))
    }

    @Test
    fun scalesAmountsWhenCaloriesAreOff() {
        val plan = MealPlan(listOf(PlannedFood(Meal.LUNCH, FoodItem("Rice", "AI estimate", 100.0, 2.0, 0.0, 22.0), 1000.0)))
        // 1000 kcal planned, 1200 wanted -> x1.2
        val (fitted, factor) = MealPlanner.fitToCalories(plan, 1200)
        assertEquals(1.2, factor, 1e-9)
        assertEquals(1200.0, fitted.items[0].grams, 0.0)
        // Within 5%: unchanged
        val (same, f2) = MealPlanner.fitToCalories(plan, 1040)
        assertEquals(1.0, f2, 0.0)
        assertEquals(plan, same)
    }

    @Test
    fun becomesDiaryEntriesForTheDay() {
        val plan = MealPlanner.parsePlan(reply)!!
        val entries = MealPlanner.toEntries(plan, "2026-11-30")
        assertEquals(plan.items.size, entries.size)
        assertTrue(entries.all { it.date == "2026-11-30" })
        assertEquals(Meal.BREAKFAST, entries[0].meal)
    }

    @Test
    fun promptCarriesTargetsAndPreferences() {
        val p = MealPlanner.systemPrompt(
            MacroTargets(2511, 168, 70, 290),
            listOf(Meal.LUNCH, Meal.DINNER),
            "No berries",
            "Weights: Full body A",
        )
        assertTrue(p.contains("2511 kcal"))
        assertTrue(p.contains("Plan only these meals: Lunch, Dinner."))
        assertTrue(p.contains("No berries"))
        assertTrue(p.contains("Weights: Full body A"))
        assertNotNull(MealPlanner.systemPrompt(MacroTargets(2000, 150, 60, 200), Meal.entries, "", null))
    }

    @Test
    fun usdaMatchMustBeClose() {
        val ai = FoodItem("Beef mince 5% fat, cooked", "AI estimate", 250.0, 26.0, 15.0, 0.0)
        val dried = FoodItem("Beef, dried, cured", "USDA", 153.0 * 3, 30.0, 2.0, 3.0) // 459 kcal: too far off
        val lean = FoodItem("Beef, ground, 95% lean meat / 5% fat, cooked", "USDA", 174.0, 26.0, 7.0, 0.0)
        assertEquals(lean, MealPlanner.chooseMatch(ai, listOf(dried, lean)))
        assertNull(MealPlanner.chooseMatch(ai, listOf(dried)))
    }

    @Test
    fun matchKeepsFriendlyNameAndAmount() {
        val item = PlannedFood(Meal.DINNER, FoodItem("Beef mince 5% fat, cooked", "AI estimate", 250.0, 26.0, 15.0, 0.0), 180.0)
        val usda = FoodItem("Beef, ground, 95% lean meat / 5% fat, cooked", "USDA", 174.0, 26.0, 7.0, 0.0)
        val checked = MealPlanner.applyMatch(item, usda)
        assertEquals("Beef mince 5% fat, cooked", checked.food.name)
        assertEquals("USDA", checked.food.source)
        assertEquals(7.0, checked.food.fat100, 0.0)
        assertEquals(180.0, checked.grams, 0.0)
        assertEquals("USDA: " + usda.name, checked.usdaMatch)
        val none = MealPlanner.applyMatch(item, null)
        assertTrue(none.checked)
        assertEquals(MealPlanner.SOURCE, none.food.source)
    }

    @Test
    fun usdaQueryDropsBrackets() {
        assertEquals("Greek yoghurt plain", MealPlanner.usdaQuery("Greek yoghurt (Chobani) plain"))
    }

    private fun food(name: String, kcal: Double) = FoodItem(name, MealPlanner.SOURCE, kcal, 20.0, 5.0, 10.0)

    @Test
    fun shoppingListAddsUpAcrossDays() {
        val mon = MealPlan(listOf(PlannedFood(Meal.DINNER, food("Chicken breast, raw", 120.0), 200.0)))
        val tue = MealPlan(
            listOf(
                PlannedFood(Meal.LUNCH, food("chicken breast, raw ", 120.0), 900.0),
                PlannedFood(Meal.BREAKFAST, food("Rolled oats", 380.0), 80.0),
            ),
        )
        val list = MealPlanner.shoppingList(listOf(DayPlan("2026-11-30", mon), DayPlan("2026-12-01", tue)))
        assertEquals(2, list.size)
        assertEquals("Chicken breast, raw", list[0].name)
        assertEquals(1100.0, list[0].grams, 0.01)
        assertEquals(2, list[0].days)
        assertEquals("1.1 kg", MealPlanner.amount(1100.0))
        assertEquals("80 g", MealPlanner.amount(80.0))
        assertEquals("2 kg", MealPlanner.amount(2000.0))
        assertTrue(MealPlanner.shoppingText(list).contains("• Rolled oats: 80 g"))
    }

    @Test
    fun redoingOneMealKeepsTheOthers() {
        val plan = MealPlan(
            listOf(
                PlannedFood(Meal.BREAKFAST, food("Oats", 400.0), 100.0),
                PlannedFood(Meal.DINNER, food("Steak", 200.0), 250.0),
            ),
        )
        val target = MealPlanner.mealTarget(plan, Meal.DINNER)
        assertEquals(500, target.calories)
        val fresh = MealPlan(listOf(PlannedFood(Meal.LUNCH, food("Salmon", 200.0), 250.0)))
        val result = MealPlanner.replaceMeal(plan, Meal.DINNER, fresh)
        assertEquals(listOf("Oats", "Salmon"), result.items.map { it.food.name })
        assertEquals(Meal.DINNER, result.items[1].meal)
    }

    @Test
    fun promptAsksForVarietyWhenOtherDaysArePlanned() {
        val t = MacroTargets(2500, 180, 70, 280)
        assertTrue(MealPlanner.systemPrompt(t, Meal.entries, "", null, listOf("Salmon")).contains("Salmon"))
        assertTrue(!MealPlanner.systemPrompt(t, Meal.entries, "", null).contains("variety"))
    }
}
