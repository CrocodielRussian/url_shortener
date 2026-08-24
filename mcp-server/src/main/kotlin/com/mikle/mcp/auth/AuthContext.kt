package com.mikle.mcp.auth

data class AuthContext(
    val subject: String,
    val scopes: Set<String>,
    val accessToken: String,
)
