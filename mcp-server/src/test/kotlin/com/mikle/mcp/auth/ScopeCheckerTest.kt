package com.mikle.mcp.auth

import kotlin.test.Test
import kotlin.test.assertFailsWith

class ScopeCheckerTest {

    @Test
    fun acceptsGrantedScope() {
        ScopeChecker().require(
            AuthContext(
                subject = "user-1",
                scopes = setOf(Scope.READ),
                accessToken = "token",
            ),
            Scope.READ,
        )
    }

    @Test
    fun rejectsMissingScope() {
        assertFailsWith<ForbiddenException> {
            ScopeChecker().require(
                AuthContext(
                    subject = "user-1",
                    scopes = emptySet(),
                    accessToken = "token",
                ),
                Scope.DELETE,
            )
        }
    }
}
