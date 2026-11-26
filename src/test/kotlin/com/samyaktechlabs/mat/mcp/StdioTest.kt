package com.samyaktechlabs.mat.mcp

import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.CompletableFuture
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class StdioTest {
    @Test fun initialize_stdoutContainsOnlyProtocolAndEofExits() {
        val process = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/java").absolutePath,
            "-cp", System.getProperty("mat.mcp.classpath"),
            "com.samyaktechlabs.mat.mcp.MainKt",
        ).apply { environment().remove("MAT_MCP_CONNECTION_KEY") }.start()
        // Drain both pipes while the server is running: tools/list may exceed pipe capacity.
        val listedReady = CompletableFuture<Unit>()
        val output = CompletableFuture.supplyAsync {
            val lines = mutableListOf<String>()
            process.inputStream.bufferedReader().forEachLine { line ->
                lines += line
                if (runCatching { Json.parseToJsonElement(line).jsonObject["id"]?.jsonPrimitive?.intOrNull }.getOrNull() == 2) listedReady.complete(Unit)
            }
            lines
        }
        val errors = CompletableFuture.supplyAsync { process.errorStream.bufferedReader().readText() }
        try {
            process.outputStream.bufferedWriter().use {
                it.write("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"stdio-test","version":"1"}}}""")
                it.newLine()
                it.write("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
                it.newLine()
                it.write("""{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}""")
                it.newLine()
                it.flush()
                listedReady.get(10, TimeUnit.SECONDS)
            }
            assertTrue("Server must stop on EOF", process.waitFor(10, TimeUnit.SECONDS))
            assertEquals(errors.get(5, TimeUnit.SECONDS), 0, process.exitValue())
            val lines = output.get(5, TimeUnit.SECONDS)
            assertTrue("Handshake must return a response", lines.isNotEmpty())
            val messages = lines.map { line ->
                assertTrue("Non-protocol stdout: $line", line.startsWith("{"))
                Json.parseToJsonElement(line).jsonObject
            }
            val response = messages.single { it["id"]?.jsonPrimitive?.intOrNull == 1 }
            val listed = messages.single { it["id"]?.jsonPrimitive?.intOrNull == 2 }["result"]!!.jsonObject["tools"]!!.jsonArray
            val names = listed.map { it.jsonObject["name"]!!.jsonPrimitive.content }.toSet()
            assertEquals(setOf("mat_list_years", "mat_list_makes", "mat_list_models", "mat_list_variants", "mat_get_maintenance_profiles"), names)
            assertEquals(5, names.size)
            val instructions = response["result"]!!.jsonObject["instructions"]!!.jsonPrimitive.content
            assertFalse(instructions.contains("AI connections"))
            assertFalse(instructions.contains("MAT_MCP_CONNECTION_KEY"))
            assertTrue(listed.all { !it.jsonObject["inputSchema"].toString().contains("connectionKey") })
            assertFalse(lines.joinToString().contains("A".repeat(43)))
            assertEquals("0.5.0", response["result"]!!.jsonObject["serverInfo"]!!.jsonObject["version"]!!.jsonPrimitive.content)
            assertEquals("mat", response["result"]!!.jsonObject["serverInfo"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        } finally {
            process.destroyForcibly()
        }
    }
}
