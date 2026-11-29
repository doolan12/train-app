package com.doolan.train.coach

import com.doolan.train.food.FoodEntry
import com.doolan.train.food.FoodItem
import com.doolan.train.food.FoodMath
import com.doolan.train.food.Meal
import com.doolan.train.macros.MacroTargets
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@Serializable
data class PlannedFood(
    val meal: Meal,
    val food: FoodItem,
    val grams: Double,
    /** After checking: the USDA food used, or null if none matched closely enough. */
    val usdaMatch: String? = null,
    /** True once this food has been checked against USDA. */
    val checked: Boolean = false,
)

@Serializable
data class MealPlan(val items: List<PlannedFood>, val note: String? = null)

/** One planned day. [date] is ISO, e.g. 2026-11-30. [saved] once it's been put in the diary. */
@Serializable
data class DayPlan(val date: String, val plan: MealPlan, val saved: Boolean = false)

/** One line of the shopping list. */
data class ShoppingItem(val name: String, val grams: Double, val days: Int)

/** Asks the AI for a day of meals that fits your targets, then checks and tidies the answer. */
object MealPlanner {
    const val SOURCE = "AI estimate"

    /** Plans more than this far off the calorie target get their amounts scaled. */
    const val TOLERANCE = 0.05

    private val json = Json { ignoreUnknownKeys = true }

    fun systemPrompt(
        target: MacroTargets,
        meals: List<Meal>,
        preferences: String,
        todayTraining: String?,
        avoid: List<String> = emptyList(),
    ): String =
        listOf(
            "You are a meal planner inside a personal fitness app.",
            "Reply with JSON only, no other text, in exactly this shape:",
            """{"meals":[{"meal":"Breakfast","items":[{"name":"Rolled oats, raw","grams":80,"kcal_100g":379,""" +
                """"protein_100g":13.2,"fat_100g":6.5,"carbs_100g":67.7}]}],"note":"one short tip"}""",
            "Plan only these meals: ${meals.joinToString(", ") { it.label }}.",
            "Hit these totals for those meals as closely as you can: ${target.calories} kcal, " +
                "protein ${target.proteinG} g, fat ${target.fatG} g, carbs ${target.carbsG} g. Protein matters most.",
            "Use everyday foods sold in Australian supermarkets. Keep each meal simple: 2 to 5 foods.",
            "Give every amount in grams (one egg is about 50 g, one slice of bread about 35 g).",
            "Say in the name whether a food is raw or cooked, and give realistic nutrition values per 100 g for it as named.",
            "Food preferences: ${preferences.trim().ifBlank { "none given" }}.",
            "Today's training: ${todayTraining ?: "not planned"}.",
            if (avoid.isEmpty()) "" else
                "For variety, these are already planned on other days, so use different main foods where you can " +
                    "(staples like oats, milk, eggs, rice and bread are fine to repeat): ${avoid.take(40).joinToString(", ")}.",
        ).filter { it.isNotEmpty() }.joinToString("\n")

    /** Reads the AI's reply. Returns null if nothing usable came back. */
    fun parsePlan(reply: String): MealPlan? {
        val start = reply.indexOf('{')
        val end = reply.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val root = runCatching { json.parseToJsonElement(reply.substring(start, end + 1)) }.getOrNull() as? JsonObject
            ?: return null
        val meals = root["meals"] as? JsonArray ?: return null
        val items = meals.flatMap { m ->
            val obj = m as? JsonObject ?: return@flatMap emptyList()
            val meal = mealFrom(obj.str("meal")) ?: return@flatMap emptyList()
            (obj["items"] as? JsonArray).orEmpty().mapNotNull { i -> item(meal, i as? JsonObject) }
        }
        if (items.isEmpty()) return null
        return MealPlan(items, root.str("note")?.takeIf { it.isNotBlank() })
    }

    private fun item(meal: Meal, o: JsonObject?): PlannedFood? {
        if (o == null) return null
        val name = o.str("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val grams = o.num("grams")?.takeIf { it > 0 && it < 2000 } ?: return null
        val p = o.num("protein_100g") ?: 0.0
        val f = o.num("fat_100g") ?: 0.0
        val c = o.num("carbs_100g") ?: 0.0
        val kcal = o.num("kcal_100g")?.takeIf { it >= 0 } ?: FoodMath.kcalFromMacros(p, f, c)
        if (kcal <= 0 && p + f + c <= 0) return null
        return PlannedFood(meal, FoodItem(name.take(80), SOURCE, kcal, p, f, c), roundGrams(grams))
    }

    fun mealFrom(text: String?): Meal? {
        val t = text?.trim()?.lowercase() ?: return null
        return when {
            t.startsWith("breakfast") -> Meal.BREAKFAST
            t.startsWith("lunch") -> Meal.LUNCH
            t.startsWith("dinner") || t.startsWith("tea") -> Meal.DINNER
            t.startsWith("snack") -> Meal.SNACKS
            else -> null
        }
    }

    fun totals(plan: MealPlan) = FoodMath.total(plan.items.map { FoodEntry("", it.meal, it.food, it.grams) })

    /** Rounds to the nearest 5 g, at least 5 g. */
    fun roundGrams(g: Double): Double = max(5.0, (g / 5.0).roundToInt() * 5.0)

    /**
     * If the plan's calories are more than [TOLERANCE] off [targetKcal], scales every amount
     * by the same factor (kept between 0.5 and 1.5). Returns the plan and the factor used (1.0 if unchanged).
     */
    fun fitToCalories(plan: MealPlan, targetKcal: Int): Pair<MealPlan, Double> {
        val kcal = totals(plan).kcal
        if (targetKcal <= 0 || kcal <= 0) return plan to 1.0
        if (abs(kcal - targetKcal) / targetKcal <= TOLERANCE) return plan to 1.0
        val factor = (targetKcal / kcal).coerceIn(0.5, 1.5)
        return plan.copy(items = plan.items.map { it.copy(grams = roundGrams(it.grams * factor)) }) to factor
    }

    /** A USDA result is only trusted if its calories are within this share of the AI's figure. */
    const val MATCH_TOLERANCE = 0.5

    /** Search words for USDA: the AI's name without anything in brackets. */
    fun usdaQuery(name: String): String = name.replace(Regex("\\(.*?\\)"), " ").replace(Regex("\\s+"), " ").trim()

    /**
     * Picks the first USDA result whose calories are close to the AI's estimate,
     * so an obviously wrong match (e.g. dried instead of cooked) is skipped.
     */
    fun chooseMatch(ai: FoodItem, candidates: List<FoodItem>): FoodItem? {
        if (ai.kcal100 <= 0) return candidates.firstOrNull()
        return candidates.firstOrNull { c ->
            c.kcal100 > 0 && kotlin.math.abs(c.kcal100 - ai.kcal100) / ai.kcal100 <= MATCH_TOLERANCE
        }
    }

    /**
     * Swaps in the database values (keeping the friendly name and amount), or marks it as checked with no match.
     * [PlannedFood.usdaMatch] becomes a label like "Australia (FSANZ): Beef, mince, lower fat, raw".
     */
    fun applyMatch(item: PlannedFood, match: FoodItem?): PlannedFood =
        if (match == null) {
            item.copy(checked = true)
        } else {
            item.copy(
                food = match.copy(name = item.food.name),
                usdaMatch = "${match.source}: ${match.name}",
                checked = true,
            )
        }

    /** The calories and macros one meal of [plan] currently gives, to keep them when redoing just that meal. */
    fun mealTarget(plan: MealPlan, meal: Meal): MacroTargets {
        val t = FoodMath.total(plan.items.filter { it.meal == meal }.map { FoodEntry("", it.meal, it.food, it.grams) })
        return MacroTargets(t.kcal.roundToInt(), t.protein.roundToInt(), t.fat.roundToInt(), t.carbs.roundToInt())
    }

    /** Puts [replacement]'s foods in place of [meal] in [plan], keeping the meal order. */
    fun replaceMeal(plan: MealPlan, meal: Meal, replacement: MealPlan): MealPlan {
        val others = plan.items.filter { it.meal != meal }
        val new = replacement.items.map { it.copy(meal = meal) }
        return plan.copy(items = (others + new).sortedBy { it.meal.ordinal })
    }

    /** Main foods planned on days other than [exceptDate], for variety. */
    fun foodsElsewhere(days: List<DayPlan>, exceptDate: String): List<String> =
        days.filter { it.date != exceptDate }.flatMap { d -> d.plan.items.map { it.food.name } }.distinct()

    /** Everything to buy for [days], added up by food, biggest amounts first. */
    fun shoppingList(days: List<DayPlan>): List<ShoppingItem> =
        days.flatMap { d -> d.plan.items.map { d.date to it } }
            .groupBy { (_, item) -> item.food.name.trim().lowercase() }
            .map { (_, list) ->
                ShoppingItem(
                    name = list.first().second.food.name.trim(),
                    grams = list.sumOf { it.second.grams },
                    days = list.map { it.first }.distinct().size,
                )
            }
            .sortedByDescending { it.grams }

    /** 450 → "450 g", 1250 → "1.25 kg" */
    fun amount(grams: Double): String =
        if (grams >= 1000) {
            val kg = (grams / 10).roundToInt() / 100.0
            "${if (kg % 1.0 == 0.0) kg.toLong().toString() else kg.toString().trimEnd('0')} kg"
        } else {
            "${grams.roundToInt()} g"
        }

    fun shoppingText(items: List<ShoppingItem>): String =
        "Shopping list\n" + items.joinToString("\n") { "• ${it.name}: ${amount(it.grams)}" }

    fun toEntries(plan: MealPlan, date: String): List<FoodEntry> =
        plan.items.map { FoodEntry(date, it.meal, it.food, it.grams) }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.content
    private fun JsonObject.num(key: String): Double? = (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull()
}
