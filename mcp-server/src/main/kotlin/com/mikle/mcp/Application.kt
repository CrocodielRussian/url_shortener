package com.mikle.mcp

import com.mikle.mcp.api.TokenExchangeClient
import com.mikle.mcp.api.UrlShortenerClient
import com.mikle.mcp.api.createHttpClient
import com.mikle.mcp.auth.JwtValidator
import com.mikle.mcp.auth.UnauthorizedException
import com.mikle.mcp.auth.extractBearerToken
import com.mikle.mcp.config.AppConfig
import com.mikle.mcp.tools.createMcpServer
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.netty.EngineMain
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.plugins.statuspages.exception
import io.ktor.server.request.header
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.modelcontextprotocol.kotlin.sdk.server.mcpStatelessStreamableHttp
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class ProtectedResourceMetadata(
    val resource: String,
    val authorization_servers: List<String>,
    val scopes_supported: List<String>,
    val bearer_methods_supported: List<String>,
)

fun main(args: Array<String>) {
    EngineMain.main(args)
}

fun Application.module() {
    configureModule(AppConfig.fromEnv())
}

internal fun Application.configureModule(config: AppConfig) {
    val httpClient = createHttpClient()
    val jwtValidator = JwtValidator(config)
    val tokenExchange = TokenExchangeClient(httpClient, config)
    val backend = UrlShortenerClient(httpClient, config, tokenExchange)
    val json = Json { explicitNulls = false }

    install(StatusPages) {
        exception<UnauthorizedException> { call, exception ->
            call.response.header(
                HttpHeaders.WWWAuthenticate,
                "Bearer resource=\"" + config.mcpResource + "\", " +
                    "authorization_uri=\"" + config.issuer + "\"",
            )
            call.respond(HttpStatusCode.Unauthorized, mapOf("error" to exception.message))
        }
        exception<Throwable> { call, _ ->
            call.respond(
                HttpStatusCode.InternalServerError,
                mapOf("error" to "Internal server error"),
            )
        }
    }

    install(CORS) {
        allowHost("localhost", schemes = listOf("http", "https"))
        allowHost("127.0.0.1", schemes = listOf("http", "https"))
        config.allowedOrigins
            .mapNotNull { origin -> runCatching { java.net.URI.create(origin) }.getOrNull() }
            .forEach { origin ->
                origin.host?.let { allowHost(it, schemes = listOf(origin.scheme)) }
            }
        allowHeader(HttpHeaders.Authorization)
        allowHeader("Mcp-Session-Id")
        allowHeader("Mcp-Protocol-Version")
        exposeHeader("Mcp-Session-Id")
        exposeHeader("Mcp-Protocol-Version")
    }

    routing {
        get("/health/live") {
            call.respond(mapOf("status" to "UP"))
        }
        get("/health/ready") {
            call.respond(mapOf("status" to "UP"))
        }
        get("/.well-known/oauth-protected-resource") {
            call.respondText(
                json.encodeToString(metadata(config)),
                ContentType.Application.Json,
            )
        }
        get("/.well-known/oauth-protected-resource/mcp") {
            call.respondText(
                json.encodeToString(metadata(config)),
                ContentType.Application.Json,
            )
        }
    }

    mcpStatelessStreamableHttp(
        path = "/mcp",
        allowedHosts = config.allowedHosts,
        allowedOrigins = config.allowedOrigins,
    ) {
        val token = extractBearerToken(call.request.header(HttpHeaders.Authorization))
        val auth = jwtValidator.validate(token)
        createMcpServer(auth, backend)
    }
}

private fun metadata(config: AppConfig): ProtectedResourceMetadata =
    ProtectedResourceMetadata(
        resource = config.mcpResource,
        authorization_servers = listOf(config.issuer),
        scopes_supported = listOf("url:read", "url:write", "url:delete"),
        bearer_methods_supported = listOf("header"),
    )
