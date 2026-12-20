package com.archvizon.security;

import com.archvizon.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class JwtTokenProvider {

    private final AppProperties appProperties;
    private SecretKey key;

    @PostConstruct
    public void init() {
        String jwtSecret = appProperties.getJwt().getSecret();
        if (appProperties.isProduction() && (
            jwtSecret == null
                || jwtSecret.length() < 32
                || jwtSecret.contains("super_secret")
                || jwtSecret.contains("change_in_production")
        )) {
            throw new IllegalStateException(
                "FATAL: JWT_SECRET environment variable must be at least 32 characters and set to a secure value in production."
            );
        }

        byte[] secretBytes = (jwtSecret != null ? jwtSecret : "").getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < 32) {
            byte[] padded = new byte[32];
            System.arraycopy(secretBytes, 0, padded, 0, secretBytes.length);
            for (int i = secretBytes.length; i < 32; i++) {
                padded[i] = (byte) '#';
            }
            secretBytes = padded;
        }
        this.key = Keys.hmacShaKeyFor(secretBytes);
    }

    public String generateToken(String userId, String email, String role, String accountType) {
        return generateToken(userId, email, role, accountType, null, null);
    }

    public String generateToken(
        String userId,
        String email,
        String role,
        String accountType,
        String organizationId,
        String workspaceId
    ) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + appProperties.getJwt().getExpirationMs());

        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", userId);
        claims.put("email", email);
        claims.put("role", role);
        claims.put("accountType", accountType != null ? accountType : "FIRM");
        if (organizationId != null) {
            claims.put("organizationId", organizationId);
        }
        if (workspaceId != null) {
            claims.put("workspaceId", workspaceId);
        }

        return Jwts.builder()
            .claims(claims)
            .subject(userId)
            .issuedAt(now)
            .expiration(expiryDate)
            .signWith(key)
            .compact();
    }

    public Claims getClaimsFromToken(String token) {
        try {
            return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        } catch (JwtException | IllegalArgumentException e) {
            log.debug("Invalid JWT token: {}", e.getMessage());
            return null;
        }
    }

    public String getUserIdFromToken(String token) {
        Claims claims = getClaimsFromToken(token);
        if (claims == null) {
            return null;
        }
        Object userIdObj = claims.get("userId");
        if (userIdObj != null) {
            return userIdObj.toString();
        }
        return claims.getSubject();
    }

    public boolean validateToken(String token) {
        Claims claims = getClaimsFromToken(token);
        if (claims == null) {
            return false;
        }
        Date expiration = claims.getExpiration();
        return expiration != null && expiration.after(new Date());
    }
}
