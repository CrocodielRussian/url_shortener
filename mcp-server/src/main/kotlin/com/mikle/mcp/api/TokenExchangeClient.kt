package com.mikle.mcp.api

import com.mikle.mcp.auth.AuthContext
import com.mikle.mcp.auth.UnauthorizedException
import com.mikle.mcp.config.AppConfig
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.forms.submitForm
import io.ktor.http.Parameters
import io.ktor.http.isSuccess

class TokenExchangeClient(
    private val httpClient: HttpClient,
    private val config: AppConfig,
) {
    suspend fun exchange(context: AuthContext, scope: String): String {
        val response = httpClient.submitForm(
            url = config.tokenEndpoint,
            formParameters = Parameters.build {
                append("grant_type", "urn:ietf:params:oauth:grant-type:token-exchange")
                append("client_id", config.keycloakClientId)
                append("client_secret", config.keycloakClientSecret)
                append("subject_token", context.accessToken)
                append("subject_token_type", "urn:ietf:params:oauth:token-type:access_token")
                append("requested_token_type", "urn:ietf:params:oauth:token-type:access_token")
                append("audience", config.apiAudience)
                append("scope", scope)
            },
        )

        if (!response.status.isSuccess()) {
            throw UnauthorizedException("Keycloak token exchange failed")
        }

        return response.body<TokenExchangeResponse>().access_token
            .takeIf(String::isNotBlank)
            ?: throw UnauthorizedException("Keycloak returned an empty API token")
    }
}
