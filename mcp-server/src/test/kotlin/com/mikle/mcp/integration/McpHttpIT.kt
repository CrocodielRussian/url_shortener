package com.mikle.mcp.integration

import com.mikle.mcp.auth.Scope
import com.mikle.mcp.fixtures.OAuthBackendFixture
import com.mikle.mcp.configureModule
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Tag
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Tag("integration")
class McpHttpIT {
    @Test
    fun negotiatesStatelessHttpAndAdvertisesFiveToolSchemas() = withMcp { upstream ->
        val mcp = McpHttpClient(client, upstream.signedToken("alice", Scope.all))

        val initialized = mcp.initialize()
        assertEquals("url-shortener-mcp", initialized.getValue("serverInfo").jsonObject.text("name"))
        assertTrue("tools" in initialized.getValue("capabilities").jsonObject)
        val tools = mcp.result("tools/list").getValue("tools").jsonArray.map { it.jsonObject }

        val expected = mapOf(
            "list_my_urls" to emptyMap(),
            "find_url" to mapOf("id" to "integer"),
            "create_short_url" to mapOf("url" to "string"),
            "delete_url" to mapOf("id" to "integer"),
            "clear_my_urls" to mapOf("confirmed" to "boolean"),
        )
        assertEquals(expected.keys, tools.map { it.text("name") }.toSet())
        assertEquals(expected.size, tools.size)
        tools.forEach { tool ->
            val fields = expected.getValue(tool.text("name"))
            val schema = tool.getValue("inputSchema").jsonObject
            assertEquals("object", schema.text("type"))
            assertEquals(fields, schema.getValue("properties").jsonObject.mapValues { it.value.jsonObject.text("type") })
            assertEquals(fields.keys, schema["required"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }.toSet())
        }
        assertTrue(upstream.exchanges.isEmpty())
        assertTrue(upstream.calls.isEmpty())
    }

    @Test
    fun delegatesEachToolWithItsScopeAndReturnsTheExpectedContent() = withMcp { upstream ->
        val original = upstream.signedToken("alice", Scope.all)
        val mcp = McpHttpClient(client, original)
        mcp.initialize()

        val listed = mcp.tool("list_my_urls")
        assertFalse(listed.isError)
        assertEquals(41, Json.parseToJsonElement(listed.text).jsonArray.single().jsonObject.getValue("id").jsonPrimitive.int)
        val found = mcp.tool("find_url", buildJsonObject { put("id", 41) })
        assertFalse(found.isError)
        assertEquals("https://example.test/alice", Json.parseToJsonElement(found.text).jsonObject.text("longUrl"))
        val longUrl = "https://example.test/new?q=42"
        val created = mcp.tool("create_short_url", buildJsonObject { put("url", longUrl) })
        assertFalse(created.isError)
        assertEquals(longUrl, Json.parseToJsonElement(created.text).jsonObject.text("longUrl"))
        assertEquals(McpHttpClient.ToolResponse(false, "URL deleted"), mcp.tool("delete_url", buildJsonObject { put("id", 41) }))
        assertEquals(
            McpHttpClient.ToolResponse(false, "All URLs deleted"),
            mcp.tool("clear_my_urls", buildJsonObject { put("confirmed", true) }),
        )

        assertEquals(listOf(Scope.READ, Scope.READ, Scope.WRITE, Scope.DELETE, Scope.DELETE),
            upstream.exchanges.map { it.form["scope"] })
        upstream.exchanges.forEach { exchange ->
            assertEquals("POST", exchange.method)
            assertNull(exchange.authorization)
            assertEquals(original, exchange.form["subject_token"])
            assertEquals(upstream.config.apiAudience, exchange.form["audience"])
        }
        assertEquals(
            listOf(
                "GET" to "/api/url/my", "GET" to "/api/url/41", "POST" to "/api/url",
                "DELETE" to "/api/url/41", "DELETE" to "/api/url",
            ),
            upstream.calls.map { it.method to it.path },
        )
        assertTrue(upstream.calls.all { it.authorization == "Bearer upstream-alice" })
        val post = upstream.calls.single { it.method == "POST" }
        assertEquals(buildJsonObject { put("url", longUrl) }, Json.parseToJsonElement(post.body))
    }

    @Test
    fun keepsAuthenticationAndScopesSeparateAcrossTwoTokens() = withMcp { upstream ->
        val aliceToken = upstream.signedToken("alice", setOf(Scope.READ, Scope.DELETE))
        val bobToken = upstream.signedToken("bob", setOf(Scope.READ))
        val alice = McpHttpClient(client, aliceToken)
        val bob = McpHttpClient(client, bobToken)
        alice.initialize()
        bob.initialize()

        val first = alice.tool("list_my_urls")
        val second = bob.tool("list_my_urls")
        assertFalse(first.isError)
        assertFalse(second.isError)
        assertNotEquals(first.text, second.text)
        assertEquals(41, listedId(first))
        assertEquals(42, listedId(second))
        assertEquals(listOf(aliceToken, bobToken), upstream.exchanges.map { it.form["subject_token"] })
        assertEquals(listOf("Bearer upstream-alice", "Bearer upstream-bob"), upstream.calls.map { it.authorization })

        val denied = bob.tool("delete_url", buildJsonObject { put("id", 41) })
        assertTrue(denied.isError)
        assertTrue(denied.text.startsWith("Permission denied"), denied.text)
        assertEquals(2, upstream.exchanges.size)
        assertEquals(2, upstream.calls.size)
        assertFalse(alice.tool("delete_url", buildJsonObject { put("id", 41) }).isError)
        assertEquals("Bearer upstream-alice", upstream.calls.last().authorization)
    }

    @Test
    fun onlyClearsAfterExplicitConfirmationAndWithDeleteScope() = withMcp { upstream ->
        val readonly = McpHttpClient(client, upstream.signedToken("alice", setOf(Scope.READ)))
        val fullAccess = McpHttpClient(client, upstream.signedToken("alice", setOf(Scope.DELETE)))
        readonly.initialize()
        fullAccess.initialize()

        val unconfirmed = fullAccess.tool("clear_my_urls", buildJsonObject { put("confirmed", false) })
        assertFalse(unconfirmed.isError)
        assertTrue(unconfirmed.text.contains("Explicit confirmation is required"), unconfirmed.text)
        val denied = readonly.tool("clear_my_urls", buildJsonObject { put("confirmed", true) })
        assertTrue(denied.isError)
        assertTrue(denied.text.startsWith("Permission denied"), denied.text)
        assertTrue(upstream.exchanges.isEmpty())
        assertTrue(upstream.calls.isEmpty())

        assertFalse(fullAccess.tool("clear_my_urls", buildJsonObject { put("confirmed", true) }).isError)
        assertEquals(Scope.DELETE, upstream.exchanges.single().form["scope"])
        val deleted = upstream.calls.single()
        assertEquals("DELETE", deleted.method)
        assertEquals("/api/url", deleted.path)
    }

    enum class InvalidArgument(val tool: String, val field: String, val value: JsonPrimitive?) {
        ID_MISSING("find_url", "id", null),
        ID_FRACTION("find_url", "id", JsonPrimitive(1.5)),
        ID_QUOTED_INTEGER("find_url", "id", JsonPrimitive("41")),
        URL_MISSING("create_short_url", "url", null),
        URL_WRONG_SCHEME("create_short_url", "url", JsonPrimitive("ftp://example.test/file")),
        URL_WITHOUT_AUTHORITY("create_short_url", "url", JsonPrimitive("https://")),
        CONFIRMATION_QUOTED_BOOLEAN("clear_my_urls", "confirmed", JsonPrimitive("true")),
    }

    @ParameterizedTest
    @EnumSource(InvalidArgument::class)
    fun reportsInvalidToolArgumentsWithoutContactingUpstreams(invalid: InvalidArgument) = withMcp { upstream ->
        val mcp = McpHttpClient(client, upstream.signedToken("alice", Scope.all))
        mcp.initialize()

        val outcome = mcp.tool(invalid.tool, buildJsonObject { invalid.value?.let { put(invalid.field, it) } })
        assertEquals(0, upstream.exchanges.size, "Invalid arguments reached token exchange. Result: $outcome")
        assertEquals(0, upstream.calls.size, "Invalid arguments reached the backend. Result: $outcome")
        assertTrue(outcome.isError, outcome.text)
        assertTrue(outcome.text.startsWith("Invalid tool arguments"), outcome.text)
    }

    @Test
    fun reportsAnUnknownJsonRpcMethodAsAProtocolError() = withMcp { upstream ->
        val mcp = McpHttpClient(client, upstream.signedToken("alice", Scope.all))
        mcp.initialize()

        val unknown = mcp.rpc("tools/unknown")

        assertNull(unknown["result"])
        assertEquals(-32601, unknown.getValue("error").jsonObject.getValue("code").jsonPrimitive.int)
        assertTrue(upstream.calls.isEmpty())
    }

    @ParameterizedTest
    @ValueSource(ints = [401, 403, 404, 500, 503])
    fun reportsBackendFailuresAsToolErrors(status: Int) = withMcp(backendStatus = status) { upstream ->
        val mcp = McpHttpClient(client, upstream.signedToken("alice", setOf(Scope.READ)))
        mcp.initialize()

        val result = mcp.tool("list_my_urls")

        assertTrue(result.isError)
        if (status == 403) {
            assertTrue(result.text.startsWith("Permission denied"), result.text)
        } else {
            assertEquals("URL Shortener operation failed", result.text)
        }
        assertEquals(1, upstream.exchanges.size)
        assertEquals(1, upstream.calls.size)
    }

    @Test
    fun reportsExchangeFailureAsAToolErrorWithoutCallingTheBackend() = withMcp(exchangeStatus = 401) { upstream ->
        val mcp = McpHttpClient(client, upstream.signedToken("alice", setOf(Scope.READ)))
        mcp.initialize()

        val result = mcp.tool("list_my_urls")

        assertEquals(McpHttpClient.ToolResponse(true, "URL Shortener operation failed"), result)
        assertEquals(1, upstream.exchanges.size)
        assertTrue(upstream.calls.isEmpty())
    }

    @ParameterizedTest
    @ValueSource(strings = ["/health/live", "/health/ready"])
    fun servesJsonHealthWithoutAuthentication(path: String) = withMcp { upstream ->
        val response = client.get(path)
        val body = response.bodyAsText()

        assertEquals(HttpStatusCode.OK, response.status, body)
        assertEquals(ContentType.Application.Json, response.contentType()?.withoutParameters())
        assertEquals("UP", Json.parseToJsonElement(body).jsonObject.text("status"))
        assertTrue(upstream.exchanges.isEmpty())
    }

    @ParameterizedTest
    @ValueSource(strings = ["/.well-known/oauth-protected-resource", "/.well-known/oauth-protected-resource/mcp"])
    fun servesProtectedResourceMetadataWithoutAuthentication(path: String) = withMcp { upstream ->
        val response = client.get(path)
        val body = response.bodyAsText()

        assertEquals(HttpStatusCode.OK, response.status, body)
        assertEquals(ContentType.Application.Json, response.contentType()?.withoutParameters())
        val metadata = Json.parseToJsonElement(body).jsonObject
        assertEquals(upstream.config.mcpResource, metadata.text("resource"))
        assertEquals(listOf(upstream.config.issuer), metadata.strings("authorization_servers"))
        assertEquals(Scope.all, metadata.strings("scopes_supported").toSet())
        assertEquals(listOf("header"), metadata.strings("bearer_methods_supported"))
    }

    enum class InvalidBearer { MISSING, MALFORMED, WRONG_AUDIENCE }

    @ParameterizedTest
    @EnumSource(InvalidBearer::class)
    fun challengesInvalidIncomingAuthenticationAtTheHttpLayer(invalid: InvalidBearer) = withMcp { upstream ->
        val token = when (invalid) {
            InvalidBearer.MISSING -> null
            InvalidBearer.MALFORMED -> "invalid-token"
            InvalidBearer.WRONG_AUDIENCE -> upstream.signedToken("alice", Scope.all, "other-audience")
        }
        val response = client.sendMcp(LIST_REQUEST, token)
        val body = response.bodyAsText()

        assertEquals(HttpStatusCode.Unauthorized, response.status, body)
        val challenge = requireNotNull(response.headers[HttpHeaders.WWWAuthenticate])
        assertTrue(challenge.startsWith("Bearer "), challenge)
        assertTrue(challenge.contains("resource=\"${upstream.config.mcpResource}\""), challenge)
        assertTrue(challenge.contains("authorization_uri=\"${upstream.config.issuer}\""), challenge)
        val error = Json.parseToJsonElement(body).jsonObject.text("error")
        assertTrue(error.isNotBlank())
        assertTrue(upstream.exchanges.isEmpty())
        assertTrue(upstream.calls.isEmpty())
    }

    @Test
    fun protectsTheMcpEndpointUsingTheConfiguredHostAndOrigin() = withMcp { upstream ->
        val token = upstream.signedToken("alice", Scope.all)
        val allowedOrigin = upstream.config.allowedOrigins.single()

        assertEquals(
            HttpStatusCode.OK,
            client.sendMcp(LIST_REQUEST, token, host = "localhost", origin = allowedOrigin).status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.sendMcp(LIST_REQUEST, token, host = "disallowed.test", origin = allowedOrigin).status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.sendMcp(LIST_REQUEST, token, host = "localhost", origin = "https://disallowed.test").status,
        )
        assertTrue(upstream.exchanges.isEmpty())
        assertTrue(upstream.calls.isEmpty())
    }

    private fun withMcp(
        exchangeStatus: Int = 200,
        backendStatus: Int? = null,
        test: suspend ApplicationTestBuilder.(OAuthBackendFixture) -> Unit,
    ) = OAuthBackendFixture(exchangeStatus, backendStatus).use { upstream ->
        testApplication {
            environment { config = MapApplicationConfig() }
            application { configureModule(upstream.config) }
            test(upstream)
        }
    }

    private fun listedId(response: McpHttpClient.ToolResponse): Int =
        Json.parseToJsonElement(response.text).jsonArray.single().jsonObject.getValue("id").jsonPrimitive.int

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content

    private fun JsonObject.strings(name: String) = getValue(name).jsonArray.map { it.jsonPrimitive.content }

    private companion object {
        const val LIST_REQUEST = """{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""
    }
}
