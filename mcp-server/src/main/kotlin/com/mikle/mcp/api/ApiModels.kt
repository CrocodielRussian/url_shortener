package com.mikle.mcp.api

import kotlinx.serialization.Serializable

@Serializable
data class UrlRequestPayload(val url: String)

@Serializable
data class UrlResponse(
    val id: Long,
    val shortUrl: String,
    val longUrl: String,
)

@Serializable
data class TokenExchangeResponse(
    val access_token: String,
    val token_type: String = "Bearer",
    val expires_in: Long? = null,
    val scope: String? = null,
)
