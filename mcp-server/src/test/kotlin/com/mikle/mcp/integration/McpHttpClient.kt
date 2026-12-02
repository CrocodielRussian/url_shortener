package com.mikle.mcp.integration

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class McpHttpClient(private val client: HttpClient, private val token: String) {
    private var nextId = 1
    private var protocol: String? = null

    suspend fun initialize(): JsonObject {
        val initialized = result(
            "initialize",
            buildJsonObject {
                put("protocolVersion", PROTOCOL_VERSION)
                put("capabilities", JsonObject(emptyMap()))
                put("clientInfo", buildJsonObject {
                    put("name", "integration-test")
                    put("version", "1.0")
                })
            },
        )
        protocol = initialized.getValue("protocolVersion").jsonPrimitive.content
        assertEquals(PROTOCOL_VERSION, protocol)
        val notification = client.sendMcp(
            """{"jsonrpc":"2.0","method":"notifications/initialized"}""",
            token,
            protocol,
        )
        assertEquals(HttpStatusCode.Accepted, notification.status)
        assertEquals("", notification.bodyAsText())
        assertNull(notification.headers["Mcp-Session-Id"])
        return initialized
    }

    suspend fun result(method: String, params: JsonObject? = null): JsonObject {
        val envelope = rpc(method, params)
        assertNull(envelope["error"], envelope.toString())
        return envelope.getValue("result").jsonObject
    }

    suspend fun tool(name: String, arguments: JsonObject = JsonObject(emptyMap())): ToolResponse {
        val result = result("tools/call", buildJsonObject {
            put("name", name)
            put("arguments", arguments)
        })
        val content = result.getValue("content").jsonArray.single().jsonObject
        assertEquals("text", content.getValue("type").jsonPrimitive.content)
        return ToolResponse(
            result["isError"]?.jsonPrimitive?.booleanOrNull ?: false,
            content.getValue("text").jsonPrimitive.content,
        )
    }

    suspend fun rpc(method: String, params: JsonObject? = null): JsonObject {
        val id = nextId++
        val request = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            params?.let { put("params", it) }
        }
        val response = client.sendMcp(request.toString(), token, protocol)
        val body = response.bodyAsText()

        assertEquals(HttpStatusCode.OK, response.status, body)
        assertEquals(ContentType.Application.Json, response.contentType()?.withoutParameters())
        assertNull(response.headers["Mcp-Session-Id"])
        val json = Json.parseToJsonElement(body).jsonObject
        assertEquals("2.0", json.getValue("jsonrpc").jsonPrimitive.content)
        assertEquals(id.toString(), json.getValue("id").jsonPrimitive.content)
        return json
    }

    data class ToolResponse(val isError: Boolean, val text: String)
}

internal const val PROTOCOL_VERSION = "2025-11-25"

internal suspend fun HttpClient.sendMcp(
    payload: String,
    token: String? = null,
    protocol: String? = PROTOCOL_VERSION,
    host: String = "localhost",
    origin: String? = null,
): HttpResponse = post("/mcp") {
    contentType(ContentType.Application.Json)
    header(HttpHeaders.Accept, "application/json, text/event-stream")
    token?.let { header(HttpHeaders.Authorization, "Bearer $it") }
    protocol?.let { header("Mcp-Protocol-Version", it) }
    header(HttpHeaders.Host, host)
    origin?.let { header(HttpHeaders.Origin, it) }
    setBody(payload)
}
