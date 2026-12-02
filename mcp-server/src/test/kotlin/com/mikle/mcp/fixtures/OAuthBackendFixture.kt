package com.mikle.mcp.fixtures

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.ktor.http.Parameters
import io.ktor.http.parseQueryString
import java.math.BigInteger
import java.net.InetSocketAddress
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.time.Instant
import java.util.Base64
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal class OAuthBackendFixture(
    private val exchangeStatus: Int = 200,
    private val backendStatus: Int? = null,
) : AutoCloseable {
    private val oauth = localServer()
    private val backend = localServer()
    val config = testConfig(
        issuer = "http://127.0.0.1:" + oauth.address.port + "/realms/test",
        backendUrl = "http://127.0.0.1:" + backend.address.port,
    )
    val exchanges = ConcurrentLinkedQueue<TokenRequest>()
    val calls = ConcurrentLinkedQueue<BackendRequest>()

    init {
        oauth.createContext("/realms/test/protocol/openid-connect/certs") { request ->
            request.use {
                it.json(
                    200,
                    """{"keys":[{"kty":"RSA","kid":"$KEY_ID","alg":"RS256","use":"sig",
                        "n":"${unsignedBase64(publicKey.modulus)}","e":"${unsignedBase64(publicKey.publicExponent)}"}]}""",
                )
            }
        }
        oauth.createContext("/realms/test/protocol/openid-connect/token") { request ->
            request.use {
                val form = parseQueryString(it.requestBody.readAllBytes().decodeToString())
                exchanges += TokenRequest(it.requestMethod, it.requestHeaders.getFirst("Authorization"), form)
                if (exchangeStatus != 200) {
                    it.json(exchangeStatus, """{"error":"fixture-exchange-error"}""")
                } else {
                    val subject = JWT.decode(form["subject_token"]).subject
                    it.json(200, """{"access_token":"upstream-$subject"}""")
                }
            }
        }
        backend.createContext("/api/url") { request ->
            request.use {
                val call = BackendRequest(
                    it.requestMethod,
                    it.requestURI.path,
                    it.requestHeaders.getFirst("Authorization"),
                    it.requestBody.readAllBytes().decodeToString(),
                )
                calls += call
                handleBackend(it, call)
            }
        }
        oauth.start()
        backend.start()
    }

    fun signedToken(subject: String, scopes: Set<String>, audience: String = config.mcpAudience): String =
        JWT.create()
            .withKeyId(KEY_ID)
            .withSubject(subject)
            .withIssuer(config.issuer)
            .withAudience(audience)
            .withClaim("scope", scopes.joinToString(" "))
            .withExpiresAt(Instant.now().plusSeconds(600))
            .sign(Algorithm.RSA256(publicKey, keyPair.private as RSAPrivateKey))

    private fun handleBackend(request: HttpExchange, call: BackendRequest) {
        if (backendStatus != null) {
            request.json(backendStatus, """{"error":"fixture-backend-error"}""")
            return
        }
        val subject = when (call.authorization) {
            "Bearer upstream-alice" -> "alice"
            "Bearer upstream-bob" -> "bob"
            else -> {
                request.json(401, """{"error":"wrong-api-token"}""")
                return
            }
        }
        val id = if (subject == "alice") 41 else 42
        val entry = """{"id":$id,"shortUrl":"https://short.test/$subject","longUrl":"https://example.test/$subject"}"""
        when (call.method) {
            "GET" -> when (call.path) {
                "/api/url/my" -> request.json(200, "[$entry]")
                "/api/url/$id" -> request.json(200, entry)
                else -> request.json(404, "{}")
            }
            "POST" -> {
                val longUrl = Json.parseToJsonElement(call.body).jsonObject.getValue("url").jsonPrimitive
                request.json(201, """{"id":$id,"shortUrl":"https://short.test/$subject","longUrl":$longUrl}""")
            }
            "DELETE" -> request.sendResponseHeaders(204, -1)
            else -> request.json(405, "{}")
        }
    }

    override fun close() {
        backend.stop(0)
        oauth.stop(0)
    }

    data class TokenRequest(val method: String, val authorization: String?, val form: Parameters)
    data class BackendRequest(val method: String, val path: String, val authorization: String?, val body: String)

    private companion object {
        const val KEY_ID = "mcp-fixture-key"
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val publicKey = keyPair.public as RSAPublicKey

        fun localServer(): HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

        fun unsignedBase64(value: BigInteger): String {
            val bytes = value.toByteArray()
            val unsigned = if (bytes.first() == 0.toByte()) bytes.copyOfRange(1, bytes.size) else bytes
            return Base64.getUrlEncoder().withoutPadding().encodeToString(unsigned)
        }

        fun HttpExchange.json(status: Int, body: String) {
            val bytes = body.encodeToByteArray()
            responseHeaders.set("Content-Type", "application/json")
            sendResponseHeaders(status, bytes.size.toLong())
            responseBody.write(bytes)
        }
    }
}
