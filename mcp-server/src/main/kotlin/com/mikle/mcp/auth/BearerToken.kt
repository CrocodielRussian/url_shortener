package com.mikle.mcp.auth

fun extractBearerToken(authorization: String?): String {
    if (authorization == null) {
        throw UnauthorizedException("Authorization header is missing")
    }

    val parts = authorization.trim().split(Regex("\\s+"), limit = 2)
    if (parts.size != 2 || !parts[0].equals("Bearer", ignoreCase = true)) {
        throw UnauthorizedException("Authorization must use the Bearer scheme")
    }

    return parts[1].takeIf(String::isNotBlank)
        ?: throw UnauthorizedException("Bearer token is empty")
}
