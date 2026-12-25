package com.phonepro.controller;

import com.phonepro.domain.model.AuditLog;
import com.phonepro.domain.model.User;
import com.phonepro.domain.repository.AuditLogRepository;
import com.phonepro.domain.repository.UserRepository;
import com.phonepro.security.EmergencyPinUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * PHASE 0 - offline emergency password reset, hardened.
 *
 * Changes:
 *   - requires a per-installation PIN (no universal 948217, no error fallback)
 *   - max 5 attempts per identifier per hour
 *   - every attempt is written to audit_logs (success and failure)
 *   - does not reveal whether the identifier exists
 *   - the support phone number is no longer printed in error messages
 */
@RestController
@RequestMapping("/api/v1/auth")
public class EmergencyResetController {

    private static final Logger log = LoggerFactory.getLogger(EmergencyResetController.class);
    private static final int MAX_ATTEMPTS = 5;
    private static final Duration WINDOW = Duration.ofHours(1);

    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmergencyPinUtil pinUtil;

    private final Map<String, Attempt> attempts = new ConcurrentHashMap<>();

    public EmergencyResetController(UserRepository userRepository,
                                    AuditLogRepository auditLogRepository,
                                    PasswordEncoder passwordEncoder,
                                    EmergencyPinUtil pinUtil) {
        this.userRepository = userRepository;
        this.auditLogRepository = auditLogRepository;
        this.passwordEncoder = passwordEncoder;
        this.pinUtil = pinUtil;
    }

    private record Attempt(int count, Instant first) {
        boolean blocked() {
            return count >= MAX_ATTEMPTS && Duration.between(first, Instant.now()).compareTo(WINDOW) < 0;
        }
    }

    @PostMapping("/emergency-reset")
    public ResponseEntity<?> resetPassword(@RequestBody Map<String, String> body, HttpServletRequest request) {
        String identifier = firstNonBlank(body.get("identifier"), body.get("phone"), body.get("username"));
        String pin = body.get("pin");
        String newPassword = body.get("newPassword");

        if (identifier == null || pin == null || newPassword == null
                || pin.isBlank() || newPassword.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "جميع الحقول مطلوبة"));
        }
        if (newPassword.trim().length() < 6) {
            return ResponseEntity.badRequest().body(Map.of("success", false,
                    "message", "كلمة المرور الجديدة قصيرة جداً (6 أحرف على الأقل)."));
        }

        Attempt attempt = attempts.get(identifier);
        if (attempt != null && attempt.blocked()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("success", false,
                    "message", "تم تجاوز عدد المحاولات. يرجى المحاولة بعد ساعة."));
        }

        if (!pinUtil.verifyPin(identifier, pin)) {
            registerAttempt(identifier);
            audit(null, identifier, false, request);
            // identical answer for "wrong PIN" and "unknown user"
            return ResponseEntity.badRequest().body(Map.of("success", false,
                    "message", "كود الطوارئ غير صحيح لهذا المعرف أو لتاريخ اليوم."));
        }

        User user = userRepository.findByUsername(identifier.trim())
                .or(() -> userRepository.findByPhone(identifier.trim()))
                .orElse(null);

        if (user == null) {
            registerAttempt(identifier);
            audit(null, identifier, false, request);
            return ResponseEntity.badRequest().body(Map.of("success", false,
                    "message", "كود الطوارئ غير صحيح لهذا المعرف أو لتاريخ اليوم."));
        }

        user.setPasswordHash(passwordEncoder.encode(newPassword.trim()));
        user.setActive(true);
        userRepository.save(user);

        attempts.remove(identifier);
        audit(user, identifier, true, request);
        log.warn("[EMERGENCY] Password reset used for user {} from {}", user.getUsername(), request.getRemoteAddr());

        return ResponseEntity.ok(Map.of("success", true,
                "message", "تم تجديد كلمة المرور بنجاح بواسطة كود الطوارئ. يمكنك الآن تسجيل الدخول."));
    }

    private void registerAttempt(String identifier) {
        attempts.compute(identifier, (k, v) -> {
            if (v == null || Duration.between(v.first(), Instant.now()).compareTo(WINDOW) >= 0) {
                return new Attempt(1, Instant.now());
            }
            return new Attempt(v.count() + 1, v.first());
        });
    }

    private void audit(User user, String identifier, boolean success, HttpServletRequest request) {
        try {
            auditLogRepository.save(AuditLog.builder()
                    .storeId(user != null ? user.getStoreId() : null)
                    .userId(user != null ? user.getId() : null)
                    .action(success ? "EMERGENCY_RESET_OK" : "EMERGENCY_RESET_FAIL")
                    .entityType("USER")
                    .entityId(user != null ? user.getId().toString() : identifier)
                    .details("Offline emergency PIN reset attempt for identifier: " + identifier)
                    .ipAddress(request.getRemoteAddr())
                    .build());
        } catch (Exception e) {
            log.warn("[EMERGENCY] Could not write audit log: {}", e.getMessage());
        }
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v;
        }
        return null;
    }
}
