package com.doolan.train.food

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** One food from the Australian Food Composition Database, per 100 g. */
@Serializable
data class AfcdFood(
    /** FSANZ public food key */
    val k: String,
    val n: String,
    /** kcal (from energy with dietary fibre, kJ / 4.184) */
    val e: Double,
    val p: Double,
    val f: Double,
    /** available carbohydrate */
    val c: Double,
)

/**
 * Australian Food Composition Database (Food Standards Australia New Zealand), bundled in the app.
 * Works offline with no key or limits.
 */
object AustralianFoods {
    const val SOURCE = "Australia (FSANZ)"
    const val CREDIT =
        "Australian food data: Food Standards Australia New Zealand, Australian Food Composition Database " +
            "Release 3 (2025), used under a Creative Commons Attribution licence."

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var cache: List<FoodItem>? = null

    fun parse(text: String): List<FoodItem> =
        json.decodeFromString(ListSerializer(AfcdFood.serializer()), text)
            .map { FoodItem(it.n, SOURCE, it.e, it.p, it.f, it.c) }

    /** Loads once, then reuses. Call from a background thread the first time. */
    fun load(context: Context): List<FoodItem> =
        cache ?: parse(context.assets.open("afcd.json").bufferedReader().use { it.readText() }).also { cache = it }

    /** Search words: lower case, plurals trimmed ("eggs" -> "egg", "tomatoes" -> "tomato"). */
    fun words(query: String): List<String> =
        query.lowercase().split(Regex("[^a-z0-9%]+")).filter { it.length >= 2 }.map { w ->
            when {
                w.length > 4 && w.endsWith("es") && !w.endsWith("ses") -> w.dropLast(2)
                w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
                else -> w
            }
        }

    /** The words in a food name, lower case. */
    private fun tokens(name: String): List<String> = name.lowercase().split(Regex("[^a-z0-9%]+")).filter { it.isNotEmpty() }

    /** A search word matches the start of a whole word in the name, so "cooked" doesn't match "uncooked". */
    private fun has(tokens: List<String>, word: String) = tokens.any { it.startsWith(word) }

    /** Foods whose names contain every search word, best first. */
    fun search(all: List<FoodItem>, query: String, limit: Int = 20): List<FoodItem> {
        val w = words(query)
        if (w.isEmpty()) return emptyList()
        return all.mapNotNull { food ->
            val t = tokens(food.name)
            if (w.all { has(t, it) }) food to rank(food.name.lowercase(), w) else null
        }.sortedWith(compareBy({ it.second }, { it.first.name.length })).take(limit).map { it.first }
    }

    /**
     * Lower is better. "Banana, cavendish, raw" beats "Banana chip" for "banana": the plain food
     * (first part before the comma is exactly the word) comes first, and raw beats processed.
     */
    internal fun rank(name: String, w: List<String>): Int {
        val head = name.substringBefore(',').trim()
        var r = name.indexOf(w[0])
        if (name.startsWith(w[0])) r -= 100
        if (head == w[0] || head == w[0] + "s" || head == w.joinToString(" ")) r -= 100
        if (name.contains("raw")) r -= 20
        return r
    }

    private val COOKED = listOf(
        "cooked", "baked", "grilled", "fried", "boiled", "roasted", "stewed", "microwaved", "steamed", "poached",
    )

    /**
     * Looser matching for checking AI meal plans: the main (first) word must match and most
     * other words should. Prefers cooked or raw versions to match what the AI said.
     */
    fun bestMatches(all: List<FoodItem>, query: String, limit: Int = 10): List<FoodItem> {
        val w = words(query).filter { it != "cooked" && it != "raw" }
        if (w.isEmpty()) return emptyList()
        val qTokens = tokens(query)
        val wantCooked = COOKED.any { qTokens.contains(it) }
        val wantRaw = qTokens.contains("raw")
        val needed = kotlin.math.ceil(w.size * 0.6).toInt().coerceAtLeast(1)
        return all.mapNotNull { food ->
            val t = tokens(food.name)
            if (!has(t, w[0])) return@mapNotNull null
            val hits = w.count { has(t, it) }
            if (hits < needed) return@mapNotNull null
            val stateBonus = when {
                wantCooked && COOKED.any { c -> t.contains(c) } -> 2
                wantRaw && t.contains("raw") -> 2
                else -> 0
            }
            food to (hits * 3 + stateBonus)
        }.sortedWith(compareByDescending<Pair<FoodItem, Int>> { it.second }.thenBy { it.first.name.length })
            .take(limit).map { it.first }
    }
}
