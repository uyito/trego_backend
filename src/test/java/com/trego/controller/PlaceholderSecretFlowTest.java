package com.trego.controller;

import com.google.firebase.auth.FirebaseAuth;
import com.trego.config.JwtConfig;
import com.trego.config.SecurityConfig;
import com.trego.model.User;
import com.trego.security.FirebaseAuthenticationFilter;
import com.trego.security.JwtAuthenticationEntryPoint;
import com.trego.security.JwtUtil;
import com.trego.service.AuthService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A server left on the committed placeholder secret must not accept a token an attacker
 * signed with that same public placeholder. Real JwtUtil, real filter, real security config.
 */
@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, FirebaseAuthenticationFilter.class, JwtAuthenticationEntryPoint.class,
        JwtUtil.class, JwtConfig.class})
@TestPropertySource(properties = {
        "cors.allowed-origins=http://localhost:3000",
        "jwt.secret=your-secret-key-here-change-in-production",
        "jwt.expiration=3600000",
        "jwt.refresh-expiration=7200000"})
class PlaceholderSecretFlowTest {

    @Autowired MockMvc mvc;
    @MockBean AuthService authService;
    @MockBean FirebaseAuth firebaseAuth;

    @Test
    void tokenForgedWithThePlaceholderIsRejected() throws Exception {
        User victim = new User();
        victim.setId("victim");
        victim.setActive(true);
        when(authService.findUserById("victim")).thenReturn(Optional.of(victim));
        when(firebaseAuth.verifyIdToken(anyString())).thenThrow(new IllegalArgumentException("not a Firebase token"));

        String forged = Jwts.builder()
                .claim("userId", "victim").claim("tokenType", "access").subject("victim")
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor("your-secret-key-here-change-in-production".getBytes(StandardCharsets.UTF_8)))
                .compact();

        mvc.perform(get("/auth/me").header("Authorization", "Bearer " + forged))
                .andExpect(status().isUnauthorized());
        verify(authService, never()).getCurrentUser(anyString());
    }
}
