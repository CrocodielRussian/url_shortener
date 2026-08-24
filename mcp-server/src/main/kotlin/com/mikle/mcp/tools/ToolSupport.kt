package com.mikle.mcp.tools

import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

val toolJson = Json {
    explicitNulls = false
    ignoreUnknownKeys = true
}

fun textResult(value: String): CallToolResult =
    CallToolResult(content = listOf(TextContent(text = value)))

inline fun <reified T> jsonResult(value: T): CallToolResult =
    CallToolResult(content = listOf(TextContent(text = toolJson.encodeToString(value))))

fun errorResult(message: String): CallToolResult =
    CallToolResult(
        content = listOf(TextContent(text = message)),
        isError = true,
    )
