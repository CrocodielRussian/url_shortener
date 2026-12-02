package com.mikle.integration;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class JwtSecurityIT extends UrlIntegrationSupport {
    private static final String AUDIENCE = "fixture-url-api";
    private static final String KEY_ID = "jwt-test-key";
    private static final String JWKS_PATH = "/realms/test/protocol/openid-connect/certs";
    private static final RSAKey TRUSTED = newKey();
    private static final RSAKey UNTRUSTED = newKey();
    private static final AtomicInteger JWKS_REQUESTS = new AtomicInteger();
    private static final HttpServer JWKS = startJwks();
    private static final String ISSUER = "http://127.0.0.1:" + JWKS.getAddress().getPort() + "/realms/test";

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> ISSUER
                + "/protocol/openid-connect/certs");
        registry.add("app.oauth.api-audience", () -> AUDIENCE);
    }

    @AfterAll
    static void stopJwks() {
        JWKS.stop(0);
    }

    @Test
    void validatesAnRsaBearerFromTheJwksAndConvertsItsScopes() throws Exception {
        String valid = bearer(ISSUER, AUDIENCE, TRUSTED, Instant.now().plusSeconds(600), WRITE + " " + READ);
        String withoutRead = bearer(ISSUER, AUDIENCE, TRUSTED, Instant.now().plusSeconds(600), WRITE);

        mvc.perform(get(API + "/my").header(HttpHeaders.AUTHORIZATION, valid))
                .andExpect(status().isOk());
        assertThat(users.findByKeycloakSubject("signed-subject")).isPresent();
        assertThat(JWKS_REQUESTS.get()).isPositive();
        mvc.perform(get(API + "/my").header(HttpHeaders.AUTHORIZATION, withoutRead))
                .andExpect(status().isForbidden());
    }

    enum Rejection {
        ISSUER, AUDIENCE, SIGNATURE, EXPIRY
    }

    @ParameterizedTest
    @EnumSource(Rejection.class)
    void rejectsAnInvalidSignedBearer(Rejection cause) throws Exception {
        Instant now = Instant.now();
        String invalid = bearer(
                cause == Rejection.ISSUER ? ISSUER + "/other" : ISSUER,
                cause == Rejection.AUDIENCE ? "different-api" : AUDIENCE,
                cause == Rejection.SIGNATURE ? UNTRUSTED : TRUSTED,
                cause == Rejection.EXPIRY ? now.minusSeconds(180) : now.plusSeconds(600),
                READ
        );

        mvc.perform(get(API + "/my").header(HttpHeaders.AUTHORIZATION, invalid))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("Bearer")));
        assertThat(users.findByKeycloakSubject("signed-subject")).isEmpty();
    }

    private static String bearer(String issuer, String audience, RSAKey signer, Instant expiry, String scopes)
            throws JOSEException {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("signed-subject")
                .issuer(issuer)
                .audience(audience)
                .issueTime(Date.from(Instant.now().minusSeconds(300)))
                .expirationTime(Date.from(expiry))
                .claim("preferred_username", "signed-user")
                .claim("scope", scopes)
                .build();
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).type(JOSEObjectType.JWT).keyID(KEY_ID).build(),
                claims
        );
        jwt.sign(new RSASSASigner(signer));
        return "Bearer " + jwt.serialize();
    }

    private static RSAKey newKey() {
        try {
            return new RSAKeyGenerator(2048).keyID(KEY_ID).generate();
        } catch (JOSEException exception) {
            throw new IllegalStateException("Could not generate an RSA key for the JWT fixture", exception);
        }
    }

    private static HttpServer startJwks() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            byte[] body = new JWKSet(TRUSTED.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            server.createContext(JWKS_PATH, exchange -> {
                try (exchange) {
                    JWKS_REQUESTS.incrementAndGet();
                    exchange.getResponseHeaders().set(HttpHeaders.CONTENT_TYPE, "application/json");
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                }
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException("Could not start the local JWKS fixture", exception);
        }
    }
}
