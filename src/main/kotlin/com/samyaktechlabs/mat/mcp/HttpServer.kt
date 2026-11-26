package com.samyaktechlabs.mat.mcp

import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.modelcontextprotocol.kotlin.sdk.server.DnsRebindingProtection
import io.modelcontextprotocol.kotlin.sdk.server.StreamableHttpServerTransport
import io.modelcontextprotocol.kotlin.sdk.types.McpJson
import kotlinx.coroutines.sync.Semaphore

internal fun runHttp() {
    val port = System.getenv("PORT")?.let {
        requireNotNull(it.toIntOrNull()?.takeIf { value -> value in 1..65535 }) { "PORT must be between 1 and 65535" }
    } ?: 8080
    val hosts = listOf("localhost", "127.0.0.1", "[::1]") +
        listOfNotNull(System.getenv("RENDER_EXTERNAL_HOSTNAME")) +
        System.getenv("MAT_MCP_ALLOWED_HOSTS").orEmpty().split(',').map(String::trim).filter(String::isNotEmpty)
    val origins = hosts.map { "https://$it" } +
        System.getenv("MAT_MCP_ALLOWED_ORIGINS").orEmpty().split(',').map(String::trim).filter(String::isNotEmpty)
    val catalog = CatalogTools(CatalogClient()::get)
    val slots = Semaphore(16)
    embeddedServer(CIO, host = System.getenv("MAT_MCP_HOST") ?: "0.0.0.0", port = port) {
        install(ContentNegotiation) { json(McpJson) }
        routing {
            get("/") { call.respondText("MAT MCP: connect a Streamable HTTP MCP client to /mcp. Public vehicle catalog only.") }
            get("/health") { call.respondText("ok") }
            route("/mcp") {
                install(DnsRebindingProtection) {
                    allowedHosts = hosts
                    allowedOrigins = origins
                }
                post {
                    if (!slots.tryAcquire()) {
                        call.response.header(HttpHeaders.RetryAfter, "5")
                        call.respondText("Server busy; retry shortly.", status = HttpStatusCode.ServiceUnavailable)
                        return@post
                    }
                    // Per-request transports keep anonymous clients independent and retain no idle sessions.
                    val server = createCatalogServer(catalog)
                    val transport = StreamableHttpServerTransport(
                        StreamableHttpServerTransport.Configuration(enableJsonResponse = true, maxRequestBodySize = 65536),
                    ).also { it.setSessionIdGenerator(null) }
                    try {
                        server.createSession(transport)
                        transport.handleRequest(null, call)
                    } finally {
                        try { server.close() } finally { slots.release() }
                    }
                }
                get {
                    call.response.header(HttpHeaders.Allow, "POST")
                    call.respond(HttpStatusCode.MethodNotAllowed)
                }
                delete {
                    call.response.header(HttpHeaders.Allow, "POST")
                    call.respond(HttpStatusCode.MethodNotAllowed)
                }
            }
        }
    }.start(wait = true)
}
