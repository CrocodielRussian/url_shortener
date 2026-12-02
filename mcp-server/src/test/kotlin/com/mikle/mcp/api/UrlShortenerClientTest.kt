package com.mikle.mcp.api

import com.mikle.mcp.auth.AuthContext
import com.mikle.mcp.auth.ForbiddenException
import com.mikle.mcp.auth.Scope
import com.mikle.mcp.auth.UnauthorizedException
import com.mikle.mcp.fixtures.testConfig
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.encodedPath
import io.ktor.http.parseQueryString
import io.ktor.serialization.JsonConvertException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

class UrlShortenerClientTest {
    private val config = testConfig()
    private val auth = AuthContext("user-1", Scope.all, "original-token")

    enum class Operation(val method: HttpMethod, val path: String, val scope: String) {
        LIST(HttpMethod.Get, "/api/url/my", Scope.READ),
        FIND(HttpMethod.Get, "/api/url/42", Scope.READ),
        CREATE(HttpMethod.Post, "/api/url", Scope.WRITE),
        DELETE(HttpMethod.Delete, "/api/url/42", Scope.DELETE),
        CLEAR(HttpMethod.Delete, "/api/url", Scope.DELETE),
    }

    @ParameterizedTest
    @EnumSource(Operation::class)
    fun sendsEachOperationWithOnlyTheExchangedBearer(operation: Operation): Unit = runBlocking {
        val engine = MockEngine { request ->
            if (request.url.toString() == config.tokenEndpoint) {
                assertEquals(HttpMethod.Post, request.method)
                assertNull(request.headers[HttpHeaders.Authorization])
                val fields = parseQueryString(request.bodyText())
                assertEquals(auth.accessToken, fields["subject_token"])
                assertEquals(config.apiAudience, fields["audience"])
                assertEquals(operation.scope, fields["scope"])
                assertEquals(listOf("subject_token"), fields.names().filter { fields[it] == auth.accessToken })
                respond("""{"access_token":"$EXCHANGED_TOKEN"}""", headers = jsonHeaders)
            } else {
                assertEquals(config.backendUrl + operation.path, request.url.toString())
                assertEquals(operation.path, request.url.encodedPath)
                assertEquals(operation.method, request.method)
                assertEquals("Bearer $EXCHANGED_TOKEN", request.headers[HttpHeaders.Authorization])
                if (operation == Operation.CREATE) {
                    assertEquals(ContentType.Application.Json, request.body.contentType?.withoutParameters())
                    assertEquals(
                        buildJsonObject { put("url", LONG_URL) },
                        Json.parseToJsonElement(request.bodyText()),
                    )
                    respond(urlJson, HttpStatusCode.Created, jsonHeaders)
                } else {
                    assertIs<OutgoingContent.NoContent>(request.body)
                    when (operation) {
                        Operation.LIST -> respond("[$urlJson]", headers = jsonHeaders)
                        Operation.FIND -> respond(urlJson, headers = jsonHeaders)
                        else -> respond("", HttpStatusCode.NoContent)
                    }
                }
            }
        }

        mockHttp(engine).use { http ->
            val expected = when (operation) {
                Operation.LIST -> listOf(expectedUrl)
                Operation.FIND, Operation.CREATE -> expectedUrl
                Operation.DELETE, Operation.CLEAR -> Unit
            }
            assertEquals(expected, operation.invoke(client(http), auth))
        }
        assertEquals(
            listOf(config.tokenEndpoint, config.backendUrl + operation.path),
            engine.requestHistory.map { it.url.toString() },
        )
    }

    @ParameterizedTest
    @EnumSource(Operation::class)
    fun deniesMissingScopeBeforeAnyHttpRequest(operation: Operation): Unit = runBlocking {
        val engine = MockEngine { error("No exchange or backend request was expected") }
        mockHttp(engine).use { http ->
            assertFailsWith<ForbiddenException> {
                operation.invoke(client(http), auth.copy(scopes = Scope.all - operation.scope))
            }
        }
        assertEquals(emptyList(), engine.requestHistory)
    }

    @Test
    fun doesNotCallTheBackendWhenExchangeFails(): Unit = runBlocking {
        val engine = MockEngine { request ->
            assertEquals(config.tokenEndpoint, request.url.toString())
            respond("", HttpStatusCode.ServiceUnavailable)
        }

        mockHttp(engine).use { http ->
            assertFailsWith<UnauthorizedException> { client(http).list(auth) }
        }
        assertEquals(1, engine.requestHistory.size)
    }

    @ParameterizedTest
    @ValueSource(ints = [401, 403, 404, 500, 503])
    fun mapsBackendErrorsForResponsesWithAndWithoutBodies(status: Int): Unit = runBlocking {
        val engine = MockEngine { request ->
            if (request.url.toString() == config.tokenEndpoint) {
                respond("""{"access_token":"$EXCHANGED_TOKEN"}""", headers = jsonHeaders)
            } else {
                respond("backend details", HttpStatusCode.fromValue(status))
            }
        }

        mockHttp(engine).use { http ->
            listOf(Operation.FIND, Operation.DELETE).forEach { operation ->
                val api = client(http)
                when (status) {
                    401 -> assertFailsWith<UnauthorizedException> { operation.invoke(api, auth) }
                    403 -> assertFailsWith<ForbiddenException> { operation.invoke(api, auth) }
                    else -> assertFailsWith<IllegalStateException> { operation.invoke(api, auth) }
                }
            }
        }
        assertEquals(4, engine.requestHistory.size)
    }

    @Test
    fun rejectsMalformedBackendJson(): Unit = runBlocking {
        val engine = MockEngine { request ->
            val body = if (request.url.toString() == config.tokenEndpoint) {
                """{"access_token":"$EXCHANGED_TOKEN"}"""
            } else {
                "{"
            }
            respond(body, headers = jsonHeaders)
        }

        mockHttp(engine).use { http ->
            assertFailsWith<JsonConvertException> { client(http).list(auth) }
        }
    }

    private fun client(http: io.ktor.client.HttpClient) =
        UrlShortenerClient(http, config, TokenExchangeClient(http, config))

    private suspend fun Operation.invoke(api: UrlShortenerClient, context: AuthContext): Any =
        when (this) {
            Operation.LIST -> api.list(context)
            Operation.FIND -> api.find(context, 42)
            Operation.CREATE -> api.create(context, LONG_URL)
            Operation.DELETE -> api.delete(context, 42)
            Operation.CLEAR -> api.clear(context)
        }

    private companion object {
        const val LONG_URL = "https://example.test/article?a=b"
        const val SHORT_URL = "https://short.test/abcdef12"
        const val EXCHANGED_TOKEN = "api-access-token"
        val urlJson = """{"id":42,"shortUrl":"$SHORT_URL","longUrl":"$LONG_URL"}"""
        val expectedUrl = UrlResponse(42, SHORT_URL, LONG_URL)
    }
}
