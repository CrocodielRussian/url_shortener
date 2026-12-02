package com.mikle.mcp.auth

class ScopeChecker {
    fun require(context: AuthContext, requiredScope: String) {
        if (requiredScope !in context.scopes) {
            throw ForbiddenException("Required scope is missing: $requiredScope")
        }
    }
}
