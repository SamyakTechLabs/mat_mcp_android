package com.samyaktechlabs.mat.mcp

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class CatalogClientTest {
    @Test fun get_stalledResponseBodyHonorsTotalDeadline() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val release = CountDownLatch(1)
        server.createContext("/api/vehicles/years") { exchange ->
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use {
                it.write("{".toByteArray())
                it.flush()
                release.await(5, TimeUnit.SECONDS)
            }
        }
        server.start()
        val start = System.nanoTime()
        try {
            try {
                CatalogClient("http://127.0.0.1:${server.address.port}", Duration.ofMillis(250))
                    .get("years", emptyMap())
                fail("Stalled body should fail")
            } catch (_: CatalogException) { }
            assertTrue("Stalled body exceeded deadline", Duration.ofNanos(System.nanoTime() - start).toMillis() < 2000)
        } finally {
            release.countDown()
            server.stop(0)
        }
    }

    @Test fun get_rejectsOversizedResponse() = runTest {
        val body = """{"success":true,"data":[],"padding":"${"x".repeat(2 * 1024 * 1024)}"}"""
        withServer(200, body) { base ->
            try { CatalogClient(base).get("years", mapOf("page" to 1, "limit" to 20)); fail("Accepted oversized body") }
            catch (_: CatalogException) { }
        }
    }

    @Test fun get_doesNotFollowRedirects() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var followed = false
        server.createContext("/api/vehicles/years") { exchange ->
            exchange.responseHeaders.add("Location", "/landing")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/landing") { exchange ->
            followed = true
            val bytes = """{"success":true,"data":[]}""".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            try { CatalogClient("http://127.0.0.1:${server.address.port}").get("years", emptyMap()); fail("Followed redirect") }
            catch (_: CatalogException) { }
            assertFalse(followed)
        } finally { server.stop(0) }
    }

    @Test fun get_encodesRequestAndReturnsJson() = runTest {
        withServer(200, """{"success":true,"page":1,"hasMore":false,"data":[]}""") { base ->
            val client = CatalogClient(base)
            assertTrue(client.get("years", mapOf("page" to 1, "limit" to 20))["success"]!!.jsonPrimitive.boolean)
        }
    }

    @Test fun get_rejectsHttpFailuresMalformedAndUnsuccessfulResponses() = runTest {
        listOf(
            500 to "sensitive backend details",
            302 to "redirect",
            200 to "not JSON",
            200 to """{"success":false,"data":[]}""",
            200 to """{"success":true}""",
            200 to "[]",
        ).forEach { (status, body) ->
            withServer(status, body) { base ->
                try { CatalogClient(base).get("years", mapOf("page" to 1, "limit" to 20)); fail("Accepted $status $body") }
                catch (e: CatalogException) { assertFalse(e.message.orEmpty().contains("sensitive backend")) }
            }
        }
    }

    @Test fun get_rejectsUnknownEndpoint() = runTest {
        try { CatalogClient().get("../users/profile", emptyMap()); fail("Accepted unknown endpoint") }
        catch (_: IllegalArgumentException) { }
    }

    private suspend fun withServer(status: Int, body: String, block: suspend (String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/vehicles/years") { exchange ->
            assertEquals("page=1&limit=20", exchange.requestURI.rawQuery)
            assertEquals("GET", exchange.requestMethod)
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, 0)
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try { block("http://127.0.0.1:${server.address.port}") } finally { server.stop(0) }
    }
}
