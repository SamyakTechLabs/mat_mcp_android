package com.samyaktechlabs.mat.mcp

import java.util.Base64
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class RuntimeToolsTest {
    private val key = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { it.toByte() })
    private val commands = mutableListOf<List<String>>()
    private var devices = "List of devices attached\nemulator-5554\tdevice product:test\n"
    private var response = envelope("""{"ok":true,"data":{"source":"running_android_app","packageName":"com.samyaktechlabs.myautotracker","capturedAt":"2026-11-24T00:00:00Z"}}""")
    private val tools = RuntimeTools("/sdk/platform-tools/adb", CommandRunner { args ->
        commands += args
        CommandOutput(0, if (args.last() == "-l") devices else response)
    }, connectionKeyProvider = { key })

    @Test fun call_safeArgsAndPagination_usesOnlyContentCall() = runBlocking {
        tools.call("mat_runtime_list_entries", Json.parseToJsonElement("""{"vehicleId":"vehicle-7","kind":"fuel","packageName":"com.samyaktechlabs.myautotracker.staging"}""").jsonObject)
        val command = commands.last()
        assertEquals(listOf("/sdk/platform-tools/adb", "-s", "emulator-5554", "shell", "content", "call", "--uri", "content://com.samyaktechlabs.myautotracker.staging.runtime.mcp", "--method", "entries", "--arg"), command.dropLast(1))
        assertEquals(Json.parseToJsonElement("""{"vehicleId":"vehicle-7","kind":"fuel","page":1,"limit":20,"connectionKey":"$key"}"""), Json.parseToJsonElement(String(Base64.getDecoder().decode(command.last()), Charsets.UTF_8)))
    }

    @Test fun call_invalidArguments_neverStartsAdb() = runBlocking {
        for (json in listOf("""{"packageName":"other.app"}""", """{"deviceSerial":"x;touch /tmp/x"}""", """{"page":0}""", """{"limit":101}""", """{"page":"1"}""", """{"sql":"select *"}""")) {
            expectFailure { tools.call("mat_runtime_list_vehicles", Json.parseToJsonElement(json).jsonObject) }
        }
        assertTrue(commands.isEmpty())
        expectFailure { tools.call("mat_runtime_status", buildJsonObject { put("page", 1) }) }
        expectFailure { tools.call("mat_runtime_list_entries", buildJsonObject { put("vehicleId", "vehicle-1"); put("kind", "documents") }) }
    }

    @Test fun call_ambiguousOfflineUnauthorized_rejectsSelection() = runBlocking {
        devices += "phone\tdevice\noffline-phone\toffline\nlocked\tunauthorized\n"
        expectFailure { tools.call("mat_runtime_status", buildJsonObject {}) }
        for (serial in listOf("offline-phone", "locked", "missing")) {
            expectFailure { tools.call("mat_runtime_status", buildJsonObject { put("deviceSerial", serial) }) }
        }
        tools.call("mat_runtime_status", buildJsonObject { put("deviceSerial", "phone") })
        assertEquals("phone", commands.last()[2])
    }

    @Test fun call_badOrErrorPayload_isToolFailure() = runBlocking {
        for (raw in listOf("No result found.", "Result: Bundle[{payload=%%%}]", envelope("{}"), envelope("""{"ok":false,"error":{"code":"LOCKED","message":"Vehicle requires Premium"}}"""), envelope("""{"ok":true,"data":[]}"""))) {
            response = raw
            expectFailure { tools.call("mat_runtime_status", buildJsonObject {}) }
        }
    }

    @Test fun devices_includesDisconnectedStatesWithoutSelectingThem() = runBlocking {
        devices += "locked\tunauthorized\noffline-phone\toffline\n"
        val result = tools.call("mat_runtime_devices", buildJsonObject {})
        assertEquals(3, result["devices"]!!.jsonArray.size)
        assertEquals(1, commands.size)
    }

    @Test fun call_oversizedDuplicateAndWrongTypedEnvelopes_rejects() = runBlocking {
        for (raw in listOf(
            envelope("""{"ok":true,"data":{"padding":"${"x".repeat(192 * 1024)}"}}"""),
            response + response,
            envelope("""{"ok":"true","data":{}}"""),
        )) {
            response = raw
            expectFailure { tools.call("mat_runtime_status", buildJsonObject {}) }
        }
    }

    @Test fun call_nonzeroExit_omitsProcessOutputFromError() = runBlocking {
        val failed = RuntimeTools("/adb", CommandRunner { CommandOutput(1, "private diagnostic value") }, connectionKeyProvider = { key })
        try {
            failed.call("mat_runtime_status", buildJsonObject {})
            fail("Expected ADB failure")
        } catch (e: RuntimeBridgeException) { assertFalse(e.message!!.contains("private diagnostic")) }
    }

    @Test fun discoverAdb_explicitExecutableWinsAndInvalidOverrideFails() {
        val directory = Files.createTempDirectory("mat-adb-path").toFile()
        val executable = java.io.File(directory, "fake adb")
        try {
            executable.writeText("#!/bin/sh\nexit 0\n")
            assertTrue(executable.setExecutable(true))
            assertEquals(executable.absolutePath, discoverAdb(mapOf("MAT_ADB_PATH" to executable.path)))
            try { discoverAdb(mapOf("MAT_ADB_PATH" to directory.path)); fail("Expected invalid override") }
            catch (_: RuntimeBridgeException) { }
        } finally { directory.deleteRecursively() }
    }

    @Test fun call_missingOrMalformedConnectionKey_deniesBeforeAdb() = runBlocking {
        for (candidate in listOf(null, "", "not-a-key", key + "=", "A".repeat(42), "B".repeat(43))) {
            val protected = RuntimeTools("/adb", CommandRunner { fail("Must reject before any ADB call"); CommandOutput(0, "") }, connectionKeyProvider = { candidate })
            try {
                protected.call("mat_runtime_status", buildJsonObject {})
                fail("Expected connection configuration failure")
            } catch (e: RuntimeBridgeException) {
                assertTrue(e.message!!.contains("MAT_MCP_CONNECTION_KEY"))
                if (!candidate.isNullOrBlank()) assertFalse(e.message!!.contains(candidate))
            }
        }
    }

    @Test fun devices_missingConnectionKey_doesNotReadKey() = runBlocking {
        val discovery = RuntimeTools("/adb", CommandRunner { CommandOutput(0, devices) }, connectionKeyProvider = { fail("Discovery must not request a key"); null })
        assertEquals(1, discovery.call("mat_runtime_devices", buildJsonObject {})["devices"]!!.jsonArray.size)
    }

    @Test fun call_secretCannotBeToolArgumentOrReturnedData() = runBlocking {
        expectFailure { tools.call("mat_runtime_status", buildJsonObject { put("connectionKey", key) }) }
        assertTrue(commands.isEmpty())
        for (payload in listOf(
            """{"ok":true,"data":{"unexpected":"$key"}}""",
            """{"ok":false,"error":{"code":"ERROR","message":"$key"}}""",
        )) {
            response = envelope(payload)
            try { tools.call("mat_runtime_status", buildJsonObject {}); fail("Secret must never be returned") }
            catch (e: RuntimeBridgeException) { assertFalse(e.message!!.contains(key)) }
        }
    }

    @Test fun call_encodedRequestInDecodedEnvelope_isNeverReturned() = runBlocking {
        val reflecting = RuntimeTools("/adb", CommandRunner { args ->
            if (args.last() == "-l") CommandOutput(0, devices)
            else CommandOutput(0, envelope(buildJsonObject {
                put("ok", true)
                put("data", buildJsonObject { put("echo", args.last()) })
            }.toString()))
        }, connectionKeyProvider = { key })
        try {
            reflecting.call("mat_runtime_status", buildJsonObject {})
            fail("Encoded authenticated request must never reach the model")
        } catch (e: RuntimeBridgeException) {
            assertFalse(e.message!!.contains(key))
            val encoded = Base64.getEncoder().encodeToString(buildJsonObject { put("connectionKey", key) }.toString().toByteArray())
            assertFalse(e.message!!.contains(encoded))
        }
    }

    private suspend fun expectFailure(block: suspend () -> Unit) {
        try { block(); fail("Expected a validation or runtime failure") } catch (_: IllegalArgumentException) { } catch (_: RuntimeBridgeException) { }
    }
    private fun envelope(json: String) = "Result: Bundle[{payload=${Base64.getEncoder().encodeToString(json.toByteArray())}}]"
}
