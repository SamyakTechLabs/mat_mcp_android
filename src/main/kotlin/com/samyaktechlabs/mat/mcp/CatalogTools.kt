package com.samyaktechlabs.mat.mcp

import kotlinx.serialization.json.*

internal data class CatalogTool(val name: String, val endpoint: String, val description: String, val parents: List<String>)

internal val catalogTools = listOf(
    CatalogTool("mat_list_years", "years", "List MAT catalog manufacturing years.", emptyList()),
    CatalogTool("mat_list_makes", "makes", "List makes for a catalog year.", listOf("year")),
    CatalogTool("mat_list_models", "models", "List models using a makeId from mat_list_makes for the same year.", listOf("year", "makeId")),
    CatalogTool("mat_list_variants", "filter", "List detailed variants and stable IDs for the selected catalog year/make/model.", listOf("year", "makeId", "modelId")),
    CatalogTool("mat_get_maintenance_profiles", "variants", "Read variant manufacturer profiles and resolved reminders for the exact year/make/model. Missing schedules are unavailable; this does not calculate personal maintenance due status.", listOf("year", "makeId", "modelId")),
)

internal class CatalogTools(private val get: suspend (String, Map<String, Int>) -> JsonObject) {
    suspend fun call(name: String, arguments: JsonObject): JsonObject {
        val tool = catalogTools.find { it.name == name } ?: throw IllegalArgumentException("Unknown MAT tool")
        require(arguments.keys.all { it in tool.parents || it == "page" || it == "limit" }) { "Unknown argument" }
        val query = linkedMapOf(
            "page" to integer(arguments, "page", 1, Int.MAX_VALUE, 1),
            "limit" to integer(arguments, "limit", 1, 100, 20),
        )
        tool.parents.forEach { key -> query[key] = integer(arguments, key, if (key == "year") 1886 else 1, if (key == "year") 9999 else Int.MAX_VALUE) }
        val page = get(tool.endpoint, query)
        return if (tool.endpoint == "variants") resolvedProfiles(page) else page
    }

    private fun integer(args: JsonObject, key: String, min: Int, max: Int, default: Int? = null): Int {
        if (key !in args && default != null) return default
        val raw = args[key] as? JsonPrimitive
        val value = raw?.takeUnless { it.isString }?.intOrNull
        require(value != null && value in min..max) { "$key must be an integer between $min and $max" }
        return value
    }

    private fun resolvedProfiles(page: JsonObject): JsonObject {
        val data = page["data"] as? JsonArray ?: throw CatalogException("MAT catalog returned an invalid profile page.")
        val profiles = data.map { item ->
            val variant = item as? JsonObject ?: throw CatalogException("MAT catalog returned an invalid variant.")
            val services = variant["services"] as? JsonObject
            val resolved = services?.get("resolvedReminders") as? JsonArray
            buildJsonObject {
                listOf("name", "count", "fuelTypes", "transmissionType", "engineDisplacement", "profileId").forEach { key ->
                    variant[key]?.let { put(key, it) }
                }
                put("scheduleStatus", if (resolved == null) "unavailable" else "available")
                put("services", buildJsonObject {
                    listOf("profileId", "fuel", "transmission").forEach { key -> services?.get(key)?.let { put(key, it) } }
                    put("resolvedReminders", resolved ?: JsonNull)
                })
            }
        }
        return JsonObject(page + ("data" to JsonArray(profiles)))
    }
}
