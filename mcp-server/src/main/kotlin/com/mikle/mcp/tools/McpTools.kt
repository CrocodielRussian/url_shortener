package com.mikle.mcp.tools

import com.mikle.mcp.api.UrlShortenerClient
import com.mikle.mcp.auth.AuthContext
import com.mikle.mcp.auth.ForbiddenException
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

fun createMcpServer(
    auth: AuthContext,
    client: UrlShortenerClient,
): Server {
    val server = Server(
        serverInfo = Implementation(
            name = "url-shortener-mcp",
            version = "1.0.0",
        ),
        options = ServerOptions(
            capabilities = ServerCapabilities(
                tools = ServerCapabilities.Tools(listChanged = false),
            ),
        ),
    )

    server.addTool(
        name = "list_my_urls",
        description = "List URLs owned by the currently authenticated user.",
        inputSchema = ToolSchema(properties = buildJsonObject {}),
        toolAnnotations = ToolAnnotations(readOnlyHint = true, openWorldHint = false),
    ) {
        safely { jsonResult(client.list(auth)) }
    }

    server.addTool(
        name = "find_url",
        description = "Find one URL owned by the currently authenticated user.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("id") {
                    put("type", "integer")
                    put("description", "URL database identifier")
                }
            },
            required = listOf("id"),
        ),
        toolAnnotations = ToolAnnotations(readOnlyHint = true, openWorldHint = false),
    ) { request ->
        safely { jsonResult(client.find(auth, request.requiredLong("id"))) }
    }

    server.addTool(
        name = "create_short_url",
        description = "Create a short URL for an HTTP(S) URL owned by the current user.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("url") {
                    put("type", "string")
                    put("description", "The long HTTP(S) URL to shorten")
                }
            },
            required = listOf("url"),
        ),
        toolAnnotations = ToolAnnotations(
            readOnlyHint = false,
            destructiveHint = false,
            idempotentHint = true,
            openWorldHint = false,
        ),
    ) { request ->
        safely {
            val url = request.requiredString("url")
            require(url.startsWith("http://") || url.startsWith("https://")) {
                "Only HTTP(S) URLs are supported"
            }
            jsonResult(client.create(auth, url))
        }
    }

    server.addTool(
        name = "delete_url",
        description = "Delete one URL owned by the authenticated user.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("id") {
                    put("type", "integer")
                    put("description", "URL database identifier")
                }
            },
            required = listOf("id"),
        ),
        toolAnnotations = ToolAnnotations(
            readOnlyHint = false,
            destructiveHint = true,
            idempotentHint = true,
            openWorldHint = false,
        ),
    ) { request ->
        safely {
            client.delete(auth, request.requiredLong("id"))
            textResult("URL deleted")
        }
    }

    server.addTool(
        name = "clear_my_urls",
        description = "Delete all URLs owned by the authenticated user. This is destructive.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("confirmed") {
                    put("type", "boolean")
                    put("description", "Must be true after explicit user confirmation")
                }
            },
            required = listOf("confirmed"),
        ),
        toolAnnotations = ToolAnnotations(
            readOnlyHint = false,
            destructiveHint = true,
            idempotentHint = true,
            openWorldHint = false,
        ),
    ) { request ->
        safely {
            val confirmed = request.requiredBoolean("confirmed")
            if (!confirmed) {
                textResult("No URLs were deleted. Explicit confirmation is required.")
            } else {
                client.clear(auth)
                textResult("All URLs deleted")
            }
        }
    }

    return server
}

private suspend fun safely(block: suspend () -> CallToolResult): CallToolResult =
    try {
        block()
    } catch (exception: ForbiddenException) {
        errorResult("Permission denied: " + exception.message)
    } catch (exception: IllegalArgumentException) {
        errorResult("Invalid tool arguments: " + exception.message)
    } catch (exception: Exception) {
        errorResult("URL Shortener operation failed")
    }

private fun CallToolRequest.requiredString(name: String): String =
    arguments?.get(name)?.jsonPrimitive?.content
        ?.takeIf(String::isNotBlank)
        ?: throw IllegalArgumentException(name + " is required")

private fun CallToolRequest.requiredLong(name: String): Long =
    requiredString(name).toLongOrNull()
        ?: throw IllegalArgumentException(name + " must be an integer")

private fun CallToolRequest.requiredBoolean(name: String): Boolean =
    arguments?.get(name)?.jsonPrimitive?.booleanOrNull
        ?: throw IllegalArgumentException(name + " must be boolean")
