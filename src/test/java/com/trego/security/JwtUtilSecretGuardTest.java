package com.trego.security;

import com.trego.config.JwtConfig;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtUtilSecretGuardTest {

    private static JwtUtil jwtUtilWithSecret(String secret) {
        JwtConfig config = new JwtConfig();
        ReflectionTestUtils.setField(config, "secret", secret);
        ReflectionTestUtils.setField(config, "expiration", 3_600_000L);
        ReflectionTestUtils.setField(config, "refreshExpiration", 7_200_000L);
        JwtUtil util = new JwtUtil();
        ReflectionTestUtils.setField(util, "jwtConfig", config);
        return util;
    }

    @Test
    void placeholderSecretNeverSignsTokens() {
        JwtUtil util = jwtUtilWithSecret(JwtUtil.PLACEHOLDER_SECRET);
        assertThat(util.isSecretUsable()).isFalse();
        assertThatThrownBy(() -> util.generateToken("alice", "a@x.y", "USER"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void envExamplePlaceholderIsRejected() {
        assertThat(jwtUtilWithSecret("your-super-secret-jwt-key-change-in-production-256-bits-minimum")
                .isSecretUsable()).isFalse();
    }

    @Test
    void placeholderConfiguredServerRejectsEveryTokenWithoutThrowing() {
        JwtUtil util = jwtUtilWithSecret(JwtUtil.PLACEHOLDER_SECRET);
        String forged = jwtUtilWithSecretUnchecked(JwtUtil.PLACEHOLDER_SECRET);
        assertThat(util.isAccessToken(forged)).isFalse();
        assertThat(util.isRefreshToken(forged)).isFalse();
    }

    @Test
    void shortSecretIsRejected() {
        assertThat(jwtUtilWithSecret("too-short").isSecretUsable()).isFalse();
    }

    @Test
    void tokenSignedWithThePublicPlaceholderIsNotAccepted() {
        // An attacker can sign with the placeholder from the repo; a correctly configured server must refuse it.
        String forged = jwtUtilWithSecretUnchecked(JwtUtil.PLACEHOLDER_SECRET);
        JwtUtil server = jwtUtilWithSecret("a-real-secret-that-is-at-least-32-bytes-long!!");
        assertThat(server.isAccessToken(forged)).isFalse();
    }

    @Test
    void realSecretRoundTrips() {
        JwtUtil util = jwtUtilWithSecret("a-real-secret-that-is-at-least-32-bytes-long!!");
        String token = util.generateToken("alice", "a@x.y", "USER");
        assertThat(util.isAccessToken(token)).isTrue();
        assertThat(util.validateToken(token, "alice")).isTrue();
        assertThat(util.validateToken(token, "bob")).isFalse();
    }

    /** Builds a token the way an attacker would, bypassing the guard. */
    private static String jwtUtilWithSecretUnchecked(String secret) {
        javax.crypto.SecretKey key = io.jsonwebtoken.security.Keys.hmacShaKeyFor(
                secret.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return io.jsonwebtoken.Jwts.builder()
                .claim("userId", "alice").claim("tokenType", "access").subject("alice")
                .expiration(new java.util.Date(System.currentTimeMillis() + 60_000))
                .signWith(key).compact();
    }
}
