package com.samyaktechlabs.mat.mcp

import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.ByteBuffer
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.Flow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*

class CatalogException(message: String) : RuntimeException(message)

internal class CatalogClient(
    private val baseUrl: String = "https://dev.myautotracker.app",
    private val timeout: Duration = Duration.ofSeconds(20),
) {
    private val http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    suspend fun get(endpoint: String, query: Map<String, Int>): JsonObject {
        require(endpoint in setOf("years", "makes", "models", "filter", "variants")) { "Unknown catalog endpoint" }
        val parameters = query.entries.joinToString("&") { "${it.key}=${it.value}" }
        val request = HttpRequest.newBuilder(URI.create("$baseUrl/api/vehicles/$endpoint?$parameters"))
            .timeout(timeout)
            .header("Accept", "application/json")
            .header("User-Agent", "MAT-MCP/0.5.0")
            .GET().build()
        try {
            val response = withContext(Dispatchers.IO) {
                withTimeout(timeout.toMillis()) {
                    runInterruptible { http.send(request) { LimitedBodySubscriber() } }
                }
            }
            if (response.statusCode() !in 200..299) {
                throw CatalogException("MAT catalog returned HTTP ${response.statusCode()}. Retry later.")
            }
            val body = Json.parseToJsonElement(response.body().toString(Charsets.UTF_8)) as? JsonObject
                ?: throw CatalogException("MAT catalog returned an invalid response.")
            if ((body["success"] as? JsonPrimitive)?.booleanOrNull != true || body["data"] !is JsonArray) {
                throw CatalogException("MAT catalog did not return a successful data page.")
            }
            return body
        } catch (_: TimeoutCancellationException) {
            throw CatalogException("MAT catalog request timed out. Retry later.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: CatalogException) {
            throw e
        } catch (_: Exception) {
            throw CatalogException("MAT catalog could not be read. Check your connection and retry.")
        }
    }
}

/** Bounds streamed responses even when Content-Length is missing or incorrect. */
private class LimitedBodySubscriber : HttpResponse.BodySubscriber<ByteArray> {
    private val result = CompletableFuture<ByteArray>()
    private val bytes = ByteArrayOutputStream()
    private lateinit var subscription: Flow.Subscription

    override fun getBody(): CompletionStage<ByteArray> = result

    override fun onSubscribe(subscription: Flow.Subscription) {
        this.subscription = subscription
        subscription.request(1)
    }

    override fun onNext(buffers: List<ByteBuffer>) {
        for (buffer in buffers) {
            if (bytes.size().toLong() + buffer.remaining() > 2 * 1024 * 1024) {
                subscription.cancel()
                result.completeExceptionally(CatalogException("MAT catalog response is too large. Use a smaller limit."))
                return
            }
            val chunk = ByteArray(buffer.remaining())
            buffer.get(chunk)
            bytes.write(chunk)
        }
        subscription.request(1)
    }

    override fun onError(throwable: Throwable) { result.completeExceptionally(throwable) }
    override fun onComplete() { result.complete(bytes.toByteArray()) }
}
