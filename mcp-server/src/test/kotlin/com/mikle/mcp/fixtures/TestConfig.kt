package com.mikle.mcp.fixtures

import com.mikle.mcp.config.AppConfig

internal fun testConfig(
    issuer: String = "https://issuer.test",
    backendUrl: String = "https://backend.test",
) = AppConfig(
    port = 0,
    backendUrl = backendUrl,
    issuer = issuer,
    mcpAudience = "url-shortener-mcp",
    apiAudience = "url-shortener-api",
    mcpResource = "http://localhost/mcp",
    tokenEndpoint = "$issuer/protocol/openid-connect/token",
    keycloakClientId = "test-client",
    keycloakClientSecret = "fixture-secret",
    allowedHosts = listOf("localhost"),
    allowedOrigins = listOf("http://localhost"),
)
