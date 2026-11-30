package com.doolan.train.food

import com.doolan.train.data.Backup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class FatSecretTest {

    @Test
    fun percentEncodingFollowsOAuthRules() {
        assertEquals("chicken%20breast", FatSecret.pct("chicken breast"))
        assertEquals("a%2Ab~c", FatSecret.pct("a*b~c"))
    }

    @Test
    fun queryIsSortedAndSigned() {
        val q = FatSecret.signedQuery(
            mapOf("method" to "foods.search", "search_expression" to "egg"),
            key = "demo", secret = "sec", timestamp = 12345678, nonce = "abc",
        )
        val normal = "format=json&method=foods.search&oauth_consumer_key=demo&oauth_nonce=abc" +
            "&oauth_signature_method=HMAC-SHA1&oauth_timestamp=12345678&oauth_version=1.0&search_expression=egg"
        assertTrue(q.startsWith("$normal&oauth_signature="))
        val base = "GET&https%3A%2F%2Fplatform.fatsecret.com%2Frest%2Fserver.api&" + FatSecret.pct(normal)
        val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec("sec&".toByteArray(), "HmacSHA1")) }
        val expected = Base64.getEncoder().encodeToString(mac.doFinal(base.toByteArray()))
        assertEquals(FatSecret.pct(expected), q.substringAfter("oauth_signature="))
    }

    @Test
    fun descriptionPer100gIsUsedDirectly() {
        val f = FatSecret.fromDescription("Chicken Breast", "Per 100g - Calories: 165kcal | Fat: 3.57g | Carbs: 0.00g | Protein: 31.02g")!!
        assertEquals(165.0, f.kcal100, 0.01)
        assertEquals(31.02, f.protein100, 0.01)
        assertNull(f.servingG)
    }

    @Test
    fun descriptionInGramsIsScaled() {
        val f = FatSecret.fromDescription("Bar", "Per 50g - Calories: 200kcal | Fat: 10.00g | Carbs: 20.00g | Protein: 5.00g")!!
        assertEquals(400.0, f.kcal100, 0.01)
        assertEquals(50.0, f.servingG!!, 0.0)
    }

    @Test
    fun cupServingNeedsLookup() {
        assertNull(FatSecret.fromDescription("Rice", "Per 1 cup - Calories: 205kcal | Fat: 0.44g | Carbs: 44.51g | Protein: 4.25g"))
    }

    @Test
    fun searchHandlesSingleAndManyResults() {
        val one = """{"foods":{"food":{"food_id":"1","food_name":"Egg","food_description":"Per 100g - Calories: 143kcal | Fat: 9.5g | Carbs: 0.7g | Protein: 12.6g"}}}"""
        val hits = FatSecret.parseSearch(one)
        assertEquals(1, hits.size)
        assertNotNull(hits[0].item)
        val many = """{"foods":{"food":[
            {"food_id":"1","food_name":"Rice","food_description":"Per 1 cup - Calories: 205kcal | Fat: 0.4g | Carbs: 44g | Protein: 4g"},
            {"food_id":"2","food_name":"Oats","brand_name":"Uncle Tobys","food_description":"Per 40g - Calories: 150kcal | Fat: 3g | Carbs: 24g | Protein: 5g"}]}}"""
        val h = FatSecret.parseSearch(many)
        assertNull(h[0].item)
        assertEquals("Oats (Uncle Tobys)", h[1].item!!.name)
        assertTrue(FatSecret.parseSearch("""{"foods":{"max_results":"15","total_results":"0"}}""").isEmpty())
    }

    @Test
    fun foodGetUsesDefaultGramServing() {
        val text = """{"food":{"food_id":"2","food_name":"Rice","servings":{"serving":[
            {"calories":"205","protein":"4.25","fat":"0.44","carbohydrate":"44.51","metric_serving_amount":"158.000","metric_serving_unit":"g","is_default":"1"},
            {"calories":"130","protein":"2.69","fat":"0.28","carbohydrate":"28.17","metric_serving_amount":"100.000","metric_serving_unit":"g","is_default":"0"}]}}}"""
        val f = FatSecret.parseFood(text)!!
        assertEquals(129.7, f.kcal100, 0.1)
        assertEquals(158.0, f.servingG!!, 0.0)
    }

    @Test
    fun errorsAreFriendly() {
        assertEquals(21, FatSecret.errorCode("""{"error":{"code":21,"message":"Invalid IP address detected"}}"""))
        assertNull(FatSecret.errorCode("""{"foods":{}}"""))
        assertTrue(FatSecret.friendly(8).contains("OAuth 1.0"))
    }

    @Test
    fun keysStayOutOfBackups() {
        val values = Backup.prefsToValues("food_prefs", mapOf("fatsecret_key" to "k", "fatsecret_secret" to "s", "x" to "y"))
        assertFalse("fatsecret_key" in values)
        assertFalse("fatsecret_secret" in values)
    }
}
