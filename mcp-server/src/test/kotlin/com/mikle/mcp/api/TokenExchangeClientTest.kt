package com.mikle.mcp.api

import com.mikle.mcp.auth.AuthContext
import com.mikle.mcp.auth.Scope
import com.mikle.mcp.auth.UnauthorizedException
import com.mikle.mcp.fixtures.testConfig
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.parseQueryString
import io.ktor.serialization.JsonConvertException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class TokenExchangeClientTest {
    private val config = testConfig()
    private val auth = AuthContext("user-1", setOf(Scope.READ), "input+token=value")

    @Test
    fun exchangesTheInputTokenUsingAFormWithoutAnAuthorizationHeader(): Unit = runBlocking {
        val engine = MockEngine { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals(config.tokenEndpoint, request.url.toString())
            assertNull(request.headers[HttpHeaders.Authorization])
            assertEquals(ContentType.Application.FormUrlEncoded, request.body.contentType?.withoutParameters())
            val fields = parseQueryString(request.bodyText()).entries().associate { it.key to it.value }
            assertEquals(
                mapOf(
                    "grant_type" to listOf("urn:ietf:params:oauth:grant-type:token-exchange"),
                    "client_id" to listOf(config.keycloakClientId),
                    "client_secret" to listOf(config.keycloakClientSecret),
                    "subject_token" to listOf(auth.accessToken),
                    "subject_token_type" to listOf("urn:ietf:params:oauth:token-type:access_token"),
                    "requested_token_type" to listOf("urn:ietf:params:oauth:token-type:access_token"),
                    "audience" to listOf(config.apiAudience),
                    "scope" to listOf(Scope.READ),
                ),
                fields,
            )
            respond("""{"access_token":"new-api-token","additional_field":true}""", headers = jsonHeaders)
        }

        mockHttp(engine).use { http ->
            assertEquals("new-api-token", TokenExchangeClient(http, config).exchange(auth, Scope.READ))
        }
        assertEquals(1, engine.requestHistory.size)
    }

    @ParameterizedTest
    @ValueSource(ints = [400, 401, 403, 502])
    fun rejectsUnsuccessfulExchange(status: Int): Unit = runBlocking {
        val engine = MockEngine { respond("upstream error", HttpStatusCode.fromValue(status)) }

        mockHttp(engine).use { http ->
            assertFailsWith<UnauthorizedException> {
                TokenExchangeClient(http, config).exchange(auth, Scope.READ)
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "   "])
    fun rejectsBlankAccessToken(value: String): Unit = runBlocking {
        val engine = MockEngine { respond("""{"access_token":"$value"}""", headers = jsonHeaders) }

        mockHttp(engine).use { http ->
            assertFailsWith<UnauthorizedException> {
                TokenExchangeClient(http, config).exchange(auth, Scope.READ)
            }
        }
    }

    @Test
    fun rejectsMalformedExchangeJson(): Unit = runBlocking {
        val engine = MockEngine { respond("{", headers = jsonHeaders) }

        mockHttp(engine).use { http ->
            assertFailsWith<JsonConvertException> {
                TokenExchangeClient(http, config).exchange(auth, Scope.READ)
            }
        }
    }
}
