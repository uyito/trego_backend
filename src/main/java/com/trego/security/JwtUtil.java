package com.trego.security;

import com.trego.config.JwtConfig;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

@Component
public class JwtUtil {
    
    private static final Logger logger = LoggerFactory.getLogger(JwtUtil.class);
    
    /** The placeholder committed in application.yml. Anyone can read it, so it must never sign tokens. */
    static final String PLACEHOLDER_SECRET = "your-secret-key-here-change-in-production";
    private static final int MIN_SECRET_BYTES = 32;

    @Autowired
    private JwtConfig jwtConfig;

    private volatile Boolean secretUsable;

    /**
     * True when JWT_SECRET is set to something other than the public placeholder and is at least
     * 256 bits. When false, Trego tokens are neither issued nor accepted (Firebase tokens still work),
     * so a missing env var can never let someone forge tokens.
     */
    public boolean isSecretUsable() {
        if (secretUsable == null) {
            String secret = jwtConfig.getSecret();
            boolean usable = secret != null
                    && !PLACEHOLDER_SECRET.equals(secret)
                    // .env.example and README ship another public placeholder containing this phrase
                    && !secret.toLowerCase(java.util.Locale.ROOT).contains("change-in-production")
                    && secret.getBytes(StandardCharsets.UTF_8).length >= MIN_SECRET_BYTES;
            if (!usable) {
                logger.error("JWT_SECRET is missing, the placeholder, or shorter than {} bytes: "
                        + "Trego tokens are disabled; Firebase ID tokens still work", MIN_SECRET_BYTES);
            } else {
                logger.info("JWT secret configured");
            }
            secretUsable = usable;
        }
        return secretUsable;
    }

    @jakarta.annotation.PostConstruct
    void checkSecretAtStartup() {
        isSecretUsable();
    }
    
    private SecretKey getSigningKey() {
        if (!isSecretUsable()) {
            throw new IllegalStateException("JWT signing is disabled: JWT_SECRET is not configured");
        }
        byte[] keyBytes = jwtConfig.getSecret().getBytes(StandardCharsets.UTF_8);
        return Keys.hmacShaKeyFor(keyBytes);
    }
    
    public String generateToken(String userId, String email, String role) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", userId);
        claims.put("email", email);
        claims.put("role", role);
        claims.put("tokenType", "access");
        
        return createToken(claims, userId, jwtConfig.getExpiration());
    }
    
    public String generateRefreshToken(String userId) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", userId);
        claims.put("tokenType", "refresh");
        
        return createToken(claims, userId, jwtConfig.getRefreshExpiration());
    }
    
    private String createToken(Map<String, Object> claims, String subject, Long expiration) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + expiration);
        
        return Jwts.builder()
                .setClaims(claims)
                .setSubject(subject)
                .setIssuedAt(now)
                .setExpiration(expiryDate)
                .signWith(getSigningKey())
                .compact();
    }
    
    public String getUserIdFromToken(String token) {
        return getClaimFromToken(token, claims -> claims.get("userId", String.class));
    }
    
    public String getEmailFromToken(String token) {
        return getClaimFromToken(token, claims -> claims.get("email", String.class));
    }
    
    public String getRoleFromToken(String token) {
        return getClaimFromToken(token, claims -> claims.get("role", String.class));
    }
    
    public String getTokenTypeFromToken(String token) {
        return getClaimFromToken(token, claims -> claims.get("tokenType", String.class));
    }
    
    public Date getExpirationDateFromToken(String token) {
        return getClaimFromToken(token, Claims::getExpiration);
    }
    
    public <T> T getClaimFromToken(String token, Function<Claims, T> claimsResolver) {
        final Claims claims = getAllClaimsFromToken(token);
        return claimsResolver.apply(claims);
    }
    
    private Claims getAllClaimsFromToken(String token) {
        try {
            return Jwts.parser()
                    .verifyWith(getSigningKey())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
        } catch (JwtException e) {
            logger.debug("Failed to parse JWT token: {}", e.getMessage());
            throw e;
        }
    }
    
    public Boolean isTokenExpired(String token) {
        try {
            final Date expiration = getExpirationDateFromToken(token);
            return expiration.before(new Date());
        } catch (JwtException e) {
            logger.error("Error checking token expiration: {}", e.getMessage());
            return true;
        }
    }
    
    public Boolean validateToken(String token, String userId) {
        try {
            final String tokenUserId = getUserIdFromToken(token);
            return (tokenUserId.equals(userId) && !isTokenExpired(token));
        } catch (JwtException e) {
            logger.error("Token validation failed: {}", e.getMessage());
            return false;
        }
    }
    
    public Boolean isAccessToken(String token) {
        if (!isSecretUsable()) {
            return false;
        }
        try {
            String tokenType = getTokenTypeFromToken(token);
            return "access".equals(tokenType);
        } catch (JwtException e) {
            logger.debug("Error checking token type: {}", e.getMessage());
            return false;
        }
    }
    
    public Boolean isRefreshToken(String token) {
        if (!isSecretUsable()) {
            return false;
        }
        try {
            String tokenType = getTokenTypeFromToken(token);
            return "refresh".equals(tokenType);
        } catch (JwtException e) {
            logger.debug("Error checking token type: {}", e.getMessage());
            return false;
        }
    }
    
    public Long getTokenExpirationTime() {
        return jwtConfig.getExpiration();
    }
    
    public Long getRefreshTokenExpirationTime() {
        return jwtConfig.getRefreshExpiration();
    }
    
    public String extractTokenFromHeader(String authorizationHeader) {
        if (authorizationHeader != null && authorizationHeader.startsWith("Bearer ")) {
            return authorizationHeader.substring(7);
        }
        return null;
    }
}