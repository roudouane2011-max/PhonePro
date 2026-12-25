package com.phonepro.security;

import com.phonepro.domain.model.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * Issues and verifies real, signed JWTs (HS256).
 *
 * PHASE 0 - replaces the previous fake token: "JWT-PHONEPRO-" + UUID.randomUUID()
 *
 * The signing secret comes from app.jwt.secret (environment variable JWT_SECRET).
 * There is NO default value on purpose: if the secret is missing the application
 * refuses to start instead of silently running with a public key.
 */
@Service
public class JwtService {

    public static final String CLAIM_STORE = "sid";
    public static final String CLAIM_NAME = "name";
    public static final String CLAIM_ROLE = "role";
    public static final String CLAIM_TYPE = "typ";

    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    public static final String ROLE_OWNER = "OWNER";
    public static final String ROLE_TECHNICIAN = "TECHNICIAN";

    private final SecretKey key;
    private final String issuer;
    private final long accessTtlMs;
    private final long refreshTtlMs;

    public JwtService(
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.issuer:phonepro}") String issuer,
            @Value("${app.jwt.access-token-expiry-ms:900000}") long accessTtlMs,
            @Value("${app.jwt.refresh-token-expiry-ms:604800000}") long refreshTtlMs) {

        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(
                    "app.jwt.secret (env JWT_SECRET) must be at least 32 bytes of random data. " +
                    "Generate one with: openssl rand -base64 48");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.issuer = issuer;
        this.accessTtlMs = accessTtlMs;
        this.refreshTtlMs = refreshTtlMs;
    }

    public long getAccessTtlSeconds() {
        return accessTtlMs / 1000;
    }

    public String issueAccess(User user) {
        return build(user, TYPE_ACCESS, accessTtlMs);
    }

    public String issueRefresh(User user) {
        return build(user, TYPE_REFRESH, refreshTtlMs);
    }

    private String build(User user, String type, long ttlMs) {
        Instant now = Instant.now();
        var builder = Jwts.builder()
                .subject(user.getId().toString())
                .issuer(issuer)
                .claim(CLAIM_NAME, user.getUsername())
                .claim(CLAIM_ROLE, roleOf(user))
                .claim(CLAIM_TYPE, type)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusMillis(ttlMs)));

        if (user.getStoreId() != null) {
            builder.claim(CLAIM_STORE, user.getStoreId().toString());
        }
        return builder.signWith(key).compact();
    }

    public static String roleOf(User user) {
        return user.isTechnician() ? ROLE_TECHNICIAN : ROLE_OWNER;
    }

    /**
     * @throws JwtException if the signature is invalid, the token is expired or malformed.
     */
    public TokenData parse(String token) {
        Claims c = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(issuer)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        String store = c.get(CLAIM_STORE, String.class);
        return new TokenData(
                UUID.fromString(c.getSubject()),
                store != null ? UUID.fromString(store) : null,
                c.get(CLAIM_NAME, String.class),
                c.get(CLAIM_ROLE, String.class),
                c.get(CLAIM_TYPE, String.class),
                c.getExpiration().toInstant()
        );
    }

    public record TokenData(UUID userId, UUID storeId, String username,
                            String role, String type, Instant expiresAt) {
    }
}
