package com.mikle.mcp.api

import com.mikle.mcp.auth.AuthContext
import com.mikle.mcp.auth.ForbiddenException
import com.mikle.mcp.auth.Scope
import com.mikle.mcp.auth.UnauthorizedException
import com.mikle.mcp.config.AppConfig
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess

class UrlShortenerClient(
    private val httpClient: HttpClient,
    private val config: AppConfig,
    private val tokenExchange: TokenExchangeClient,
) {
    suspend fun list(context: AuthContext): List<UrlResponse> =
        request(context, Scope.READ) {
            httpClient.get(config.backendUrl + "/api/url/my") {
                bearerAuth(it)
            }.expectBody()
        }

    suspend fun find(context: AuthContext, id: Long): UrlResponse =
        request(context, Scope.READ) {
            httpClient.get(config.backendUrl + "/api/url/" + id) {
                bearerAuth(it)
            }.expectBody()
        }

    suspend fun create(context: AuthContext, url: String): UrlResponse =
        request(context, Scope.WRITE) {
            httpClient.post(config.backendUrl + "/api/url") {
                bearerAuth(it)
                contentType(ContentType.Application.Json)
                setBody(UrlRequestPayload(url))
            }.expectBody()
        }

    suspend fun delete(context: AuthContext, id: Long) {
        request(context, Scope.DELETE) {
            httpClient.delete(config.backendUrl + "/api/url/" + id) {
                bearerAuth(it)
            }.expectNoContent()
        }
    }

    suspend fun clear(context: AuthContext) {
        request(context, Scope.DELETE) {
            httpClient.delete(config.backendUrl + "/api/url") {
                bearerAuth(it)
            }.expectNoContent()
        }
    }

    private suspend fun <T> request(
        context: AuthContext,
        scope: String,
        call: suspend (String) -> T,
    ): T {
        if (scope !in context.scopes) {
            throw ForbiddenException("Required scope is missing: " + scope)
        }
        return call(tokenExchange.exchange(context, scope))
    }

    private suspend inline fun <reified T> HttpResponse.expectBody(): T {
        when (status) {
            HttpStatusCode.Unauthorized ->
                throw UnauthorizedException("Backend rejected the API token")
            HttpStatusCode.Forbidden ->
                throw ForbiddenException("Backend denied the requested operation")
        }
        if (!status.isSuccess()) {
            throw IllegalStateException("Backend request failed with status " + status.value)
        }
        return body()
    }

    private suspend fun HttpResponse.expectNoContent() {
        when (status) {
            HttpStatusCode.Unauthorized ->
                throw UnauthorizedException("Backend rejected the API token")
            HttpStatusCode.Forbidden ->
                throw ForbiddenException("Backend denied the requested operation")
        }
        if (!status.isSuccess()) {
            throw IllegalStateException("Backend request failed with status " + status.value)
        }
    }
}
