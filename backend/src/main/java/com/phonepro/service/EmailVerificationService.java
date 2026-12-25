package com.phonepro.service;

import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
public class EmailVerificationService {

    @Autowired(required = false)
    private JavaMailSender mailSender;

    @Value("${spring.mail.username:}")
    private String mailFrom;

    // Central mail transport (owner decision 2026-11-15): when
    // PHONEPRO_MAIL_TRANSPORT=devcenter, outgoing mail is relayed through the
    // DeveloperCenter instead of a per-install SMTP account, so shipped
    // installs need no mail configuration of their own.
    // Contract: POST {DEVCENTER_URL}/api/v1/mail/send with JSON
    // {product, to, subject, html} and header
    // Authorization: Bearer ${DEVCENTER_MAIL_TOKEN}. Any relay failure falls
    // back to the local SMTP path.
    @Value("${phonepro.mail.transport:smtp}")
    private String mailTransport;

    @Value("${DEVCENTER_URL:}")
    private String devcenterUrl;

    @Value("${DEVCENTER_MAIL_TOKEN:}")
    private String devcenterMailToken;

    private boolean isDevCenterTransport() {
        return "devcenter".equalsIgnoreCase(mailTransport == null ? "" : mailTransport.trim())
                && devcenterUrl != null && !devcenterUrl.isBlank();
    }

    private boolean trySendViaDevCenter(String toEmail, String subject, String html) {
        try {
            String base = devcenterUrl.replaceAll("/+$", "");
            String payload = "{"
                    + "\"product\":\"PHONE_PRO\","
                    + "\"to\":\"" + jsonEscape(toEmail) + "\","
                    + "\"subject\":\"" + jsonEscape(subject) + "\","
                    + "\"html\":\"" + jsonEscape(html) + "\""
                    + "}";
            java.net.http.HttpRequest.Builder req = java.net.http.HttpRequest.newBuilder()
                    .uri(java.net.URI.create(base + "/api/v1/mail/send"))
                    .timeout(java.time.Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString(payload, java.nio.charset.StandardCharsets.UTF_8));
            if (devcenterMailToken != null && !devcenterMailToken.isBlank()) {
                req.header("Authorization", "Bearer " + devcenterMailToken.trim());
            }
            java.net.http.HttpResponse<String> resp = java.net.http.HttpClient.newHttpClient()
                    .send(req.build(), java.net.http.HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) return true;
            log.warn("[EMAIL] DeveloperCenter relay answered HTTP {}", resp.statusCode());
            return false;
        } catch (Exception e) {
            log.warn("[EMAIL] DeveloperCenter relay failed: {}", e.getMessage());
            return false;
        }
    }

    private static String jsonEscape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        return sb.toString();
    }

    private final SecureRandom random = new SecureRandom();

    // In-memory cache for verification codes: email -> CodeEntry
    private final Map<String, CodeEntry> verificationCodes = new ConcurrentHashMap<>();

    // Password-reset codes live in their own map: a reset code must never
    // collide with (or be usable as) a registration confirmation code.
    private final Map<String, CodeEntry> passwordResetCodes = new ConcurrentHashMap<>();
    private final Map<String, Instant> resetSendTimes = new ConcurrentHashMap<>();

    private record CodeEntry(String code, Instant expiresAt) {
        boolean isValid(String inputCode) {
            return expiresAt.isAfter(Instant.now()) && code.equals(inputCode);
        }
    }

    public String generateAndSendCode(String email, String ownerName, String storeName) {
        String cleanEmail = email.trim().toLowerCase();
        // Generate 6-digit verification code
        String code = String.format("%06d", random.nextInt(1_000_000));
        verificationCodes.put(cleanEmail, new CodeEntry(code, Instant.now().plus(15, ChronoUnit.MINUTES)));

        log.info("===============================================================");
        log.info("[EMAIL-VERIFICATION] Code for [{}]: {}", cleanEmail, code);
        log.info("===============================================================");

        // Attempt actual SMTP send
        sendVerificationEmail(cleanEmail, ownerName, storeName, code);

        return code;
    }

    public boolean verifyCode(String email, String code) {
        if (email == null || code == null) return false;
        String cleanEmail = email.trim().toLowerCase();
        CodeEntry entry = verificationCodes.get(cleanEmail);
        if (entry != null && entry.isValid(code.trim())) {
            verificationCodes.remove(cleanEmail);
            return true;
        }
        return false;
    }

    public String getLastCode(String email) {
        if (email == null) return null;
        CodeEntry entry = verificationCodes.get(email.trim().toLowerCase());
        return (entry != null && entry.expiresAt().isAfter(Instant.now())) ? entry.code() : null;
    }

    public String generateAndSendResetCode(String email, String fullName) {
        String cleanEmail = email.trim().toLowerCase();
        Instant last = resetSendTimes.get(cleanEmail);
        CodeEntry existing = passwordResetCodes.get(cleanEmail);
        if (last != null && existing != null
                && Duration.between(last, Instant.now()).getSeconds() < 60
                && existing.expiresAt().isAfter(Instant.now())) {
            return existing.code();
        }
        String code = String.format("%06d", random.nextInt(1_000_000));
        passwordResetCodes.put(cleanEmail, new CodeEntry(code, Instant.now().plus(15, ChronoUnit.MINUTES)));
        resetSendTimes.put(cleanEmail, Instant.now());

        log.info("===============================================================");
        log.info("[PASSWORD-RESET] Code for [{}]: {}", cleanEmail, code);
        log.info("===============================================================");

        sendPasswordResetEmail(cleanEmail, fullName, code);
        return code;
    }

    public boolean verifyResetCode(String email, String code) {
        if (email == null || code == null) return false;
        String cleanEmail = email.trim().toLowerCase();
        CodeEntry entry = passwordResetCodes.get(cleanEmail);
        if (entry != null && entry.isValid(code.trim())) {
            passwordResetCodes.remove(cleanEmail);
            return true;
        }
        return false;
    }

    public void invalidateResetCode(String email) {
        if (email == null) return;
        passwordResetCodes.remove(email.trim().toLowerCase());
    }

    private void sendPasswordResetEmail(String toEmail, String fullName, String code) {
        if (!isDevCenterTransport() && (mailSender == null || mailFrom == null || mailFrom.isBlank())) {
            log.info("[EMAIL] SMTP not configured. Reset code [{}] logged to console for development.", code);
            return;
        }

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");

            helper.setFrom(mailFrom, "PhonePro Algeria");
            helper.setTo(toEmail);
            helper.setSubject("رمز إعادة تعيين كلمة المرور - PhonePro");

            String html = """
                <!DOCTYPE html>
                <html dir="rtl" lang="ar">
                <head><meta charset="UTF-8"></head>
                <body style="font-family: Arial, Tahoma, sans-serif; background-color: #070B14; padding: 24px; color: #EBECF0;">
                    <div style="max-width: 550px; margin: 0 auto; background-color: #0D1424; border: 1px solid #C9A84C; border-radius: 12px; overflow: hidden;">
                        <div style="background: linear-gradient(135deg, #0F1A3D, #1A2D6B); padding: 28px; text-align: center; color: white;">
                            <h1 style="margin: 0; font-size: 24px;">PhonePro</h1>
                            <p style="margin: 8px 0 0 0; opacity: 0.9; font-size: 14px;">إعادة تعيين كلمة المرور</p>
                        </div>
                        <div style="padding: 28px;">
                            <h2 style="color: #ffffff; margin-top: 0;">مرحباً %s،</h2>
                            <p style="line-height: 1.6; font-size: 15px; color: #CBD5E1;">
                                وصلنا طلب لإعادة تعيين كلمة مرور حسابك في PhonePro. استخدم الرمز التالي لإتمام العملية:
                            </p>
                            <div style="background-color: #070B14; border: 2px dashed #C9A84C; border-radius: 8px; padding: 18px; text-align: center; margin: 24px 0;">
                                <div style="font-size: 13px; color: #94A3B8; margin-bottom: 6px;">رمز إعادة التعيين الخاص بك هو:</div>
                                <div style="font-size: 32px; font-weight: bold; letter-spacing: 6px; color: #E8C76A;">%s</div>
                                <div style="font-size: 12px; color: #94A3B8; margin-top: 6px;">صالح لمدة 15 دقيقة فقط ويُستعمل مرة واحدة</div>
                            </div>
                            <p style="font-size: 13px; color: #94A3B8; line-height: 1.6;">
                                إذا لم تطلب إعادة التعيين، تجاهل هذا البريد — كلمة مرورك لن تتغير.
                            </p>
                            <hr style="border: none; border-top: 1px solid #1A2D6B; margin: 24px 0;">
                            <div style="font-size: 12px; color: #64748B; text-align: center;">
                                تطوير ومتابعة: <strong>EL GOLEA DEV</strong> | المنيعة، الجزائر<br>
                                الدعم الفني وواتساب: 00213542562194
                            </div>
                        </div>
                    </div>
                </body>
                </html>
                """.formatted(
                    fullName != null ? fullName : "العميل الكريم",
                    code
            );

            if (isDevCenterTransport()) {
                if (trySendViaDevCenter(toEmail, "رمز إعادة تعيين كلمة المرور - PhonePro", html)) {
                    log.info("[EMAIL] Password reset code successfully sent to {} via DeveloperCenter relay", toEmail);
                    return;
                }
                log.warn("[EMAIL] DeveloperCenter relay unavailable; falling back to SMTP for {}", toEmail);
                if (mailSender == null || mailFrom == null || mailFrom.isBlank()) return;
            }

            helper.setText(html, true);
            mailSender.send(message);
            log.info("[EMAIL] Password reset code successfully sent to {}", toEmail);
        } catch (Exception e) {
            log.warn("[EMAIL] Failed to send reset email via SMTP to {}: {}", toEmail, e.getMessage());
        }
    }

    private void sendVerificationEmail(String toEmail, String ownerName, String storeName, String code) {
        if (!isDevCenterTransport() && (mailSender == null || mailFrom == null || mailFrom.isBlank())) {
            log.info("[EMAIL] SMTP not configured. Code [{}] logged to console for development.", code);
            return;
        }

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");

            helper.setFrom(mailFrom, "PhonePro Algeria");
            helper.setTo(toEmail);
            helper.setSubject("📱 رمز تأكيد تفعيل PhonePro - الفترة التجريبية 7 أيام");

            String html = """
                <!DOCTYPE html>
                <html dir="rtl" lang="ar">
                <head><meta charset="UTF-8"></head>
                <body style="font-family: Arial, Tahoma, sans-serif; background-color: #f3f4f6; padding: 24px; color: #1f2937;">
                    <div style="max-width: 550px; margin: 0 auto; background-color: #ffffff; border-radius: 12px; overflow: hidden; box-shadow: 0 4px 12px rgba(0,0,0,0.08);">
                        <div style="background: linear-gradient(135deg, #1e3a8a, #0284c7); padding: 28px; text-align: center; color: white;">
                            <h1 style="margin: 0; font-size: 26px;">📱 PhonePro ERP & Repair</h1>
                            <p style="margin: 8px 0 0 0; opacity: 0.9; font-size: 14px;">نظام إدارة مبيعات وصيانة الهواتف وسجل شراء المستعمل</p>
                        </div>
                        <div style="padding: 28px;">
                            <h2 style="color: #0f172a; margin-top: 0;">مرحباً بك أخي %s!</h2>
                            <p style="line-height: 1.6; font-size: 15px; color: #4b5563;">
                                نشكرك على اختيار <strong>PhonePro</strong> لإدارة متجرك وورشتك <strong>(%s)</strong>.
                                لقد بدأت خطوتك الأولى للاستفادة من <strong>الفترة التجريبية المجانية لمدة 7 أيام</strong> بكامل الميزات والصلاحيات.
                            </p>
                            <div style="background-color: #f8fafc; border: 2px dashed #0284c7; border-radius: 8px; padding: 18px; text-align: center; margin: 24px 0;">
                                <div style="font-size: 13px; color: #64748b; margin-bottom: 6px;">رمز التأكيد الخاص بك هو:</div>
                                <div style="font-size: 32px; font-weight: bold; letter-spacing: 6px; color: #0284c7;">%s</div>
                                <div style="font-size: 12px; color: #94a3b8; margin-top: 6px;">صالح لمدة 15 دقيقة فقط</div>
                            </div>
                            <p style="font-size: 13px; color: #6b7280; line-height: 1.6;">
                                إذا لم تطلب هذا الرمز، يمكنك تجاهل هذا البريد بأمان.
                            </p>
                            <hr style="border: none; border-top: 1px solid #e5e7eb; margin: 24px 0;">
                            <div style="font-size: 12px; color: #9ca3af; text-align: center;">
                                تطوير ومتابعة: <strong>EL GOLEA DEV</strong> | المنيعة، الجزائر<br>
                                الدعم الفني وواتساب: 00213542562194
                            </div>
                        </div>
                    </div>
                </body>
                </html>
                """.formatted(
                    ownerName != null ? ownerName : "العميل الكريم",
                    storeName != null ? storeName : "المتجر",
                    code
            );

            if (isDevCenterTransport()) {
                if (trySendViaDevCenter(toEmail, "\uD83D\uDCF1 رمز تأكيد تفعيل PhonePro - الفترة التجريبية 7 أيام", html)) {
                    log.info("[EMAIL] Verification code successfully sent to {} via DeveloperCenter relay", toEmail);
                    return;
                }
                log.warn("[EMAIL] DeveloperCenter relay unavailable; falling back to SMTP for {}", toEmail);
                if (mailSender == null || mailFrom == null || mailFrom.isBlank()) return;
            }

            helper.setText(html, true);
            mailSender.send(message);
            log.info("[EMAIL] Verification code successfully sent to {}", toEmail);
        } catch (Exception e) {
            log.warn("[EMAIL] Failed to send email via SMTP to {}: {}", toEmail, e.getMessage());
        }
    }
}
