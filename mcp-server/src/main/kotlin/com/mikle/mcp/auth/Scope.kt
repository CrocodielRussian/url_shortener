package com.mikle.mcp.auth

object Scope {
    const val READ = "url:read"
    const val WRITE = "url:write"
    const val DELETE = "url:delete"

    val all: Set<String> = setOf(READ, WRITE, DELETE)
}
