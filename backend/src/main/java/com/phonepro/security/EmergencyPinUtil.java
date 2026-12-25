package com.phonepro.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * PHASE 0 - emergency offline PIN, hardened.
 *
 * REMOVED:  private static final String UNIVERSAL_MASTER_OVERRIDE = "948217";
 *           That constant let anyone reset ANY account's password with the same
 *           6 digits, and it was also returned on every internal error.
 *
 * NOW: the PIN is HMAC(identifier + date, secret) where the secret comes from
 *      the environment (app.security.emergency-pin-salt) and is different on
 *      every installation. There is no universal value and no error fallback.
 */
@Component
public class EmergencyPinUtil {

    private final String salt;

    public EmergencyPinUtil(@Value("${app.security.emergency-pin-salt:}") String salt) {
        if (salt == null || salt.length() < 16) {
            throw new IllegalStateException(
                    "app.security.emergency-pin-salt (env EMERGENCY_PIN_SALT) must be set to at least 16 " +
                    "random characters. Generate one with: openssl rand -base64 24");
        }
        this.salt = salt;
    }

    public String generatePin(String identifier, String dateStr) {
        if (identifier == null) identifier = "";
        String input = identifier.trim().toUpperCase() + ":" + dateStr + ":" + salt;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
            int num = ((hash[0] & 0xFF) << 24) | ((hash[1] & 0xFF) << 16) | ((hash[2] & 0xFF) << 8) | (hash[3] & 0xFF);
            int pin = (Math.abs(num) % 900000) + 100000;
            return String.format("%06d", pin);
        } catch (Exception e) {
            // never fall back to a fixed value
            throw new IllegalStateException("Emergency PIN generation failed", e);
        }
    }

    /** Accepts today's PIN, and yesterday's to absorb midnight / time-zone drift. */
    public boolean verifyPin(String identifier, String enteredPin) {
        if (enteredPin == null || enteredPin.isBlank()) return false;
        String trimmed = enteredPin.trim();
        if (!trimmed.matches("\\d{6}")) return false;

        String today = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        if (constantTimeEquals(trimmed, generatePin(identifier, today))) return true;

        String yesterday = LocalDate.now().minusDays(1).format(DateTimeFormatter.BASIC_ISO_DATE);
        return constantTimeEquals(trimmed, generatePin(identifier, yesterday));
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8),
                b.getBytes(StandardCharsets.UTF_8));
    }
}
