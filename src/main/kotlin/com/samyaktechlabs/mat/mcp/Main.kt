package com.samyaktechlabs.mat.mcp

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.server.StdioServerTransport
import io.modelcontextprotocol.kotlin.sdk.types.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.io.asSink
import kotlinx.io.asSource
import kotlinx.io.buffered
import kotlinx.serialization.json.*

suspend fun main(args: Array<String>) {
    // kotlin-logging 8 emits a stdout banner by default, which corrupts stdio MCP.
    System.setProperty("kotlin-logging.logStartupMessage", "false")
    System.setProperty("kotlin-logging-to-jul", "true")
    when (args.toList()) {
        emptyList<String>() -> runStdio(createCatalogServer())
        listOf("--http") -> runHttp()
        else -> error("Usage: mat-mcp [--http]")
    }
}

internal fun createCatalogServer(catalog: CatalogTools = CatalogTools(CatalogClient()::get)): Server {
    val server = Server(
        serverInfo = Implementation(name = "mat", version = "0.5.0"),
        options = ServerOptions(capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = false))),
        instructions = "MAT currently exposes only five public development vehicle catalog tools. No connection key, phone, ADB, USB or MAT app settings are required. Personal MAT account sign-in, saved vehicles, fuel/expense/service history, reminders, personal maintenance due status and future cost forecasts are unavailable in this version; personal-account authorization has not been implemented. If asked for personal records, clearly state this limitation. Do not instruct users to generate a key, enable phone integration or update the Android app to access removed functionality. Use returned catalog IDs in year > make > model > variant order. Results are paginated: inspect hasMore before claiming completeness. Manufacturer profiles expose resolvedReminders only; they are schedule references, not evidence of personal maintenance status. No writes or private account access are available.",
    )
    for (tool in catalogTools) {
        server.addTool(
            name = tool.name,
            description = "${tool.description} Paginated: page defaults to 1; limit defaults to 20 (maximum 100). Follow hasMore explicitly.",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    for (key in listOf("page", "limit") + tool.parents) {
                        put(key, buildJsonObject {
                            put("type", "integer")
                            put("minimum", if (key == "year") 1886 else 1)
                            put("maximum", when (key) { "limit" -> 100; "year" -> 9999; else -> Int.MAX_VALUE })
                            if (key == "page" || key == "limit") put("default", if (key == "page") 1 else 20)
                        })
                    }
                },
                required = tool.parents,
            ),
            toolAnnotations = ToolAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = true),
        ) { request ->
            try {
                val result = catalog.call(tool.name, request.params.arguments ?: buildJsonObject {})
                CallToolResult(content = listOf(TextContent(result.toString())), structuredContent = result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                CallToolResult(content = listOf(TextContent(e.message ?: "Invalid MAT tool arguments")), isError = true)
            } catch (e: CatalogException) {
                CallToolResult(content = listOf(TextContent(e.message ?: "MAT catalog unavailable")), isError = true)
            }
        }
    }
    return server
}

private suspend fun runStdio(server: Server) {
    val closed = CompletableDeferred<Unit>()
    val transport = StdioServerTransport(System.`in`.asSource().buffered(), System.out.asSink().buffered())
    transport.onClose { closed.complete(Unit) }
    try {
        server.createSession(transport)
        closed.await()
    } finally {
        server.close()
    }
}
