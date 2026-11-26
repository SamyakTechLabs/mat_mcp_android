package com.samyaktechlabs.mat.mcp

import java.util.Base64
import kotlinx.serialization.json.*

internal data class RuntimeTool(val name: String, val method: String?, val description: String, val vehicle: Boolean = false, val paginated: Boolean = false)
internal val runtimeTools = listOf(
    RuntimeTool("mat_runtime_devices", null, "List authenticated ADB device states without selecting a device."),
    RuntimeTool("mat_runtime_status", "status", "Read authorized connected MAT app protocol and access status."),
    RuntimeTool("mat_runtime_list_vehicles", "vehicles", "List the running app's unfiltered active garage, including locked identities.", paginated = true),
    RuntimeTool("mat_runtime_get_vehicle", "vehicle", "Read an accessible saved vehicle; sensitive identifiers and files are excluded.", vehicle = true),
    RuntimeTool("mat_runtime_list_entries", "entries", "Read actual fuel, expense or service records. Costs are per visit; no Premium aggregates.", vehicle = true, paginated = true),
    RuntimeTool("mat_runtime_get_maintenance", "maintenance", "Read shared maintenance calculations. Preserve estimate, inactive preview and forecast labels; forecasts are not actual readings or confirmed overdue.", vehicle = true, paginated = true),
    RuntimeTool("mat_runtime_list_reminders", "reminders", "List standalone manually added reminders, including legacy completed rows, independent of plan activation.", vehicle = true, paginated = true),
)
internal const val DEFAULT_RUNTIME_PACKAGE = "com.samyaktechlabs.myautotracker"
internal val runtimePackages = setOf(DEFAULT_RUNTIME_PACKAGE, "$DEFAULT_RUNTIME_PACKAGE.staging")

internal class RuntimeTools(
    private val adbPath: String? = null,
    private val runner: CommandRunner = BoundedCommandRunner(),
    private val connectionKeyProvider: () -> String? = { System.getenv("MAT_MCP_CONNECTION_KEY") },
) {
    suspend fun call(name: String, arguments: JsonObject): JsonObject {
        val tool = runtimeTools.find { it.name == name } ?: throw IllegalArgumentException("Unknown MAT runtime tool")
        val allowed = if (tool.method == null) emptySet() else buildSet {
            addAll(listOf("deviceSerial", "packageName"))
            if (tool.vehicle) add("vehicleId")
            if (tool.paginated) addAll(listOf("page", "limit"))
            if (tool.method == "entries") add("kind")
        }
        require(arguments.keys.all { it in allowed }) { "Unknown argument" }
        val serial = string(arguments, "deviceSerial", false)?.also {
            require(it.length <= 200 && it.matches(Regex("[A-Za-z0-9._:-]+"))) { "Invalid deviceSerial" }
        }
        val packageName = string(arguments, "packageName", false) ?: DEFAULT_RUNTIME_PACKAGE
        require(packageName in runtimePackages) { "packageName must be a supported MAT package" }
        val providerArgs = buildJsonObject {
            if (tool.vehicle) {
                val id = string(arguments, "vehicleId", true)!!
                require(id.length <= 200 && id.matches(Regex("[A-Za-z0-9._:-]+"))) { "Invalid vehicleId" }
                put("vehicleId", id)
            }
            if (tool.method == "entries") {
                val kind = string(arguments, "kind", true)!!
                require(kind in setOf("fuel", "expense", "service")) { "kind must be fuel, expense or service" }
                put("kind", kind)
            }
            if (tool.paginated) {
                put("page", integer(arguments, "page", 1, Int.MAX_VALUE))
                put("limit", integer(arguments, "limit", 20, 100))
            }
        }
        val connectionKey = if (tool.method == null) null else validatedConnectionKey()
        // Discovery is lazy so catalog-only usage never needs ADB.
        val adb = adbPath ?: discoverAdb()
        val inventory = execute(listOf(adb, "devices", "-l"))
        val devices = inventory.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("List of devices") && !it.startsWith("*") }.mapNotNull { line ->
            val parts = line.split(Regex("\\s+"))
            if (parts.size < 2) null else parts[0] to parts[1]
        }.toList()
        if (tool.method == null) return buildJsonObject {
            put("devices", JsonArray(devices.map { (id, state) -> buildJsonObject { put("deviceSerial", id); put("state", state) } }))
        }
        val selected = if (serial != null) {
            devices.singleOrNull { it.first == serial && it.second == "device" }?.first
                ?: throw RuntimeBridgeException("Requested device is missing, offline or unauthorized. Check mat_runtime_devices.")
        } else {
            val online = devices.filter { it.second == "device" }
            if (online.size != 1) throw RuntimeBridgeException(if (online.isEmpty()) "No online authorized ADB device. Check mat_runtime_devices." else "Multiple online ADB devices. Supply deviceSerial explicitly.")
            online.single().first
        }
        require(selected.length <= 200 && selected.matches(Regex("[A-Za-z0-9._:-]+"))) { "Invalid ADB device serial" }
        val authenticatedArgs = JsonObject(providerArgs + ("connectionKey" to JsonPrimitive(connectionKey!!)))
        val encoded = Base64.getEncoder().encodeToString(authenticatedArgs.toString().toByteArray(Charsets.UTF_8))
        return decode(execute(listOf(adb, "-s", selected, "shell", "content", "call", "--uri", "content://$packageName.runtime.mcp", "--method", tool.method, "--arg", encoded)), connectionKey, encoded)
    }

    private suspend fun execute(command: List<String>): String {
        val result = runner.run(command)
        if (result.exitCode != 0) throw RuntimeBridgeException("ADB call failed. Check device authorization and the installed compatible MAT app and AI connection settings.")
        return result.output
    }

    private fun validatedConnectionKey(): String {
        val key = connectionKeyProvider()
        val valid = key != null && key.matches(Regex("[A-Za-z0-9_-]{43}")) && try {
            val bytes = Base64.getUrlDecoder().decode(key)
            bytes.size == 32 && Base64.getUrlEncoder().withoutPadding().encodeToString(bytes) == key
        } catch (_: IllegalArgumentException) { false }
        if (!valid) throw RuntimeBridgeException("Configure MAT_MCP_CONNECTION_KEY using a new key from MAT Settings → AI connections. A compatible app update is required.")
        return key
    }

    private fun decode(output: String, connectionKey: String, encodedRequest: String): JsonObject {
        if (output.contains(connectionKey) || output.contains(encodedRequest)) {
            throw RuntimeBridgeException("MAT runtime returned an unsafe response.")
        }
        val fields = Regex("(?:[\\[{,]\\s*)payload=([A-Za-z0-9+/=]+)(?=\\s*[,}\\]])").findAll(output).toList()
        if (fields.size != 1) throw RuntimeBridgeException("MAT runtime returned no valid payload. Install/open the supported MAT app update and enable Settings → AI connections.")
        val envelope = try {
            val bytes = Base64.getDecoder().decode(fields.single().groupValues[1])
            require(bytes.size <= 192 * 1024)
            Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
        } catch (_: Exception) { throw RuntimeBridgeException("MAT runtime returned an invalid or oversized payload.") }
        val decodedJson = envelope.toString()
        if (decodedJson.contains(connectionKey) || decodedJson.contains(encodedRequest)) {
            throw RuntimeBridgeException("MAT runtime returned an unsafe response.")
        }
        when ((envelope["ok"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull) {
            true -> return envelope["data"] as? JsonObject ?: throw RuntimeBridgeException("MAT runtime returned invalid data.")
            false -> {
                val error = envelope["error"] as? JsonObject
                val code = (error?.get("code") as? JsonPrimitive)?.contentOrNull?.take(80) ?: "RUNTIME_ERROR"
                val message = (error?.get("message") as? JsonPrimitive)?.contentOrNull?.take(500) ?: "MAT runtime request failed."
                throw RuntimeBridgeException("$code: $message")
            }
            null -> throw RuntimeBridgeException("MAT runtime returned an invalid envelope.")
        }
    }

    private fun string(args: JsonObject, key: String, required: Boolean): String? {
        if (key !in args && !required) return null
        val value = (args[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
        require(!value.isNullOrBlank()) { "$key must be a nonblank string" }
        return value
    }
    private fun integer(args: JsonObject, key: String, default: Int, max: Int): Int {
        if (key !in args) return default
        val value = (args[key] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
        require(value != null && value in 1..max) { "$key must be an integer between 1 and $max" }
        return value
    }
}
