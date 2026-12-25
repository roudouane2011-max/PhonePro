package com.phonepro.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PasswordResetCodeTest {

    // No Spring context: mailSender stays null, so codes are only logged,
    // exactly like an install without SMTP configuration.
    private EmailVerificationService service() {
        return new EmailVerificationService();
    }

    @Test
    void resetCodeVerifiesExactlyOnce() {
        EmailVerificationService s = service();
        String code = s.generateAndSendResetCode("owner@example.com", "Owner");
        assertTrue(s.verifyResetCode("owner@example.com", code));
        assertFalse(s.verifyResetCode("owner@example.com", code), "reset code must be single-use");
    }

    @Test
    void wrongResetCodeIsRejected() {
        EmailVerificationService s = service();
        String code = s.generateAndSendResetCode("owner@example.com", "Owner");
        String wrong = code.equals("000000") ? "000001" : "000000";
        assertFalse(s.verifyResetCode("owner@example.com", wrong));
        assertTrue(s.verifyResetCode("owner@example.com", code), "a wrong attempt must not consume the code");
    }

    @Test
    void resetAndRegistrationCodesLiveInSeparateMaps() {
        EmailVerificationService s = service();
        String regCode = s.generateAndSendCode("owner@example.com", "Owner", "Store");
        assertFalse(s.verifyResetCode("owner@example.com", regCode),
                "a registration code must never work as a reset code");

        EmailVerificationService s2 = service();
        String resetCode = s2.generateAndSendResetCode("owner@example.com", "Owner");
        assertFalse(s2.verifyCode("owner@example.com", resetCode),
                "a reset code must never work as a registration code");
    }

    @Test
    void resendWithinCooldownReturnsTheSameCode() {
        EmailVerificationService s = service();
        String first = s.generateAndSendResetCode("owner@example.com", "Owner");
        String second = s.generateAndSendResetCode("owner@example.com", "Owner");
        assertEquals(first, second, "re-requesting within 60s must not invalidate the emailed code");
    }

    @Test
    void invalidateResetCodeBlocksVerification() {
        EmailVerificationService s = service();
        String code = s.generateAndSendResetCode("owner@example.com", "Owner");
        s.invalidateResetCode("owner@example.com");
        assertFalse(s.verifyResetCode("owner@example.com", code));
    }

    @Test
    void emailIsNormalizedForResetCodes() {
        EmailVerificationService s = service();
        String code = s.generateAndSendResetCode("Owner@Example.COM", "Owner");
        assertTrue(s.verifyResetCode("owner@example.com", code));
    }
}
