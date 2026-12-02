package com.mikle.mcp.auth

import com.auth0.jwk.JwkException
import com.auth0.jwk.JwkProvider
import com.auth0.jwk.JwkProviderBuilder
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.auth0.jwt.exceptions.JWTVerificationException
import com.mikle.mcp.config.AppConfig
import java.net.URI
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.TimeUnit

class JwtValidator(private val config: AppConfig) {
    private val jwkProvider: JwkProvider = JwkProviderBuilder(
        URI.create("${config.issuer}/protocol/openid-connect/certs").toURL(),
    )
        .cached(10, 24, TimeUnit.HOURS)
        .rateLimited(10, 1, TimeUnit.MINUTES)
        .build()

    fun validate(token: String): AuthContext {
        try {
            val decoded = JWT.decode(token)
            val jwk = jwkProvider.get(decoded.keyId)
            val publicKey = jwk.publicKey as? RSAPublicKey
                ?: throw UnauthorizedException("Token signing key is not RSA")

            val verified = JWT.require(Algorithm.RSA256(publicKey, null))
                .withIssuer(config.issuer)
                .withAudience(config.mcpAudience)
                .build()
                .verify(token)

            val subject = verified.subject?.takeIf(String::isNotBlank)
                ?: throw UnauthorizedException("Token subject is missing")
            val scopes = verified.getClaim("scope")
                .asString()
                ?.split(' ')
                ?.filter(String::isNotBlank)
                ?.toSet()
                ?: emptySet()

            return AuthContext(
                subject = subject,
                scopes = scopes,
                accessToken = token,
            )
        } catch (exception: UnauthorizedException) {
            throw exception
        } catch (exception: JWTVerificationException) {
            throw UnauthorizedException("Access token is invalid")
        } catch (exception: JwkException) {
            throw UnauthorizedException("Unable to resolve token signing key")
        } catch (exception: IllegalArgumentException) {
            throw UnauthorizedException("Access token is malformed")
        }
    }
}
