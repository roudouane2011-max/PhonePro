package com.phonepro.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;

/**
 * PHASE 0 - verifies licence tokens signed by DeveloperCenter (RS256).
 *
 * This is what was missing: the old activateProLicense() accepted ANY string
 * longer than 10 characters, and treated the presence of the word "LIFE" as a
 * lifetime licence. Now a licence is only valid when its signature checks out
 * against DeveloperCenter's public key.
 *
 * Expected token payload (claims):
 *   sub            = installation id (INST-PP-...)
 *   sid            = store id (optional, binds the licence to a store)
 *   plan           = TRIAL | PRO_365_DAYS | PRO_LIFETIME
 *   status         = ACTIVE | SUSPENDED | EXPIRED
 *   lk             = last 4 chars of the license key (display only, never the full key)
 *   iat / exp      = issue / expiry
 *   offlineGraceDays (optional, default 14)
 */
@Component
public class LicenseTokenVerifier {

    private static final Logger log = LoggerFactory.getLogger(LicenseTokenVerifier.class);

    private final PublicKey publicKey;   // null when not configured

    public LicenseTokenVerifier(
            @Value("${app.license.devcenter-public-key:}") String publicKeyPem,
            ObjectMapper objectMapper) {
        this.publicKey = parsePublicKey(publicKeyPem);
        if (publicKey == null) {
            log.warn("[LICENSE] app.license.devcenter-public-key is empty -> licence activation " +
                     "will be REJECTED. Set DEVCENTER_PUBLIC_KEY to enable online activation.");
        } else {
            log.info("[LICENSE] DeveloperCenter public key loaded ({} bits).", bitLength(publicKey));
        }
    }

    public boolean isConfigured() {
        return publicKey != null;
    }

    /**
     * Verifies signature, then returns the claims.
     *
     * An EXPIRED token does NOT throw: its signature has already been validated by
     * the parser and the caller needs the expiry date to report "expired" instead of
     * "unregistered". Anything that fails the signature check throws.
     *
     * @throws LicenseException when the token is missing, not configured, tampered with or malformed.
     */
    public LicenseClaims verify(String token) throws LicenseException {
        if (publicKey == null) {
            throw new LicenseException("لم يتم إعداد المفتاح العام لخادم الترخيص على هذا الجهاز.");
        }
        if (token == null || token.isBlank()) {
            throw new LicenseException("رمز الترخيص فارغ.");
        }
        try {
            Claims c = Jwts.parser()
                    .verifyWith(publicKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            return toClaims(c);
        } catch (io.jsonwebtoken.ExpiredJwtException e) {
            // signature verified, only the date is in the past
            return toClaims(e.getClaims());
        } catch (Exception e) {
            log.warn("[LICENSE] Token rejected: {}", e.getMessage());
            throw new LicenseException("رمز الترخيص غير صالح أو تم التلاعب به.");
        }
    }

    private static LicenseClaims toClaims(Claims c) throws LicenseException {
        String installationId = c.getSubject();
        String plan = c.get("plan", String.class);
        if (installationId == null || plan == null) {
            throw new LicenseException("رمز الترخيص لا يحتوي على بيانات كافية.");
        }
        String status = c.get("status", String.class);
        Date exp = c.getExpiration();
        Number grace = c.get("offlineGraceDays", Number.class);

        return new LicenseClaims(
                installationId,
                c.get("sid", String.class),
                plan,
                status != null ? status : "ACTIVE",
                c.get("lk", String.class),
                c.getIssuedAt() != null ? c.getIssuedAt().toInstant() : null,
                exp != null ? exp.toInstant() : null,
                grace != null ? grace.intValue() : 14
        );
    }

    /** Convenience: parse without throwing, used by status endpoints. */
    public LicenseClaims tryVerify(String token) {
        try {
            return verify(token);
        } catch (LicenseException e) {
            return null;
        }
    }

    public static JsonNode readTokenField(JsonNode response, ObjectMapper mapper) {
        return response == null ? null : response.get("licenseToken");
    }

    // ---- helpers --------------------------------------------------------

    private static PublicKey parsePublicKey(String pem) {
        if (pem == null || pem.isBlank()) return null;
        String clean = pem
                .replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replaceAll("\\s", "");
        try {
            byte[] der = Base64.getDecoder().decode(clean.getBytes(StandardCharsets.US_ASCII));
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
        } catch (Exception e) {
            throw new IllegalStateException(
                    "app.license.devcenter-public-key is not a valid RSA public key (base64/PEM). " +
                    "Expected the content of devcenter-public.pem", e);
        }
    }

    private static int bitLength(PublicKey key) {
        if (key instanceof java.security.interfaces.RSAPublicKey rsa) return rsa.getModulus().bitLength();
        return 0;
    }

    public record LicenseClaims(String installationId, String storeId, String plan, String status,
                                String licenseKeyHint, Instant issuedAt, Instant expiresAt,
                                int offlineGraceDays) {

        public boolean isExpired() {
            return expiresAt != null && expiresAt.isBefore(Instant.now());
        }

        public boolean isLifetime() {
            return "PRO_LIFETIME".equalsIgnoreCase(plan) && expiresAt == null;
        }

        public boolean isTrial() {
            return "TRIAL".equalsIgnoreCase(plan);
        }

        public boolean isSuspended() {
            return "SUSPENDED".equalsIgnoreCase(status);
        }

        public long daysRemaining() {
            if (expiresAt == null) return Long.MAX_VALUE;
            long sec = java.time.Duration.between(Instant.now(), expiresAt).getSeconds();
            return sec <= 0 ? 0 : (sec + 86399) / 86400;
        }
    }

    public static class LicenseException extends Exception {
        public LicenseException(String message) {
            super(message);
        }
    }
}
