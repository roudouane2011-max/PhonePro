package com.phonepro.config;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * PHASE 0 - refuse to start with the old public secrets.
 *
 * The previous application.yml shipped real default values inside the JAR:
 *   DB password        quincaillerie_app_2026
 *   JWT secret         cGhvbmVwcm8tZGV2LXNlY3JldC1rZXktZm9yL...
 *   AES master key     PhoneProSecureKey2026AlgeriaGCM32
 * Anyone holding a copy of the application could sign valid tokens and decrypt
 * every passcode / ID card stored in the database.
 */
@Component
public class StartupGuard {

    private static final Logger log = LoggerFactory.getLogger(StartupGuard.class);

    @Value("${spring.datasource.url:}")
    private String datasourceUrl;

    @Value("${app.jwt.secret:}")
    private String jwtSecret;

    @Value("${app.security.encryption-key:}")
    private String encryptionKey;

    @Value("${app.license.devcenter-public-key:}")
    private String devCenterPublicKey;

    @PostConstruct
    public void verify() {
        Map<String, String> problems = new LinkedHashMap<>();

        if (isBlank(jwtSecret) || jwtSecret.length() < 32) {
            problems.put("JWT_SECRET",
                    "must be set to at least 32 random characters (openssl rand -base64 48)");
        } else if (jwtSecret.startsWith("cGhvbmVwcm8tZGV2LXNlY3JldC1rZXktZm9yL")) {
            problems.put("JWT_SECRET",
                    "is still the old public default value shipped in the previous release. Rotate it.");
        }

        if (isBlank(encryptionKey) || encryptionKey.length() < 32) {
            problems.put("DATA_ENCRYPTION_KEY",
                    "must be set to at least 32 characters");
        } else if ("PhoneProSecureKey2026AlgeriaGCM32".equals(encryptionKey)) {
            // Not fatal on purpose: this key encrypts existing passcodes / ID cards.
            // Rotating it without a re-encryption migration would destroy that data.
            log.warn("[GUARD] DATA_ENCRYPTION_KEY is the old public default. Existing encrypted data "
                   + "stays readable, but anyone with the source can decrypt it. Plan the "
                   + "re-encryption migration (PHASE 1) before selling new licences.");
        }

        if (datasourceUrl != null && datasourceUrl.startsWith("jdbc:sqlite:")) {
            log.info("[GUARD] Database: SQLite ({})", datasourceUrl);
        }

        if (isBlank(devCenterPublicKey)) {
            log.warn("[GUARD] DEVCENTER_PUBLIC_KEY is empty: licence activation will be rejected. " +
                     "Set it before shipping.");
        }

        if (problems.isEmpty()) {
            log.info("[GUARD] Startup secrets look good.");
            return;
        }

        StringBuilder message = new StringBuilder("\n\n=========== PhonePro refused to start ===========\n");
        problems.forEach((key, why) -> message.append("  - ").append(key).append(": ").append(why).append('\n'));
        message.append("\nFix the environment variables above, then start the application again.\n");
        message.append("================================================\n");

        throw new IllegalStateException(message.toString());
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
