package com.doolan.train.food

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Food lookups:
 *  - USDA FoodData Central for plain foods (eggs, rice, chicken). Needs a key; DEMO_KEY works with low limits.
 *  - Open Food Facts for packaged products and barcodes. No key.
 */
object FoodApi {
    const val DEMO_KEY = "DEMO_KEY"
    private const val USER_AGENT = "ForgeApp/0.8 (personal Android app)"
    private const val KJ_PER_KCAL = 4.184
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun searchUsda(query: String, apiKey: String): List<FoodItem> {
        val key = apiKey.ifBlank { DEMO_KEY }
        val url = "https://api.nal.usda.gov/fdc/v1/foods/search" +
            "?query=" + enc(query) +
            "&dataType=" + enc("Foundation,SR Legacy") +
            "&pageSize=20&api_key=" + enc(key)
        return parseUsdaSearch(get(url))
    }

    suspend fun searchOpenFoodFacts(query: String): List<FoodItem> {
        // The Australian site lists products sold in Australia first.
        val url = "https://au.openfoodfacts.org/cgi/search.pl?search_simple=1&json=1&page_size=20" +
            "&fields=code,product_name,brands,nutriments,serving_quantity" +
            "&search_terms=" + enc(query)
        return parseOffSearch(get(url))
    }

    suspend fun lookupBarcode(barcode: String): FoodItem? {
        val url = "https://world.openfoodfacts.org/api/v2/product/" + enc(barcode) + ".json" +
            "?fields=code,product_name,brands,nutriments,serving_quantity"
        return parseOffProduct(get(url), barcode)
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            if (code == 404) return@withContext "{}"
            if (code !in 200..299) throw FoodApiException(code)
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    // ---- Parsing (kept separate so it can be tested without the internet) ----

    fun parseUsdaSearch(text: String): List<FoodItem> {
        val root = json.parseToJsonElement(text) as? JsonObject ?: return emptyList()
        val foods = root["foods"] as? JsonArray ?: return emptyList()
        return foods.mapNotNull { el ->
            val food = el as? JsonObject ?: return@mapNotNull null
            val name = food.str("description") ?: return@mapNotNull null
            val byId = HashMap<Int, Pair<Double, String>>()
            (food["foodNutrients"] as? JsonArray)?.forEach { n ->
                val o = n as? JsonObject ?: return@forEach
                val id = o.num("nutrientId")?.toInt() ?: return@forEach
                val value = o.num("value") ?: return@forEach
                byId[id] = value to (o.str("unitName") ?: "").uppercase()
            }
            val protein = byId[1003]?.first ?: 0.0
            val fat = byId[1004]?.first ?: 0.0
            val carbs = byId[1005]?.first ?: 0.0
            val kcal = listOf(1008, 2047, 2048)
                .firstNotNullOfOrNull { id -> byId[id]?.takeIf { it.second == "KCAL" }?.first }
                ?: byId[1062]?.first?.div(KJ_PER_KCAL)
                ?: FoodMath.kcalFromMacros(protein, fat, carbs)
            FoodItem(tidy(name), "USDA", kcal, protein, fat, carbs)
        }
    }

    fun parseOffProduct(text: String, barcode: String): FoodItem? {
        val root = json.parseToJsonElement(text) as? JsonObject ?: return null
        if (root.num("status")?.toInt() == 0) return null
        val product = root["product"] as? JsonObject ?: return null
        return offItem(product, barcode)
    }

    fun parseOffSearch(text: String): List<FoodItem> {
        val root = json.parseToJsonElement(text) as? JsonObject ?: return emptyList()
        val products = root["products"] as? JsonArray ?: return emptyList()
        return products.mapNotNull { (it as? JsonObject)?.let { p -> offItem(p, p.str("code")) } }
    }

    private fun offItem(p: JsonObject, barcode: String?): FoodItem? {
        val name = p.str("product_name")?.takeIf { it.isNotBlank() } ?: return null
        val n = p["nutriments"] as? JsonObject ?: return null
        val protein = n.num("proteins_100g")
        val fat = n.num("fat_100g")
        val carbs = n.num("carbohydrates_100g")
        val kcal = n.num("energy-kcal_100g") ?: n.num("energy_100g")?.div(KJ_PER_KCAL)
        if (kcal == null && protein == null && fat == null && carbs == null) return null
        val brand = p.str("brands")?.split(",")?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
        return FoodItem(
            name = if (brand != null && !name.contains(brand, ignoreCase = true)) "$name ($brand)" else name,
            source = "Open Food Facts",
            kcal100 = kcal ?: FoodMath.kcalFromMacros(protein ?: 0.0, fat ?: 0.0, carbs ?: 0.0),
            protein100 = protein ?: 0.0,
            fat100 = fat ?: 0.0,
            carbs100 = carbs ?: 0.0,
            servingG = p.num("serving_quantity")?.takeIf { it > 0 },
            barcode = barcode,
        )
    }

    /** "CHICKEN, BREAST" style names are left alone; this just trims spaces. */
    private fun tidy(s: String) = s.trim().replace(Regex("\\s+"), " ")

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    /** Reads a number that may be sent as a number or as text. */
    private fun JsonObject.num(key: String): Double? {
        val el: JsonElement = this[key] ?: return null
        return (el as? JsonPrimitive)?.content?.toDoubleOrNull()
    }
}

class FoodApiException(val code: Int) : Exception("Food lookup failed ($code)")
