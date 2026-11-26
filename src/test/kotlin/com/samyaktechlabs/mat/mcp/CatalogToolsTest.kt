package com.samyaktechlabs.mat.mcp

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class CatalogToolsTest {
    private val json = Json

    @Test fun years_preservesPagination() = runTest {
        var requested = ""
        val tools = CatalogTools { endpoint, query ->
            requested = "$endpoint?$query"
            json.parseToJsonElement("""{"success":true,"page":2,"hasMore":true,"data":[{"year":2025}]}""").jsonObject
        }
        val result = tools.call("mat_list_years", buildJsonObject { put("page", 2); put("limit", 5) })
        assertEquals("years?{page=2, limit=5}", requested)
        assertEquals(true, result["hasMore"]!!.jsonPrimitive.boolean)
        assertEquals(2, result["page"]!!.jsonPrimitive.int)
    }

    @Test fun variants_routesToFilterWithParents() = runTest {
        var actual = ""
        val tools = CatalogTools { endpoint, query ->
            actual = "$endpoint?$query"
            buildJsonObject { put("data", JsonArray(emptyList())) }
        }
        tools.call("mat_list_variants", json.parseToJsonElement("""{"year":2024,"makeId":3,"modelId":7}""").jsonObject)
        assertEquals("filter?{page=1, limit=20, year=2024, makeId=3, modelId=7}", actual)
    }

    @Test fun invalidArguments_neverReachNetwork() = runTest {
        val tools = CatalogTools { _, _ -> fail("Invalid arguments reached HTTP"); error("unreachable") }
        val invalid = listOf(
            "mat_list_years" to """{"page":0}""",
            "mat_list_years" to """{"limit":101}""",
            "mat_list_years" to """{"page":"2"}""",
            "mat_list_years" to """{"page":1.5}""",
            "mat_list_years" to """{"url":"https://example.com"}""",
            "mat_list_makes" to "{}",
            "mat_list_models" to """{"year":2024,"makeId":0}""",
            "mat_list_variants" to """{"year":2024,"makeId":3}""",
            "unknown" to "{}",
        )
        invalid.forEach { (name, args) ->
            try { tools.call(name, json.parseToJsonElement(args).jsonObject); fail("Accepted $name $args") }
            catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun schedules_removeRawRulesAndPreserveResolvedRules() = runTest {
        val tools = CatalogTools { endpoint, _ ->
            assertEquals("variants", endpoint)
            json.parseToJsonElement("""{"success":true,"page":1,"hasMore":false,"data":[{"name":"VXI","services":{"extends":"base","reminders":[{"code":"RAW"}],"additionalReminders":[{"code":"EXTRA"}],"resolvedReminders":[{"code":"RESOLVED"}]}},{"name":"Unknown","services":{"reminders":[{"code":"UNRESOLVED"}]}}]}""").jsonObject
        }
        val result = tools.call("mat_get_maintenance_profiles", json.parseToJsonElement("""{"year":2024,"makeId":3,"modelId":7}""").jsonObject)
        val text = result.toString()
        assertTrue(text.contains("RESOLVED"))
        assertFalse(text.contains("RAW"))
        assertFalse(text.contains("EXTRA"))
        assertFalse(text.contains("UNRESOLVED"))
        assertFalse(text.contains("extends"))
        assertTrue(text.contains("unavailable"))
    }
}
