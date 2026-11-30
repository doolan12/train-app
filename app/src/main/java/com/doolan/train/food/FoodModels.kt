package com.doolan.train.food

import kotlinx.serialization.Serializable

enum class Meal(val label: String) {
    BREAKFAST("Breakfast"),
    LUNCH("Lunch"),
    DINNER("Dinner"),
    SNACKS("Snacks"),
}

/** A food with its values per 100 g. [source] is "USDA", "Open Food Facts" or "My food". */
@Serializable
data class FoodItem(
    val name: String,
    val source: String,
    val kcal100: Double,
    val protein100: Double,
    val fat100: Double,
    val carbs100: Double,
    val servingG: Double? = null,
    val barcode: String? = null,
)

@Serializable
data class FoodEntry(
    /** ISO date, e.g. 2026-11-29 */
    val date: String,
    val meal: Meal,
    val food: FoodItem,
    val grams: Double,
)

data class Totals(val kcal: Double = 0.0, val protein: Double = 0.0, val fat: Double = 0.0, val carbs: Double = 0.0) {
    operator fun plus(o: Totals) = Totals(kcal + o.kcal, protein + o.protein, fat + o.fat, carbs + o.carbs)
}

object FoodMath {
    fun forGrams(food: FoodItem, grams: Double): Totals {
        val f = grams / 100.0
        return Totals(food.kcal100 * f, food.protein100 * f, food.fat100 * f, food.carbs100 * f)
    }

    fun entry(e: FoodEntry): Totals = forGrams(e.food, e.grams)

    fun total(entries: List<FoodEntry>): Totals = entries.fold(Totals()) { acc, e -> acc + entry(e) }

    /** Foods logged before, newest first, without repeats. */
    fun recentFoods(entries: List<FoodEntry>, limit: Int = 20): List<FoodItem> =
        entries.asReversed().map { it.food }.distinctBy { it.name.lowercase() + "|" + it.source }.take(limit)

    /** Calories from protein, carbs and fat when a food has no energy value. */
    /** Days in a row with food logged, counting back from today (or yesterday, if today is still empty). */
    fun streak(entries: List<FoodEntry>, today: java.time.LocalDate): Int {
        val days = entries.map { it.date }.toSet()
        var d = if (today.toString() in days) today else today.minusDays(1)
        var n = 0
        while (d.toString() in days) {
            n++
            d = d.minusDays(1)
        }
        return n
    }

    fun kcalFromMacros(protein: Double, fat: Double, carbs: Double): Double = protein * 4 + carbs * 4 + fat * 9
}
