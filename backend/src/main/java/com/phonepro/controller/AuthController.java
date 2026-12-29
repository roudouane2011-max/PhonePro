package com.phonepro.controller;

import com.phonepro.domain.model.Store;
import com.phonepro.domain.model.User;
import com.phonepro.domain.repository.StoreRepository;
import com.phonepro.domain.repository.UserRepository;
import com.phonepro.dto.ActivateKeyDto;
import com.phonepro.dto.AuthResponseDto;
import com.phonepro.dto.ConfirmCodeDto;
import com.phonepro.dto.LicenseStatusDto;
import com.phonepro.dto.LoginRequestDto;
import com.phonepro.dto.TrialRegistrationDto;
import com.phonepro.security.AuthPrincipal;
import com.phonepro.security.JwtService;
import com.phonepro.service.EmailVerificationService;
import com.phonepro.service.LicensingService;
import com.phonepro.service.ProvisioningService;
import io.jsonwebtoken.JwtException;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * PHASE 0 - authentication rewritten.
 *
 * Removed on purpose:
 *   - .token("JWT-PHONEPRO-" + UUID.randomUUID())      -> real signed JWTs
 *   - "devCode" returned in the HTTP response          -> code only goes by email
 *   - or(() -> findByUsername("admin")) during trial   -> no account takeover
 *   - "admin"/"admin" hardcoded bypass                 -> gone
 *   - plaintext password comparison fallback           -> bcrypt only
 *   - @CrossOrigin(origins="*")                        -> handled by SecurityConfig
 *
 * Added: login rate limiting, refresh tokens, role in the token.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private static final UUID DEFAULT_STORE_ID =
            UUID.fromString("a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d");

    private static final int MAX_LOGIN_ATTEMPTS = 5;
    private static final Duration LOCK_WINDOW = Duration.ofMinutes(15);
    private static final int MAX_CODE_ATTEMPTS = 5;

    /**
     * Per-install secret for the desktop auto-login endpoint, generated once
     * by the launcher into data\secrets.env and passed to the backend process
     * as the DESKTOP_LOCAL_SECRET environment variable. Empty = the endpoint
     * refuses every call (fail closed).
     */
    @Value("${DESKTOP_LOCAL_SECRET:}")
    private String desktopLocalSecret;

    private final LicensingService licensingService;
    private final EmailVerificationService emailService;
    private final UserRepository userRepository;
    private final StoreRepository storeRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final ProvisioningService provisioningService;

    public AuthController(LicensingService licensingService,
                          EmailVerificationService emailService,
                          UserRepository userRepository,
                          StoreRepository storeRepository,
                          PasswordEncoder passwordEncoder,
                          JwtService jwtService,
                          ProvisioningService provisioningService) {
        this.licensingService = licensingService;
        this.emailService = emailService;
        this.userRepository = userRepository;
        this.storeRepository = storeRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.provisioningService = provisioningService;
    }

    /** pending registrations waiting for the email code (single node, in memory). */
    private final Map<String, TrialRegistrationDto> pendingRegistrations = new ConcurrentHashMap<>();
    private final Map<String, Attempt> loginAttempts = new ConcurrentHashMap<>();
    private final Map<String, Integer> codeAttempts = new ConcurrentHashMap<>();
    private final Map<String, Integer> resetAttempts = new ConcurrentHashMap<>();

    private record Attempt(int count, Instant firstAttempt) {
        boolean locked() {
            return count >= MAX_LOGIN_ATTEMPTS && Duration.between(firstAttempt, Instant.now()).compareTo(LOCK_WINDOW) < 0;
        }
    }

    // =====================================================================
    //  LICENSE STATUS (public - the login screen needs it)
    // =====================================================================

    @GetMapping("/status")
    public ResponseEntity<LicenseStatusDto> getLicenseStatus(@RequestParam(required = false) UUID storeId) {
        return ResponseEntity.ok(licensingService.getLicenseStatus(resolveStoreId(storeId)));
    }

    @PostMapping("/sync-license")
    public ResponseEntity<LicenseStatusDto> syncLicense(@RequestParam(required = false) UUID storeId) {
        return ResponseEntity.ok(licensingService.syncFromDeveloperCenter(resolveStoreId(storeId)));
    }

    // =====================================================================
    //  ACTIVATION
    // =====================================================================

    @PostMapping("/activate-key")
    public ResponseEntity<Map<String, Object>> activateKey(@Valid @RequestBody ActivateKeyDto req) {
        UUID sid = resolveStoreId(null);
        LicensingService.ActivationResult result = licensingService.activateProLicense(sid, req.getLicenseKey());

        if (result.success()) {
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", result.message(),
                    "license", result.status()
            ));
        }
        return ResponseEntity.badRequest().body(Map.of(
                "success", false,
                "message", result.message()
        ));
    }

    // =====================================================================
    //  TRIAL REGISTRATION
    // =====================================================================

    @PostMapping("/register-trial")
    public ResponseEntity<AuthResponseDto> registerTrial(@Valid @RequestBody TrialRegistrationDto req) {
        String cleanEmail = req.getEmail().trim().toLowerCase();
        UUID storeId = resolveStoreId(null);

        // a machine that already has a licence does not register again
        LicenseStatusDto current = licensingService.getLicenseStatus(storeId);
        if (current.isRegistered() && !current.isExpired()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(fail(
                    "هذا النظام مُفعّل بالفعل. يرجى تسجيل الدخول مباشرة."));
        }

        if (userRepository.findByUsername(req.getPhone()).isPresent()
                || userRepository.findByPhone(req.getPhone()).isPresent()
                || userRepository.findByEmailIgnoreCase(cleanEmail).isPresent()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(fail(
                    "رقم الهاتف أو البريد الإلكتروني مسجّل بالفعل. يرجى تسجيل الدخول."));
        }

        licensingService.completeRegistration(storeId, req, "");

        User user = new User();
        user.setStore(storeRepository.findById(storeId).orElse(null));
        user.setUsername(req.getPhone());
        user.setPasswordHash(passwordEncoder.encode(req.getPassword()));
        user.setFullName(req.getOwnerName());
        user.setPhone(req.getPhone());
        user.setEmail(cleanEmail);
        user.setActive(true);
        User saved = userRepository.save(user);

        LicensingService.ActivationResult trial = licensingService.startTrial(storeId, req);

        // Best-effort background welcome/verification email (never blocks trial entry)
        try {
            emailService.generateAndSendCode(cleanEmail, req.getOwnerName(), req.getStoreName());
        } catch (Exception ignored) {}

        log.info("[AUTH] Instant trial account created for store {} (user {})", storeId, saved.getUsername());

        LicenseStatusDto status = licensingService.getLicenseStatus(storeId);
        return ResponseEntity.ok(AuthResponseDto.builder()
                .success(true)
                .message("تم إنشاء حسابك وتفعيل التجربة المجانية (7 أيام) بنجاح." +
                        (trial.success() ? "" : " (" + trial.message() + ")"))
                .token(jwtService.issueAccess(saved))
                .refreshToken(jwtService.issueRefresh(saved))
                .expiresInSeconds(jwtService.getAccessTtlSeconds())
                .userId(saved.getId())
                .username(saved.getUsername())
                .fullName(saved.getFullName())
                .storeId(storeId)
                .storeName(req.getStoreName())
                .license(status)
                .redirectUrl("/index.html")
                .build());
    }

    @PostMapping("/confirm-code")
    public ResponseEntity<AuthResponseDto> confirmCode(@Valid @RequestBody ConfirmCodeDto req) {
        String cleanEmail = req.getEmail().trim().toLowerCase();

        if (codeAttempts.getOrDefault(cleanEmail, 0) >= MAX_CODE_ATTEMPTS) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(fail(
                    "تم تجاوز عدد المحاولات. يرجى طلب رمز جديد."));
        }

        if (!emailService.verifyCode(cleanEmail, req.getCode())) {
            codeAttempts.merge(cleanEmail, 1, Integer::sum);
            return ResponseEntity.badRequest().body(fail(
                    "رمز التأكيد غير صحيح أو انتهت صلاحيته (15 دقيقة). يرجى طلب رمز جديد."));
        }
        codeAttempts.remove(cleanEmail);

        TrialRegistrationDto reg = pendingRegistrations.get(cleanEmail);
        if (reg == null) {
            return ResponseEntity.badRequest().body(fail(
                    "انتهت صلاحية بيانات التسجيل. يرجى إعادة التسجيل من البداية."));
        }

        LicenseStatusDto current = licensingService.getLicenseStatus(resolveStoreId(null));
        if (current.isRegistered() && !current.isExpired()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(fail(
                    "هذا النظام مُفعّل بالفعل. يرجى تسجيل الدخول."));
        }

        UUID storeId = resolveStoreId(null);

        // ---- create the owner account (never reuses / overwrites an existing one) ----
        if (userRepository.findByUsername(reg.getPhone()).isPresent()
                || userRepository.findByPhone(reg.getPhone()).isPresent()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(fail(
                    "رقم الهاتف هذا مسجّل بالفعل في النظام. يرجى استخدام رقم آخر."));
        }

        licensingService.completeRegistration(storeId, reg, "");

        User user = new User();
        user.setStore(storeRepository.findById(storeId).orElse(null));
        user.setUsername(reg.getPhone());
        user.setPasswordHash(passwordEncoder.encode(reg.getPassword()));
        user.setFullName(reg.getOwnerName());
        user.setPhone(reg.getPhone());
        user.setEmail(reg.getEmail());
        user.setActive(true);
        User saved = userRepository.save(user);

        LicensingService.ActivationResult trial = licensingService.startTrial(storeId, reg);
        pendingRegistrations.remove(cleanEmail);

        log.info("[AUTH] Trial account created for store {} (user {})", storeId, saved.getUsername());

        LicenseStatusDto status = licensingService.getLicenseStatus(storeId);
        return ResponseEntity.ok(AuthResponseDto.builder()
                .success(true)
                .message("تم تأكيد البريد الإلكتروني وإنشاء حسابك بنجاح." +
                        (trial.success() ? "" : " (تنبيه: " + trial.message() + ")"))
                .token(jwtService.issueAccess(saved))
                .refreshToken(jwtService.issueRefresh(saved))
                .expiresInSeconds(jwtService.getAccessTtlSeconds())
                .userId(saved.getId())
                .username(saved.getUsername())
                .fullName(saved.getFullName())
                .storeId(storeId)
                .storeName(reg.getStoreName())
                .license(status)
                .redirectUrl("/index.html")
                .build());
    }

    @PostMapping("/resend-code")
    public ResponseEntity<Map<String, Object>> resendCode(@RequestParam String email) {
        String cleanEmail = email.trim().toLowerCase();
        TrialRegistrationDto reg = pendingRegistrations.get(cleanEmail);

        if (reg == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "لا يوجد تسجيل معلّق لهذا البريد. يرجى إعادة التسجيل."
            ));
        }
        emailService.generateAndSendCode(cleanEmail, reg.getOwnerName(), reg.getStoreName());
        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "تم إعادة إرسال رمز التأكيد إلى بريدك الإلكتروني."
        ));
    }

    // =====================================================================
    //  PASSWORD RESET (email code)
    // =====================================================================

    @PostMapping("/forgot-password")
    public ResponseEntity<Map<String, Object>> forgotPassword(@RequestBody Map<String, String> body) {
        String email = body != null ? body.get("email") : null;
        // generic answer either way: never reveal whether the email exists
        if (email != null && !email.isBlank()) {
            String cleanEmail = email.trim().toLowerCase();
            userRepository.findByEmailIgnoreCase(cleanEmail)
                    .filter(User::isActive)
                    .ifPresent(u -> emailService.generateAndSendResetCode(cleanEmail, u.getFullName()));
        }
        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "إذا كان هذا البريد مسجلاً لدينا، أرسلنا إليه رمز إعادة التعيين (صالح 15 دقيقة)."
        ));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<Map<String, Object>> resetPassword(@RequestBody Map<String, String> body) {
        String email = body != null ? body.get("email") : null;
        String code = body != null ? body.get("code") : null;
        String newPassword = body != null ? body.get("newPassword") : null;

        if (email == null || email.isBlank() || code == null || code.isBlank()
                || newPassword == null || newPassword.length() < 8) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "بيانات ناقصة: البريد والرمز مطلوبان، وكلمة المرور الجديدة 8 أحرف على الأقل."
            ));
        }
        String cleanEmail = email.trim().toLowerCase();

        if (resetAttempts.getOrDefault(cleanEmail, 0) >= MAX_CODE_ATTEMPTS) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of(
                    "success", false,
                    "message", "تم تجاوز عدد المحاولات. يرجى طلب رمز جديد."
            ));
        }

        User user = userRepository.findByEmailIgnoreCase(cleanEmail)
                .filter(User::isActive).orElse(null);
        if (user == null || !emailService.verifyResetCode(cleanEmail, code)) {
            int attempts = resetAttempts.merge(cleanEmail, 1, Integer::sum);
            if (attempts >= MAX_CODE_ATTEMPTS) {
                emailService.invalidateResetCode(cleanEmail);
            }
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "الرمز غير صحيح أو انتهت صلاحيته (15 دقيقة). يرجى طلب رمز جديد."
            ));
        }
        resetAttempts.remove(cleanEmail);

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(user);
        // a successful reset also lifts any login lockout on this account
        loginAttempts.remove(user.getUsername());
        if (user.getPhone() != null) loginAttempts.remove(user.getPhone());

        log.info("[AUTH] Password reset completed for user {}", user.getUsername());
        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "تم تعيين كلمة المرور الجديدة بنجاح. يمكنك تسجيل الدخول الآن."
        ));
    }

    // =====================================================================
    //  LOGIN
    // =====================================================================

    @PostMapping("/login")
    public ResponseEntity<AuthResponseDto> login(@Valid @RequestBody LoginRequestDto req) {
        String identifier = req.getUsername().trim();

        Attempt attempt = loginAttempts.get(identifier);
        if (!Boolean.getBoolean("phonepro.test.unlimited-login") && attempt != null && attempt.locked()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(fail(
                    "تم تجاوز عدد محاولات الدخول. يرجى المحاولة بعد 15 دقيقة."));
        }

        User user = userRepository.findByUsername(identifier)
                .or(() -> userRepository.findByPhone(identifier))
                .or(() -> userRepository.findByEmailIgnoreCase(identifier))
                .orElse(null);

        // do not reveal whether the identifier exists
        if (user == null || !user.isActive()) {
            if (!Boolean.getBoolean("phonepro.test.unlimited-login")) registerFailure(identifier);
            return ResponseEntity.badRequest().body(fail("اسم المستخدم أو كلمة المرور غير صحيحة."));
        }

        String hash = user.getPasswordHash();
        if (hash == null || !(hash.startsWith("$2a$") || hash.startsWith("$2b$") || hash.startsWith("$2y$"))) {
            log.error("[AUTH] User {} has a non-bcrypt password hash. Login refused.", user.getUsername());
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(fail(
                    "حسابك يحتاج إعادة تعيين كلمة المرور. تواصل مع الدعم الفني."));
        }

        if (!passwordEncoder.matches(req.getPassword(), hash)) {
            if (!Boolean.getBoolean("phonepro.test.unlimited-login")) registerFailure(identifier);
            return ResponseEntity.badRequest().body(fail("اسم المستخدم أو كلمة المرور غير صحيحة."));
        }

        loginAttempts.remove(identifier);

        UUID storeId = user.getStore() != null ? user.getStore().getId() : resolveStoreId(null);
        LicenseStatusDto licStatus = licensingService.getLicenseStatus(storeId);

        if (licStatus.isExpired() || "SUSPENDED".equalsIgnoreCase(licStatus.getStatus())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(AuthResponseDto.builder()
                    .success(false)
                    .message("انتهت صلاحية الترخيص. يرجى إدخال مفتاح الترخيص أو التواصل مع الدعم الفني.")
                    .license(licStatus)
                    .build());
        }
        if (!licStatus.isRegistered()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(AuthResponseDto.builder()
                    .success(false)
                    .message("هذا النظام غير مُفعّل. يرجى إتمام التسجيل أو إدخال مفتاح الترخيص.")
                    .license(licStatus)
                    .build());
        }

        user.setLastLogin(Instant.now());
        userRepository.save(user);

        log.info("[AUTH] Login OK: user={} store={} role={}",
                user.getUsername(), storeId, JwtService.roleOf(user));

        return ResponseEntity.ok(AuthResponseDto.builder()
                .success(true)
                .message("تم تسجيل الدخول بنجاح!")
                .token(jwtService.issueAccess(user))
                .refreshToken(jwtService.issueRefresh(user))
                .expiresInSeconds(jwtService.getAccessTtlSeconds())
                .userId(user.getId())
                .username(user.getUsername())
                .fullName(user.getFullName())
                .role(JwtService.roleOf(user))
                .storeId(storeId)
                .storeName(user.getStore() != null ? user.getStore().getName() : "PhonePro")
                .license(licStatus)
                .redirectUrl("/index.html")
                .build());
    }

    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(@RequestBody Map<String, String> body) {
        String refreshToken = body != null ? body.get("refreshToken") : null;
        if (refreshToken == null || refreshToken.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "رمز التجديد مطلوب."));
        }
        try {
            JwtService.TokenData data = jwtService.parse(refreshToken);
            if (!JwtService.TYPE_REFRESH.equals(data.type())) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(Map.of("success", false, "message", "رمز التجديد غير صالح."));
            }
            User user = userRepository.findById(data.userId()).orElse(null);
            if (user == null || !user.isActive()) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(Map.of("success", false, "message", "الحساب غير متاح."));
            }
            UUID storeId = user.getStore() != null ? user.getStore().getId() : resolveStoreId(null);
            if (!java.util.Objects.equals(storeId, data.storeId())) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(Map.of("success", false, "message", "الجلسة غير مرتبطة بالمتجر الحالي."));
            }
            LicenseStatusDto license = licensingService.getLicenseStatus(storeId);
            if (!license.isRegistered() || license.isExpired()
                    || "SUSPENDED".equalsIgnoreCase(license.getStatus())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of("success", false, "message", "الترخيص غير صالح. يرجى إعادة التفعيل."));
            }
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "token", jwtService.issueAccess(user),
                    "refreshToken", jwtService.issueRefresh(user),
                    "expiresInSeconds", jwtService.getAccessTtlSeconds()
            ));
        } catch (JwtException | IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("success", false, "message", "انتهت صلاحية الجلسة. يرجى تسجيل الدخول من جديد."));
        }
    }

    @GetMapping("/me")
    public ResponseEntity<?> me(@AuthenticationPrincipal AuthPrincipal principal) {
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("success", false));
        }
        return ResponseEntity.ok(Map.of(
                "success", true,
                "userId", principal.userId(),
                "username", principal.username(),
                "storeId", principal.storeId(),
                "role", principal.role()
        ));
    }

    @PostMapping("/local-desktop-token")
    public ResponseEntity<AuthResponseDto> getLocalDesktopToken(jakarta.servlet.http.HttpServletRequest request) {
        // Phase 0 hardening: this endpoint mints a full session, so it must
        // only ever answer a direct call from the desktop launcher on this
        // machine. (a) Any proxy/tunnel forwarding header means the request
        // is NOT direct: the app never evaluates proxy headers anywhere, so a
        // tunnel terminating on loopback would otherwise inherit the pass.
        if (request.getHeader("X-Forwarded-For") != null
                || request.getHeader("CF-Connecting-IP") != null
                || request.getHeader("Forwarded") != null) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(fail("Only available from local machine"));
        }
        // (b) The launcher's per-install secret: the page receives it once
        // through the launch URL fragment and presents it as a header.
        String providedSecret = request.getHeader("X-Desktop-Secret");
        if (desktopLocalSecret == null || desktopLocalSecret.isBlank() || providedSecret == null
                || !MessageDigest.isEqual(
                        desktopLocalSecret.getBytes(StandardCharsets.UTF_8),
                        providedSecret.getBytes(StandardCharsets.UTF_8))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(fail("Only available from local machine"));
        }
        String remote = request.getRemoteAddr();
        if (!"127.0.0.1".equals(remote) && !"0:0:0:0:0:0:0:1".equals(remote) && !"localhost".equalsIgnoreCase(remote)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(fail("Only available from local machine"));
        }
        // Direct entry: a personalised EL GOLEA installer may have left a
        // provisioning file for this still-empty install. Consume it now
        // (after the secret/loopback checks above) so the owner enters
        // with his own data and no local login/registration card. No-op
        // when any local user already exists.
        provisioningService.provisionIfNeeded();
        UUID storeId = resolveStoreId(null);
        LicenseStatusDto licStatus = licensingService.getLicenseStatus(storeId);
        if (licStatus.isExpired() || "SUSPENDED".equalsIgnoreCase(licStatus.getStatus())) {
            // He may have bought the annual licence in the store after the
            // trial ended: one cloud check before refusing entry (offline
            // keeps the refusal, it never grants anything by itself).
            licensingService.refreshCloudLicense(storeId);
            licStatus = licensingService.getLicenseStatus(storeId);
        }
        if (licStatus.isExpired() || "SUSPENDED".equalsIgnoreCase(licStatus.getStatus())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(fail("الترخيص منتهٍ أو معلّق. يرجى تفعيل البرنامج."));
        }
        // Find the provisioned owner first (direct entry must open with the
        // customer's own identity, not a seed account), then any non-seed
        // active user, then the first active user.
        List<User> users = userRepository.findAll();
        String provisionedOwner = licensingService
                .getSetting(storeId, com.phonepro.service.LicensingService.K_PROVISIONED_OWNER)
                .orElse("");
        User activeUser = users.stream()
                .filter(User::isActive)
                .filter(u -> !provisionedOwner.isBlank()
                        && provisionedOwner.equalsIgnoreCase(u.getUsername()))
                .findFirst()
                .orElseGet(() -> users.stream()
                        .filter(User::isActive)
                        .filter(u -> !com.phonepro.service.ProvisioningService.isSeedUser(u))
                        .findFirst()
                        .orElseGet(() -> users.stream()
                                .filter(User::isActive)
                                .findFirst()
                                .orElse(null)));
        if (activeUser == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(fail("لا يوجد مستخدم مسجل في النظام."));
        }
        return ResponseEntity.ok(AuthResponseDto.builder()
                .success(true)
                .message("تم الدخول التلقائي لبيئة سطح المكتب بنجاح")
                .token(jwtService.issueAccess(activeUser))
                .refreshToken(jwtService.issueRefresh(activeUser))
                .expiresInSeconds(jwtService.getAccessTtlSeconds())
                .userId(activeUser.getId())
                .username(activeUser.getUsername())
                .fullName(activeUser.getFullName())
                .storeId(storeId)
                .storeName(licStatus.getStoreName() != null ? licStatus.getStoreName() : "PhonePro")
                .license(licStatus)
                .redirectUrl("/index.html")
                .build());
    }


    // =====================================================================
    //  helpers
    // =====================================================================

    private void registerFailure(String identifier) {
        loginAttempts.compute(identifier, (k, v) -> {
            if (v == null || Duration.between(v.firstAttempt(), Instant.now()).compareTo(LOCK_WINDOW) >= 0) {
                return new Attempt(1, Instant.now());
            }
            return new Attempt(v.count() + 1, v.firstAttempt());
        });
    }

    private static AuthResponseDto fail(String message) {
        return AuthResponseDto.builder().success(false).message(message).build();
    }

    private UUID resolveStoreId(UUID requested) {
        if (requested != null) return requested;
        return storeRepository.findAll().stream()
                .findFirst()
                .map(Store::getId)
                .orElse(DEFAULT_STORE_ID);
    }
}
