package com.mikle.mcp.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BearerTokenTest {

    @Test
    fun extractsBearerToken() {
        assertEquals(
            "token-value",
            extractBearerToken("Bearer token-value"),
        )
    }

    @Test
    fun rejectsMissingHeader() {
        assertFailsWith<UnauthorizedException> {
            extractBearerToken(null)
        }
    }

    @Test
    fun rejectsWrongAuthorizationScheme() {
        assertFailsWith<UnauthorizedException> {
            extractBearerToken("Basic credentials")
        }
    }
}
