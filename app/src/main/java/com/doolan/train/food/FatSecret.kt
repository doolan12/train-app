package com.doolan.train.food

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * fatsecret Platform API, signed with OAuth 1.0 (Consumer Key + Consumer Secret).
 * OAuth 1.0 is used because it has no IP whitelist, so it works straight from a phone.
 * The free Basic tier gives food search and food details (mostly US data, no barcodes).
 */
object FatSecret {
    const val CREDIT = "Powered by fatsecret"
    const val CREDIT_URL = "https://www.fatsecret.com"
    private const val URL_API = "https://platform.fatsecret.com/rest/server.api"
    private val json = Json { ignoreUnknownKeys = true }
    private val random = SecureRandom()

    /** Search, with nutrition per 100 g. Foods listed "per cup" etc. are looked up to find their weight. */
    suspend fun search(query: String, key: String, secret: String, max: Int = 15): List<FoodItem> {
        val text = call(mapOf("method" to "foods.search", "search_expression" to query, "max_results" to "$max"), key, secret)
        val hits = parseSearch(text)
        return coroutineScope {
            hits.map { hit ->
                async {
                    hit.item ?: runCatching {
                        parseFood(call(mapOf("method" to "food.get.v2", "food_id" to hit.id), key, secret))
                    }.getOrNull()
                }
            }.awaitAll().filterNotNull()
        }
    }

    // ---- Signing ----

    /** RFC 3986 percent-encoding, as OAuth needs. */
    fun pct(s: String): String =
        URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("*", "%2A").replace("%7E", "~")

    /** The signed query string for a GET to server.api. */
    fun signedQuery(
        params: Map<String, String>,
        key: String,
        secret: String,
        timestamp: Long = System.currentTimeMillis() / 1000,
        nonce: String = randomNonce(),
    ): String {
        val all = params + mapOf(
            "format" to "json",
            "oauth_consumer_key" to key,
            "oauth_nonce" to nonce,
            "oauth_signature_method" to "HMAC-SHA1",
            "oauth_timestamp" to timestamp.toString(),
            "oauth_version" to "1.0",
        )
        val normal = all.map { pct(it.key) to pct(it.value) }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .joinToString("&") { "${it.first}=${it.second}" }
        val base = "GET&" + pct(URL_API) + "&" + pct(normal)
        return normal + "&oauth_signature=" + pct(signature(base, secret))
    }

    fun signature(base: String, secret: String): String {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec((pct(secret) + "&").toByteArray(), "HmacSHA1"))
        return Base64.getEncoder().encodeToString(mac.doFinal(base.toByteArray()))
    }

    private fun randomNonce(): String = ByteArray(12).also(random::nextBytes).joinToString("") { "%02x".format(it) }

    private suspend fun call(params: Map<String, String>, key: String, secret: String): String =
        withContext(Dispatchers.IO) {
            val conn = URL("$URL_API?" + signedQuery(params, key, secret)).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 10_000
                conn.readTimeout = 15_000
                conn.setRequestProperty("Accept", "application/json")
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                errorCode(body)?.let { throw FatSecretException(it) }
                if (code !in 200..299) throw FoodApiException(code)
                body
            } finally {
                conn.disconnect()
            }
        }

    // ---- Parsing (no internet needed, so it can be tested) ----

    /** A search hit. [item] is filled when the description already gives grams; otherwise look up [id]. */
    data class Hit(val id: String, val item: FoodItem?)

    fun errorCode(text: String): Int? = runCatching {
        val err = json.parseToJsonElement(text).obj()?.get("error")?.obj() ?: return null
        err.str("code")?.toIntOrNull()
    }.getOrNull()

    /** Plain-English message for a fatsecret error code. */
    fun friendly(code: Int): String = when (code) {
        2, 3, 4, 5, 6, 7, 8, 9 -> "fatsecret didn't accept your keys. Check you used the OAuth 1.0 Consumer Key and Consumer Secret."
        12, 13, 14 -> "Your fatsecret plan doesn't include that search."
        21 -> "fatsecret blocked this phone's internet address. Use the OAuth 1.0 keys, not OAuth 2.0."
        22 -> "fatsecret search limit reached for today. Try again tomorrow."
        else -> "fatsecret search failed (error $code)."
    }

    fun parseSearch(text: String): List<Hit> {
        val foods = json.parseToJsonElement(text).obj()?.get("foods")?.obj() ?: return emptyList()
        return list(foods["food"]).mapNotNull { el ->
            val f = el.obj() ?: return@mapNotNull null
            val id = f.str("food_id") ?: return@mapNotNull null
            val name = displayName(f)
            Hit(id, f.str("food_description")?.let { fromDescription(name, it) })
        }
    }

    /**
     * Reads "Per 100g - Calories: 165kcal | Fat: 3.57g | Carbs: 0.00g | Protein: 31.02g".
     * Returns null when the serving isn't in grams (e.g. "Per 1 cup").
     */
    fun fromDescription(name: String, desc: String): FoodItem? {
        val m = Regex("""^Per\s+([\d.]+)\s*(g|ml)\b""", RegexOption.IGNORE_CASE).find(desc.trim()) ?: return null
        val grams = m.groupValues[1].toDoubleOrNull()?.takeIf { it > 0 } ?: return null
        fun v(label: String) = Regex("""$label:\s*([\d.]+)""", RegexOption.IGNORE_CASE).find(desc)?.groupValues?.get(1)?.toDoubleOrNull()
        val kcal = v("Calories") ?: return null
        val f = 100.0 / grams
        return FoodItem(
            name = name, source = "fatsecret",
            kcal100 = kcal * f, protein100 = (v("Protein") ?: 0.0) * f,
            fat100 = (v("Fat") ?: 0.0) * f, carbs100 = (v("Carbs") ?: 0.0) * f,
            servingG = grams.takeIf { grams != 100.0 },
        )
    }

    /** Reads food.get.v2. Uses the default serving that has a weight in g or ml. */
    fun parseFood(text: String): FoodItem? {
        val f = json.parseToJsonElement(text).obj()?.get("food")?.obj() ?: return null
        val servings = list(f["servings"]?.obj()?.get("serving")).mapNotNull { it.obj() }
        val withWeight = servings.filter {
            (it.str("metric_serving_amount")?.toDoubleOrNull() ?: 0.0) > 0 &&
                it.str("metric_serving_unit")?.lowercase() in setOf("g", "ml")
        }
        val s = withWeight.firstOrNull { it.str("is_default") == "1" } ?: withWeight.firstOrNull() ?: return null
        val grams = s.str("metric_serving_amount")!!.toDouble()
        val k = 100.0 / grams
        fun n(key: String) = s.str(key)?.toDoubleOrNull() ?: 0.0
        val kcal = s.str("calories")?.toDoubleOrNull() ?: return null
        return FoodItem(
            name = displayName(f), source = "fatsecret",
            kcal100 = kcal * k, protein100 = n("protein") * k, fat100 = n("fat") * k, carbs100 = n("carbohydrate") * k,
            servingG = grams.takeIf { it != 100.0 },
        )
    }

    private fun displayName(f: JsonObject): String {
        val name = f.str("food_name").orEmpty().trim()
        val brand = f.str("brand_name")?.trim().orEmpty()
        return if (brand.isEmpty()) name else "$name ($brand)"
    }

    /** fatsecret sends a single object instead of a list when there's only one. */
    private fun list(el: JsonElement?): List<JsonElement> = when (el) {
        is JsonArray -> el
        is JsonObject -> listOf(el)
        else -> emptyList()
    }

    private fun JsonElement.obj(): JsonObject? = this as? JsonObject
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.content
}

class FatSecretException(val code: Int) : Exception(FatSecret.friendly(code))
