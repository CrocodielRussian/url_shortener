package com.mikle.mcp.config

data class AppConfig(
    val port: Int,
    val backendUrl: String,
    val issuer: String,
    val mcpAudience: String,
    val apiAudience: String,
    val mcpResource: String,
    val tokenEndpoint: String,
    val keycloakClientId: String,
    val keycloakClientSecret: String,
    val allowedHosts: List<String>,
    val allowedOrigins: List<String>,
) {
    companion object {
        fun fromEnv(): AppConfig {
            val issuer = env(
                "OAUTH_ISSUER",
                "http://localhost:8081/realms/url-shortener",
            ).trimEnd('/')

            return AppConfig(
                port = env("PORT", "3000").toInt(),
                backendUrl = env("BACKEND_URL", "http://localhost:8080").trimEnd('/'),
                issuer = issuer,
                mcpAudience = env("OAUTH_MCP_AUDIENCE", "url-shortener-mcp"),
                apiAudience = env("OAUTH_API_AUDIENCE", "url-shortener-api"),
                mcpResource = env("MCP_RESOURCE", "http://localhost:3000/mcp"),
                tokenEndpoint = env(
                    "OAUTH_TOKEN_ENDPOINT",
                    "$issuer/protocol/openid-connect/token",
                ),
                keycloakClientId = env("KEYCLOAK_CLIENT_ID", "url-shortener-mcp"),
                keycloakClientSecret = requiredEnv("KEYCLOAK_CLIENT_SECRET"),
                allowedHosts = csvEnv(
                    "MCP_ALLOWED_HOSTS",
                    "localhost,127.0.0.1,[::1]",
                ),
                allowedOrigins = csvEnv(
                    "MCP_ALLOWED_ORIGINS",
                    "http://localhost:6274,http://localhost:6277",
                ),
            )
        }

        private fun env(name: String, default: String): String =
            System.getenv(name)?.takeIf { it.isNotBlank() } ?: default

        private fun requiredEnv(name: String): String =
            System.getenv(name)?.takeIf { it.isNotBlank() }
                ?: error("$name must be configured")

        private fun csvEnv(name: String, default: String): List<String> =
            env(name, default)
                .split(',')
                .map(String::trim)
                .filter(String::isNotEmpty)
    }
}
