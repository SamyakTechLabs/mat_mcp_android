package com.samyaktechlabs.mat.mcp

import java.io.File
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class HttpTest {
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()
    private val initialize = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"http-test","version":"1"}}}"""

    @Test fun http_servesAnonymousIndependentClientsAndBoundsRequests() {
        val port = ServerSocket(0).use { it.localPort }
        val process = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/java").absolutePath,
            "-cp", System.getProperty("mat.mcp.classpath"),
            "com.samyaktechlabs.mat.mcp.MainKt", "--http",
        ).apply {
            environment()["PORT"] = port.toString()
            environment()["MAT_MCP_HOST"] = "127.0.0.1"
            environment().remove("MAT_MCP_CONNECTION_KEY")
        }.start()
        val output = CompletableFuture.supplyAsync { process.inputStream.bufferedReader().readText() }
        val errors = CompletableFuture.supplyAsync { process.errorStream.bufferedReader().readText() }
        val base = "http://127.0.0.1:$port"
        fun request(path: String, body: String? = null, origin: String? = null): HttpResponse<String> {
            val builder = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(5))
            if (body != null) builder.header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("MCP-Protocol-Version", "2025-06-18")
                .POST(HttpRequest.BodyPublishers.ofString(body))
            origin?.let { builder.header("Origin", it) }
            return client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        }
        try {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            var ready = false
            while (System.nanoTime() < deadline && process.isAlive) {
                if (runCatching { request("/health").statusCode() == 200 }.getOrDefault(false)) { ready = true; break }
                Thread.sleep(50)
            }
            assertTrue("HTTP mode must start and serve /health", ready)
            assertEquals("ok", request("/health").body())
            repeat(2) {
                val response = request("/mcp", initialize)
                assertEquals(response.body(), 200, response.statusCode())
                assertTrue(response.headers().firstValue("mcp-session-id").isEmpty)
                val info = Json.parseToJsonElement(response.body()).jsonObject["result"]!!.jsonObject["serverInfo"]!!.jsonObject
                assertEquals("mat", info["name"]!!.jsonPrimitive.content)
                assertEquals("0.5.0", info["version"]!!.jsonPrimitive.content)
            }
            val listed = request("/mcp", """{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}""")
            assertEquals(listed.body(), 200, listed.statusCode())
            val tools = Json.parseToJsonElement(listed.body()).jsonObject["result"]!!.jsonObject["tools"]!!.jsonArray
            assertEquals(setOf("mat_list_years", "mat_list_makes", "mat_list_models", "mat_list_variants", "mat_get_maintenance_profiles"), tools.map { it.jsonObject["name"]!!.jsonPrimitive.content }.toSet())
            val invalid = request("/mcp", """{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"mat_list_years","arguments":{"limit":101}}}""")
            assertEquals(200, invalid.statusCode())
            assertEquals(true, Json.parseToJsonElement(invalid.body()).jsonObject["result"]!!.jsonObject["isError"]!!.jsonPrimitive.boolean)
            assertEquals(403, request("/mcp", initialize, "https://untrusted.example").statusCode())
            assertEquals(200, request("/mcp", initialize, base).statusCode())
            assertEquals(413, request("/mcp", " ".repeat(65537)).statusCode())
            assertEquals(405, request("/mcp").statusCode())
            assertEquals(404, request("/private").statusCode())
        } finally {
            process.destroy()
            if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly()
            output.get(5, TimeUnit.SECONDS)
            errors.get(5, TimeUnit.SECONDS)
        }
    }
}
