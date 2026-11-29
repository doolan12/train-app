package com.doolan.train.food

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodApiParseTest {

    @Test
    fun readsUsdaSearchResults() {
        val json = """
            {"totalHits": 2, "foods": [
              {"fdcId": 1, "description": "Egg, whole, raw, fresh", "foodNutrients": [
                {"nutrientId": 1003, "nutrientName": "Protein", "unitName": "G", "value": 12.6},
                {"nutrientId": 1004, "nutrientName": "Total lipid (fat)", "unitName": "G", "value": 9.51},
                {"nutrientId": 1005, "nutrientName": "Carbohydrate, by difference", "unitName": "G", "value": 0.72},
                {"nutrientId": 1008, "nutrientName": "Energy", "unitName": "KCAL", "value": 143}
              ]},
              {"fdcId": 2, "description": "Oats,   whole grain", "foodNutrients": [
                {"nutrientId": 1003, "unitName": "G", "value": 13.5},
                {"nutrientId": 1004, "unitName": "G", "value": 5.89},
                {"nutrientId": 1005, "unitName": "G", "value": 68.7},
                {"nutrientId": 2047, "unitName": "KCAL", "value": 382}
              ]}
            ]}
        """.trimIndent()
        val foods = FoodApi.parseUsdaSearch(json)
        assertEquals(2, foods.size)
        assertEquals("Egg, whole, raw, fresh", foods[0].name)
        assertEquals(143.0, foods[0].kcal100, 1e-9)
        assertEquals(12.6, foods[0].protein100, 1e-9)
        assertEquals("USDA", foods[0].source)
        assertEquals("Oats, whole grain", foods[1].name)
        assertEquals(382.0, foods[1].kcal100, 1e-9) // Atwater energy used when 1008 is missing
    }

    @Test
    fun usdaEnergyFallsBackToKilojoulesThenMacros() {
        val kj = """{"foods":[{"description":"A","foodNutrients":[{"nutrientId":1062,"unitName":"kJ","value":418.4}]}]}"""
        assertEquals(100.0, FoodApi.parseUsdaSearch(kj)[0].kcal100, 1e-6)
        val none = """{"foods":[{"description":"B","foodNutrients":[
            {"nutrientId":1003,"unitName":"G","value":10},{"nutrientId":1005,"unitName":"G","value":10}]}]}"""
        assertEquals(80.0, FoodApi.parseUsdaSearch(none)[0].kcal100, 1e-9)
    }

    @Test
    fun usdaJunkGivesNoResults() {
        assertTrue(FoodApi.parseUsdaSearch("{}").isEmpty())
        assertTrue(FoodApi.parseUsdaSearch("[]").isEmpty())
    }

    @Test
    fun readsAnOpenFoodFactsBarcode() {
        val json = """
            {"code": "9300633603741", "status": 1, "product": {
              "product_name": "Greek Style Yoghurt", "brands": "Chobani, Something",
              "serving_quantity": "170",
              "nutriments": {"energy-kcal_100g": 97, "proteins_100g": 9.2, "fat_100g": 5.1, "carbohydrates_100g": 3.6}
            }}
        """.trimIndent()
        val item = FoodApi.parseOffProduct(json, "9300633603741")!!
        assertEquals("Greek Style Yoghurt (Chobani)", item.name)
        assertEquals("Open Food Facts", item.source)
        assertEquals(97.0, item.kcal100, 1e-9)
        assertEquals(170.0, item.servingG!!, 1e-9)
        assertEquals("9300633603741", item.barcode)
    }

    @Test
    fun openFoodFactsKilojoulesAreConverted() {
        val json = """{"status":1,"product":{"product_name":"Bar","nutriments":{"energy_100g":1674,"proteins_100g":20}}}"""
        assertEquals(400.1, FoodApi.parseOffProduct(json, "1")!!.kcal100, 0.1)
    }

    @Test
    fun unknownBarcodeGivesNothing() {
        assertNull(FoodApi.parseOffProduct("""{"status":0,"status_verbose":"product not found"}""", "123"))
        assertNull(FoodApi.parseOffProduct("{}", "123"))
    }

    @Test
    fun readsOpenFoodFactsSearch() {
        val json = """
            {"count": 3, "products": [
              {"code": "1", "product_name": "Weet-Bix", "brands": "Sanitarium",
               "nutriments": {"energy-kcal_100g": 362, "proteins_100g": 12.4, "fat_100g": 1.4, "carbohydrates_100g": 67}},
              {"code": "2", "product_name": "", "nutriments": {"energy-kcal_100g": 100}},
              {"code": "3", "product_name": "Mystery", "nutriments": {}}
            ]}
        """.trimIndent()
        val foods = FoodApi.parseOffSearch(json)
        assertEquals(1, foods.size)
        assertEquals("Weet-Bix (Sanitarium)", foods[0].name)
        assertEquals("1", foods[0].barcode)
    }
}
