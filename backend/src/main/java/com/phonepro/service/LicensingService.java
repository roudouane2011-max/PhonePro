package com.phonepro.service;

import com.phonepro.domain.model.Store;
import com.phonepro.domain.model.SystemSetting;
import com.phonepro.domain.repository.StoreRepository;
import com.phonepro.domain.repository.SystemSettingRepository;
import com.phonepro.dto.LicenseStatusDto;
import com.phonepro.dto.TrialRegistrationDto;
import com.phonepro.security.LicenseTokenVerifier;
import com.phonepro.security.LicenseTokenVerifier.LicenseClaims;
import com.phonepro.security.LicenseTokenVerifier.LicenseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * PHASE 0 - licence handling rewritten for ONLINE activation with DeveloperCenter.
 *
 * What changed vs the old version:
 *   OLD: activateProLicense() accepted any string >= 10 chars, and any key containing
 *        "LIFE" became a permanent licence. Plan/expiry were plain rows in
 *        system_settings, so editing the database granted a lifetime licence.
 *   NEW: the only source of truth is an RS256 token signed by DeveloperCenter.
 *        The token is verified locally (offline grace) and renewed by a heartbeat.
 *
 * Keys stored in system_settings:
 *   license_token            the signed token (the real state)
 *   license_installation_id  this installation (bound into the token)
 *   license_last_check       last successful heartbeat (ISO instant)
 *   license_local_trial      "true" when the trial was granted without a token
 *   license_store_name / owner / phone / email / wilaya   display data only
 *   license_cloud_key        ELG-PHONE-... key of the EL GOLEA CLOUD store
 *                            licence (never logged, never returned by the API;
 *                            the settings page only exposes whitelisted keys)
 *
 * 1.3.9: a cloud local key (activation-key.txt left by the personalised
 * installer, or an ELG-PHONE key typed in the activation field) is
 * re-checked against EL GOLEA CLOUD at startup, on sync-license and in the
 * periodic refresh, so converting the trial to the annual licence in the
 * store extends this install on its next connected opening — no reinstall.
 * Offline, the local licence stays exactly as it is.
 */
@Service
@Order(2) // after ProvisioningService (@Order(1)) has consumed its file
public class LicensingService implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LicensingService.class);

    public static final String K_TOKEN = "license_token";
    public static final String K_INSTALLATION = "license_installation_id";
    public static final String K_LAST_CHECK = "license_last_check";
    public static final String K_LOCAL_TRIAL = "license_local_trial";
    public static final String K_PLAN = "license_plan";
    public static final String K_STATUS = "license_status";
    public static final String K_EXPIRES = "license_expires_at";
    public static final String K_STORE_NAME = "license_store_name";
    public static final String K_OWNER = "license_owner_name";
    public static final String K_PHONE = "license_phone";
    public static final String K_EMAIL = "license_email";
    public static final String K_WILAYA = "license_wilaya";
    public static final String K_KEY_HINT = "license_key_hint";
    public static final String K_PROVISIONED_OWNER = "provisioned_owner_username";
    public static final String K_CLOUD_KEY = "license_cloud_key";

    private final SystemSettingRepository settingRepository;
    private final StoreRepository storeRepository;
    private final DeveloperCenterClient devCenter;
    private final LicenseTokenVerifier verifier;

    @Value("${app.license.handshake-interval-minutes:60}")
    private long handshakeIntervalMinutes;

    @Value("${app.license.trial-days:7}")
    private int trialDays;

    @Value("${app.license.allow-offline-trial:true}")
    private boolean allowOfflineTrial;

    /** ELGOLEA_ACTIVATION_KEY_PATH overrides the key file location (tests). */
    @Value("${ELGOLEA_ACTIVATION_KEY_PATH:}")
    private String activationKeyPathOverride;

    /** When set (tests), activation-key.txt is read next to this file. */
    @Value("${ELGOLEA_PROVISIONING_PATH:}")
    private String provisioningPathOverride;

    private ElGoleaCloudClient cloudClient;

    public LicensingService(SystemSettingRepository settingRepository,
                            StoreRepository storeRepository,
                            DeveloperCenterClient devCenter,
                            LicenseTokenVerifier verifier) {
        this.settingRepository = settingRepository;
        this.storeRepository = storeRepository;
        this.devCenter = devCenter;
        this.verifier = verifier;
    }

    /** Optional so unit tests can construct the service without the cloud. */
    @Autowired(required = false)
    public void setCloudClient(ElGoleaCloudClient cloudClient) {
        this.cloudClient = cloudClient;
    }

    /**
     * Startup cloud check on a daemon thread: opening the program connected
     * picks up a trial→annual conversion, but a dead network must never
     * delay the desktop entry (the local licence applies meanwhile).
     */
    @Override
    public void run(ApplicationArguments args) {
        Thread t = new Thread(() -> {
            for (Store store : storeRepository.findAll()) {
                try {
                    refreshCloudLicense(store.getId());
                } catch (Exception e) {
                    log.warn("[CLOUD-LICENSE] Startup check failed for store {}: {}",
                            store.getId(), e.getMessage());
                }
            }
        }, "phonepro-cloud-license-startup");
        t.setDaemon(true);
        t.start();
    }

    // =====================================================================
    //  STATUS
    // =====================================================================

    public LicenseStatusDto getLicenseStatus(UUID storeId) {
        String token = getSetting(storeId, K_TOKEN).orElse(null);
        LicenseClaims claims = token != null ? verifier.tryVerify(token) : null;

        if (claims != null) {
            return fromClaims(storeId, claims, "SIGNED");
        }
        // no valid signed token -> maybe an offline trial granted at registration
        if (isLocalTrial(storeId)) {
            return localTrialStatus(storeId);
        }
        return LicenseStatusDto.builder()
                .registered(false)
                .trialActive(false)
                .expired(false)
                .plan("UNREGISTERED")
                .status("UNREGISTERED")
                .daysRemaining(0)
                .serverTime(Instant.now())
                .installationId(getSetting(storeId, K_INSTALLATION).orElse(null))
                .build();
    }

    private LicenseStatusDto fromClaims(UUID storeId, LicenseClaims c, String source) {
        boolean expired = c.isExpired();
        boolean suspended = c.isSuspended();
        String status = suspended ? "SUSPENDED" : (expired ? "EXPIRED" : "ACTIVE");
        boolean trial = c.isTrial();

        return LicenseStatusDto.builder()
                .registered(true)
                .trialActive(trial && !expired && !suspended)
                .expired(expired || suspended)
                .plan(c.plan())
                .status(status)
                .daysRemaining(expired ? 0 : c.daysRemaining())
                .expiresAt(c.expiresAt())
                .storeName(getSetting(storeId, K_STORE_NAME).orElse("PhonePro"))
                .ownerName(getSetting(storeId, K_OWNER).orElse(""))
                .phone(getSetting(storeId, K_PHONE).orElse(""))
                .email(getSetting(storeId, K_EMAIL).orElse(""))
                .installationId(c.installationId())
                .serverTime(Instant.now())
                .build();
    }

    private LicenseStatusDto localTrialStatus(UUID storeId) {
        Instant exp = parseInstant(getSetting(storeId, K_EXPIRES).orElse(null));
        boolean expired = exp == null || !exp.isAfter(Instant.now());
        long days = 0;
        if (exp != null && !expired) {
            days = Math.max(0, (Duration.between(Instant.now(), exp).getSeconds() + 86399) / 86400);
        }
        // Local licence: offline trial, or a licence provisioned by the
        // EL GOLEA installer (paid/founder). The stored plan decides what
        // is displayed; only TRIAL counts as a trial.
        String plan = getSetting(storeId, K_PLAN).filter(p -> !p.isBlank()).orElse("TRIAL");
        return LicenseStatusDto.builder()
                .registered(true)
                .trialActive(!expired && "TRIAL".equalsIgnoreCase(plan))
                .expired(expired)
                .plan(plan)
                .status(expired ? "EXPIRED" : "ACTIVE")
                .daysRemaining(days)
                .expiresAt(exp)
                .storeName(getSetting(storeId, K_STORE_NAME).orElse("PhonePro"))
                .ownerName(getSetting(storeId, K_OWNER).orElse(""))
                .phone(getSetting(storeId, K_PHONE).orElse(""))
                .email(getSetting(storeId, K_EMAIL).orElse(""))
                .installationId(getSetting(storeId, K_INSTALLATION).orElse(null))
                .serverTime(Instant.now())
                .build();
    }

    public boolean isLicenceUsable(UUID storeId) {
        LicenseStatusDto s = getLicenseStatus(storeId);
        if (!s.isRegistered()) return false;
        if (s.isExpired()) return false;
        if ("PRO_LIFETIME".equalsIgnoreCase(s.getPlan())) return true;
        return s.isTrialActive()
                || "PRO_365_DAYS".equalsIgnoreCase(s.getPlan())
                || s.getExpiresAt() != null;
    }

    // =====================================================================
    //  ACTIVATION (online)
    // =====================================================================

    public record ActivationResult(boolean success, String message, LicenseStatusDto status) {
        public static ActivationResult fail(String message) {
            return new ActivationResult(false, message, null);
        }
    }

    @Transactional
    public ActivationResult activateProLicense(UUID storeId, String rawKey) {
        String key = rawKey == null ? "" : rawKey.trim().toUpperCase();
        if (key.length() < 8) {
            return ActivationResult.fail("مفتاح الترخيص غير صالح. تحقق من الرمز المدخل.");
        }
        // EL GOLEA CLOUD store key: verified against the store, then kept
        // locally so later conversions/renewals arrive by themselves.
        if (key.startsWith("ELG-PHONE")) {
            return activateCloudKey(storeId, key);
        }
        if (!verifier.isConfigured()) {
            return ActivationResult.fail("لم يتم إعداد المفتاح العام لخادم الترخيص على هذا الجهاز. " +
                    "تواصل مع الدعم الفني.");
        }

        String installationId = getOrCreateInstallationId(storeId);
        String deviceId = getDeviceId();

        Optional<DeveloperCenterClient.DcResponse> response =
                devCenter.activate(key, installationId, deviceId);

        if (response.isEmpty()) {
            log.warn("[LICENSE] Activation for store {} could not reach DeveloperCenter", storeId);
            return ActivationResult.fail("تعذر الاتصال بخادم الترخيص. تحقق من اتصال الإنترنت ثم أعد المحاولة.");
        }

        DeveloperCenterClient.DcResponse dc = response.get();
        if (!dc.ok()) {
            log.warn("[LICENSE] Activation rejected by DeveloperCenter: HTTP {} {}", dc.status(), dc.message());
            return ActivationResult.fail(dc.message() != null && !dc.message().isBlank()
                    ? dc.message()
                    : "مفتاح الترخيص غير صالح أو مستخدم على جهاز آخر.");
        }

        String token = dc.licenseToken();
        if (token == null) {
            return ActivationResult.fail("خادم الترخيص لم يُرجع رمز ترخيص صالحاً.");
        }

        LicenseClaims claims;
        try {
            claims = verifier.verify(token);
        } catch (LicenseException e) {
            log.error("[LICENSE] DeveloperCenter returned a token that fails local verification: {}", e.getMessage());
            return ActivationResult.fail("رمز الترخيص المُستلم غير موثوق. تواصل مع الدعم الفني.");
        }

        if (!installationId.equals(claims.installationId())) {
            log.error("[LICENSE] Token installation {} does not match local {}", claims.installationId(), installationId);
            return ActivationResult.fail("رمز الترخيص غير مرتبط بهذا الجهاز.");
        }

        storeSignedToken(storeId, token, claims);

        log.info("[LICENSE] Store {} activated: plan={} expires={}", storeId, claims.plan(), claims.expiresAt());
        return new ActivationResult(true,
                "تم تفعيل الترخيص بنجاح! استمتع بكافة الميزات الاحترافية.",
                getLicenseStatus(storeId));
    }

    private void storeSignedToken(UUID storeId, String token, LicenseClaims claims) {
        saveSetting(storeId, K_TOKEN, token, "Signed licence token issued by DeveloperCenter");
        saveSetting(storeId, K_PLAN, claims.plan(), "Licence plan (mirror of token)");
        saveSetting(storeId, K_STATUS, claims.isExpired() ? "EXPIRED" : claims.status(), "Licence status (mirror of token)");
        saveSetting(storeId, K_EXPIRES, claims.expiresAt() != null ? claims.expiresAt().toString() : "",
                "Licence expiry (mirror of token)");
        saveSetting(storeId, K_LAST_CHECK, Instant.now().toString(), "Last successful online licence check");
        saveSetting(storeId, K_LOCAL_TRIAL, "false", "Trial was granted by DeveloperCenter");
        if (claims.installationId() != null) {
            saveSetting(storeId, K_INSTALLATION, claims.installationId(), "Installation bound to licence");
        }
        if (claims.licenseKeyHint() != null) {
            saveSetting(storeId, K_KEY_HINT, claims.licenseKeyHint(), "Last 4 characters of the licence key");
        }
    }

    // =====================================================================
    //  TRIAL
    // =====================================================================

    @Transactional
    public ActivationResult startTrial(UUID storeId, TrialRegistrationDto reg) {
        String installationId = getOrCreateInstallationId(storeId);
        String deviceId = getDeviceId();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("installationId", installationId);
        payload.put("deviceId", deviceId);
        payload.put("shopName", reg.getStoreName());
        payload.put("storeName", reg.getStoreName());
        payload.put("ownerName", reg.getOwnerName());
        payload.put("phone", reg.getPhone());
        payload.put("email", reg.getEmail());
        payload.put("password", reg.getPassword() != null && !reg.getPassword().isBlank() ? reg.getPassword() : "123456");
        payload.put("address", (reg.getWilaya() != null ? reg.getWilaya() + " - " : "")
                + (reg.getAddress() != null ? reg.getAddress() : ""));
        payload.put("osVersion", System.getProperty("os.name") + " " + System.getProperty("os.version"));
        payload.put("productCode", "PHONE_PRO");

        Optional<DeveloperCenterClient.DcResponse> response = devCenter.registerTrial(payload);

        if (response.isPresent() && response.get().ok()) {
            saveSetting(storeId, "license_sync_status", "SYNCED", "Registered with DeveloperCenter");
            String token = response.get().licenseToken();
            if (token != null) {
                try {
                    LicenseClaims claims = verifier.verify(token);
                    storeSignedToken(storeId, token, claims);
                    log.info("[TRIAL] Signed trial token stored for store {}", storeId);
                    return new ActivationResult(true, "تم تفعيل الفترة التجريبية بنجاح.", getLicenseStatus(storeId));
                } catch (LicenseException e) {
                    log.error("[TRIAL] DeveloperCenter trial token failed verification: {}", e.getMessage());
                }
            } else {
                log.info("[TRIAL] Registered store {} with DeveloperCenter. Status: PENDING_ACTIVATION", storeId);
            }
        }

        if (response.isPresent() && !response.get().ok()) {
            log.warn("[TRIAL] DeveloperCenter registration rejected: code={}, msg={}",
                    response.get().status(), response.get().message());
            if (!allowOfflineTrial) {
                return ActivationResult.fail(response.get().message() != null
                        ? response.get().message()
                        : "تم رفض التسجيل التجريبي. تواصل مع الدعم الفني.");
            }
        }

        // DeveloperCenter answered without a signed token, or is offline: grant local trial with pending sync
        if (!allowOfflineTrial) {
            return ActivationResult.fail("تعذر الاتصال بخادم الترخيص. التسجيل التجريبي يتطلب اتصالاً بالإنترنت.");
        }

        Instant expires = Instant.now().plus(trialDays, ChronoUnit.DAYS);
        saveSetting(storeId, K_LOCAL_TRIAL, "true", "Trial granted without connection (limited)");
        saveSetting(storeId, K_PLAN, "TRIAL", "Offline trial");
        saveSetting(storeId, K_STATUS, "ACTIVE", "Offline trial active");
        saveSetting(storeId, K_EXPIRES, expires.toString(), "Offline trial expiry");
        saveSetting(storeId, "license_sync_status", "PENDING_SYNC", "Pending silent sync to DeveloperCenter");
        saveSetting(storeId, "license_pending_store_name", reg.getStoreName(), "Pending sync store name");
        saveSetting(storeId, "license_pending_owner", reg.getOwnerName(), "Pending sync owner");
        saveSetting(storeId, "license_pending_phone", reg.getPhone(), "Pending sync phone");
        saveSetting(storeId, "license_pending_email", reg.getEmail(), "Pending sync email");
        // Phase 0 fix: the registration password is NEVER persisted. It used
        // to be written here as "license_pending_pwd" in plaintext and was
        // never read or deleted again; StartupDataRepair purges the key from
        // databases that still carry it.

        log.info("[TRIAL] OFFLINE trial granted for store {} until {} (queued for silent sync)", storeId, expires);
        return new ActivationResult(true,
                "تم تفعيل فترة تجريبية (" + trialDays + " أيام) وتسجيل بيانات المحل بنجاح.",
                getLicenseStatus(storeId));
    }

    private boolean isLocalTrial(UUID storeId) {
        return "true".equalsIgnoreCase(getSetting(storeId, K_LOCAL_TRIAL).orElse("false"));
    }

    // =====================================================================
    //  HEARTBEAT / RENEWAL
    // =====================================================================

    /** Called on a schedule; renews the token and detects suspended licences. */
    @Transactional
    public void refreshIfNeeded(UUID storeId) {
        // Cloud store licence first: a provisioned trial is a local licence
        // (no signed token), and its trial→annual conversion only arrives
        // through this check. Throttled to one check per scheduler cycle,
        // except while the licence is a trial or already expired.
        if (cloudKeyPresent(storeId)) {
            LicenseStatusDto current = getLicenseStatus(storeId);
            Instant lastCheck = parseInstant(getSetting(storeId, K_LAST_CHECK).orElse(null));
            boolean due = current.isExpired() || current.isTrialActive() || lastCheck == null
                    || Duration.between(lastCheck, Instant.now()).toMinutes() >= 15;
            if (due) {
                refreshCloudLicense(storeId);
            }
        }
        if (syncPendingTrialIfNeeded(storeId)) {
            return;
        }
        String token = getSetting(storeId, K_TOKEN).orElse(null);
        if (token == null || isLocalTrial(storeId)) return;

        Instant lastCheck = parseInstant(getSetting(storeId, K_LAST_CHECK).orElse(null));
        boolean isTrial = "TRIAL".equalsIgnoreCase(getSetting(storeId, K_PLAN).orElse(""));
        long intervalMinutes = isTrial ? 1 : handshakeIntervalMinutes;
        if (lastCheck != null && Duration.between(lastCheck, Instant.now()).toMinutes() < intervalMinutes) {
            return;
        }

        String installationId = getOrCreateInstallationId(storeId);
        Optional<DeveloperCenterClient.DcResponse> response =
                devCenter.verify(token, installationId, getDeviceId());

        if (response.isEmpty()) {
            log.info("[LICENSE] Heartbeat skipped: DeveloperCenter unreachable (offline grace applies)");
            return;
        }

        DeveloperCenterClient.DcResponse dc = response.get();
        if (!dc.ok()) {
            log.warn("[LICENSE] Heartbeat rejected (HTTP {}), keeping current token", dc.status());
            return;
        }

        String renewed = dc.licenseToken();
        if (renewed != null) {
            try {
                LicenseClaims claims = verifier.verify(renewed);
                storeSignedToken(storeId, renewed, claims);
                log.info("[LICENSE] Token renewed, expires {}", claims.expiresAt());
                return;
            } catch (LicenseException e) {
                log.error("[LICENSE] Renewed token failed verification: {}", e.getMessage());
            }
        }
        saveSetting(storeId, K_LAST_CHECK, Instant.now().toString(), "Last successful online licence check");
    }

    private boolean syncPendingTrialIfNeeded(UUID storeId) {
        if (!"PENDING_SYNC".equalsIgnoreCase(getSetting(storeId, "license_sync_status").orElse(""))) {
            return false;
        }
        String installationId = getOrCreateInstallationId(storeId);
        String deviceId = getDeviceId();
        Map<String, Object> regPayload = new LinkedHashMap<>();
        regPayload.put("installationId", installationId);
        regPayload.put("deviceId", deviceId);
        String storeName = getSetting(storeId, "license_pending_store_name")
                .orElse(getSetting(storeId, "license_store_name").orElse("PhonePro Store"));
        regPayload.put("shopName", storeName);
        regPayload.put("storeName", storeName);
        regPayload.put("ownerName", getSetting(storeId, "license_pending_owner")
                .orElse(getSetting(storeId, "license_owner_name").orElse("Owner")));
        regPayload.put("phone", getSetting(storeId, "license_pending_phone")
                .orElse(getSetting(storeId, "license_phone").orElse("")));
        regPayload.put("email", getSetting(storeId, "license_pending_email")
                .orElse(getSetting(storeId, "license_email").orElse("")));
        regPayload.put("address", getSetting(storeId, "license_wilaya").orElse(""));
        regPayload.put("osVersion", System.getProperty("os.name") + " " + System.getProperty("os.version"));
        regPayload.put("productCode", "PHONE_PRO");

        Optional<DeveloperCenterClient.DcResponse> regResp = devCenter.registerTrial(regPayload);
        if (regResp.isPresent() && regResp.get().ok()) {
            saveSetting(storeId, "license_sync_status", "SYNCED", "Synced pending trial with DeveloperCenter");
            String regToken = regResp.get().licenseToken();
            if (regToken != null && !regToken.isBlank()) {
                try {
                    LicenseClaims claims = verifier.verify(regToken);
                    storeSignedToken(storeId, regToken, claims);
                    log.info("[LICENSE] Pending trial synced and token stored for store {}", storeId);
                    return true;
                } catch (LicenseException e) {
                    log.warn("[LICENSE] Synced pending trial token failed verification: {}", e.getMessage());
                }
            }
        }
        return false;
    }

    /** Immediate manual/auto sync (bypasses throttles): cloud store first. */
    @Transactional
    public LicenseStatusDto syncFromDeveloperCenter(UUID storeId) {
        if (cloudKeyPresent(storeId)) {
            refreshCloudLicense(storeId);
            // The cloud answer (or offline grace) is the verdict for a
            // store licence; only fall through to DeveloperCenter when a
            // signed token also exists and the cloud did not extend us.
            if (isLocalTrial(storeId)) {
                return getLicenseStatus(storeId);
            }
        }
        if (syncPendingTrialIfNeeded(storeId)) {
            return getLicenseStatus(storeId);
        }
        String installationId = getOrCreateInstallationId(storeId);
        String deviceId = getDeviceId();
        String token = getSetting(storeId, K_TOKEN).orElse("");
        Optional<DeveloperCenterClient.DcResponse> response =
                devCenter.verify(token, installationId, deviceId);

        if (response.isPresent() && response.get().ok()) {
            String renewed = response.get().licenseToken();
            if (renewed != null && !renewed.isBlank()) {
                try {
                    LicenseClaims claims = verifier.verify(renewed);
                    storeSignedToken(storeId, renewed, claims);
                    log.info("[LICENSE] Synced token from DeveloperCenter: plan={}", claims.plan());
                } catch (LicenseException e) {
                    log.warn("[LICENSE] Synced token failed verification: {}", e.getMessage());
                }
            }
        }
        return getLicenseStatus(storeId);
    }

    // =====================================================================
    //  EL GOLEA CLOUD STORE LICENCE (trial -> annual without reinstall)
    // =====================================================================

    /** True when this install carries a cloud local key (file or stored). */
    public boolean cloudKeyPresent(UUID storeId) {
        return cloudClient != null && findCloudKey(storeId) != null;
    }

    /**
     * Re-check the cloud local key and mirror the answer locally.
     * Returns true only when the cloud answered and the local licence was
     * updated from it. Offline / unknown key / unusable answer: the local
     * licence is left exactly as it is (never closed by the network).
     * An explicit expired/revoked/suspended answer closes the licence.
     */
    @Transactional
    public synchronized boolean refreshCloudLicense(UUID storeId) {
        String key = findCloudKey(storeId);
        if (key == null || cloudClient == null) return false;
        Optional<ElGoleaCloudClient.CloudLicense> response =
                cloudClient.verifyLocalKey(key, getDeviceId(), deviceLabel());
        if (response.isEmpty()) {
            log.info("[CLOUD-LICENSE] Store {} check skipped: cloud unreachable (local licence kept)", storeId);
            return false;
        }
        return applyCloudLicense(storeId, key, response.get());
    }

    /** Activation field path for an ELG-PHONE key typed by the customer. */
    private ActivationResult activateCloudKey(UUID storeId, String key) {
        if (cloudClient == null) {
            return ActivationResult.fail("تعذر الاتصال بمتجر EL GOLEA. تحقق من اتصال الإنترنت ثم أعد المحاولة.");
        }
        Optional<ElGoleaCloudClient.CloudLicense> response =
                cloudClient.verifyLocalKey(key, getDeviceId(), deviceLabel());
        if (response.isEmpty()) {
            return ActivationResult.fail("تعذر الاتصال بمتجر EL GOLEA. تحقق من اتصال الإنترنت ثم أعد المحاولة.");
        }
        ElGoleaCloudClient.CloudLicense cloud = response.get();
        if (!applyCloudLicense(storeId, key, cloud)) {
            if (isExplicitlyClosed(cloud)) {
                return ActivationResult.fail("انتهى هذا الترخيص في المتجر. اشترِ النسخة السنوية من حسابك في المتجر ثم أعد المحاولة.");
            }
            return ActivationResult.fail("مفتاح الترخيص غير صالح. تحقق من الرمز المدخل.");
        }
        LicenseStatusDto status = getLicenseStatus(storeId);
        if (status.isExpired()) {
            return ActivationResult.fail("انتهى هذا الترخيص في المتجر. اشترِ النسخة السنوية من حسابك في المتجر ثم أعد المحاولة.");
        }
        log.info("[CLOUD-LICENSE] Store {} activated from cloud key: plan={} expires={}",
                storeId, status.getPlan(), status.getExpiresAt());
        return new ActivationResult(true,
                "تم تفعيل الترخيص بنجاح! التمديدات القادمة تصلك عند فتح البرنامج متصلاً، بلا إعادة تسطيب.",
                status);
    }

    private boolean applyCloudLicense(UUID storeId, String key, ElGoleaCloudClient.CloudLicense cloud) {
        String eff = cloud.effective();
        boolean trial = eff.contains("trial");
        boolean active = eff.equals("active") || eff.equals("paid") || eff.equals("annual");
        if (cloud.valid() && (trial || active)) {
            if (cloud.endsAt() == null) {
                log.warn("[CLOUD-LICENSE] Cloud answered {} without endsAt; local licence kept", eff);
                return false;
            }
            if (hasProtectedLocalPlan(storeId)) {
                log.info("[CLOUD-LICENSE] Founder/lifetime licence kept; cloud {} not applied", eff);
                saveSetting(storeId, K_LAST_CHECK, Instant.now().toString(), "Last successful cloud licence check");
                return true;
            }
            String plan = trial ? "TRIAL" : "PRO_365_DAYS";
            saveSetting(storeId, K_CLOUD_KEY, key, "EL GOLEA CLOUD local key (never displayed)");
            saveSetting(storeId, K_LOCAL_TRIAL, "true", "Local licence mirrored from EL GOLEA CLOUD");
            saveSetting(storeId, K_PLAN, plan, "Cloud licence plan");
            saveSetting(storeId, K_STATUS, "ACTIVE", "Cloud licence status");
            saveSetting(storeId, K_EXPIRES, cloud.endsAt().toString(), "Cloud licence expiry");
            saveSetting(storeId, K_LAST_CHECK, Instant.now().toString(), "Last successful cloud licence check");
            saveSetting(storeId, "license_sync_status", "CLOUD_SYNCED", "Synced with EL GOLEA CLOUD");
            // A signed DeveloperCenter token would shadow the local mirror
            // in getLicenseStatus: drop it only when it is invalid or ends
            // before the cloud licence, so the annual extension shows.
            String token = getSetting(storeId, K_TOKEN).orElse(null);
            if (token != null && !token.isBlank()) {
                LicenseClaims claims = verifier.tryVerify(token);
                if (claims == null || claims.expiresAt() == null
                        || claims.expiresAt().isBefore(cloud.endsAt())) {
                    saveSetting(storeId, K_TOKEN, "", "Superseded by EL GOLEA CLOUD licence");
                }
            }
            log.info("[CLOUD-LICENSE] Store {} licence updated from cloud: plan={} expires={}",
                    storeId, plan, cloud.endsAt());
            return true;
        }
        if (isExplicitlyClosed(cloud)) {
            if (hasProtectedLocalPlan(storeId) || hasValidSignedToken(storeId)) {
                log.info("[CLOUD-LICENSE] Cloud says {} but a protected/signed licence stands; kept", eff);
                return true;
            }
            // Explicit cloud verdict: close locally. localTrialStatus derives
            // expiry from K_EXPIRES, so a revoked licence with a future
            // endsAt is closed by expiring it now.
            Instant ends = cloud.endsAt() != null && cloud.endsAt().isBefore(Instant.now())
                    ? cloud.endsAt() : Instant.now();
            saveSetting(storeId, K_CLOUD_KEY, key, "EL GOLEA CLOUD local key (never displayed)");
            saveSetting(storeId, K_LOCAL_TRIAL, "true", "Local licence mirrored from EL GOLEA CLOUD");
            saveSetting(storeId, K_STATUS, eff.equals("suspended") ? "SUSPENDED" : "EXPIRED",
                    "Cloud licence status");
            saveSetting(storeId, K_EXPIRES, ends.toString(), "Cloud licence expiry");
            saveSetting(storeId, K_LAST_CHECK, Instant.now().toString(), "Last successful cloud licence check");
            saveSetting(storeId, "license_sync_status", "CLOUD_SYNCED", "Synced with EL GOLEA CLOUD");
            log.info("[CLOUD-LICENSE] Store {} licence closed by cloud verdict: {}", storeId, eff);
            return true;
        }
        // Unknown/invalid key or a status we do not recognise: never close
        // or shorten a local licence on an answer we cannot interpret.
        log.warn("[CLOUD-LICENSE] Cloud answer not applied (valid={} status={}); local licence kept",
                cloud.valid(), eff);
        return false;
    }

    private static boolean isExplicitlyClosed(ElGoleaCloudClient.CloudLicense cloud) {
        String eff = cloud.effective();
        return eff.equals("expired") || eff.equals("revoked")
                || eff.equals("suspended") || eff.equals("cancelled") || eff.equals("canceled");
    }

    /** Founder/lifetime installs are never downgraded by a cloud answer. */
    private boolean hasProtectedLocalPlan(UUID storeId) {
        String plan = getSetting(storeId, K_PLAN).orElse("");
        Instant exp = parseInstant(getSetting(storeId, K_EXPIRES).orElse(null));
        return ("FOUNDER".equalsIgnoreCase(plan) || "PRO_LIFETIME".equalsIgnoreCase(plan))
                && (exp == null || exp.isAfter(Instant.now()));
    }

    private boolean hasValidSignedToken(UUID storeId) {
        String token = getSetting(storeId, K_TOKEN).orElse(null);
        if (token == null || token.isBlank()) return false;
        LicenseClaims claims = verifier.tryVerify(token);
        return claims != null && !claims.isExpired() && !claims.isSuspended();
    }

    /**
     * The cloud local key for this install: activation-key.txt left by the
     * personalised installer wins (it is the customer's current key), else
     * the key stored when he typed it in the activation field. A file key
     * is persisted on first sight so refresh survives the file being moved.
     * Never logged.
     */
    private String findCloudKey(UUID storeId) {
        String fromFile = readActivationKeyFile();
        if (fromFile != null) {
            if (!fromFile.equals(getSetting(storeId, K_CLOUD_KEY).orElse(null))) {
                saveSetting(storeId, K_CLOUD_KEY, fromFile, "EL GOLEA CLOUD local key (never displayed)");
            }
            return fromFile;
        }
        String stored = getSetting(storeId, K_CLOUD_KEY).orElse(null);
        return stored != null && !stored.isBlank() ? stored.trim() : null;
    }

    Path activationKeyFile() {
        if (activationKeyPathOverride != null && !activationKeyPathOverride.isBlank()) {
            return Path.of(activationKeyPathOverride.trim());
        }
        if (provisioningPathOverride != null && !provisioningPathOverride.isBlank()) {
            Path sibling = Path.of(provisioningPathOverride.trim()).getParent();
            if (sibling != null) return sibling.resolve("activation-key.txt");
        }
        String localAppData = System.getenv("LOCALAPPDATA");
        Path base = (localAppData != null && !localAppData.isBlank())
                ? Path.of(localAppData)
                : Path.of(System.getProperty("user.home"), "AppData", "Local");
        return base.resolve("ELGOLEA").resolve("phonepro").resolve("activation-key.txt");
    }

    private String readActivationKeyFile() {
        try {
            Path file = activationKeyFile();
            if (!Files.isRegularFile(file)) return null;
            String content = Files.readString(file, StandardCharsets.UTF_8);
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("ELG-PHONE-[A-Za-z0-9-]+", java.util.regex.Pattern.CASE_INSENSITIVE)
                    .matcher(content);
            if (m.find()) return m.group().toUpperCase();
            for (String line : content.split("\\R")) {
                String t = line.trim();
                if (!t.isBlank()) return t;
            }
            return null;
        } catch (Exception e) {
            log.warn("[CLOUD-LICENSE] Could not read activation key file: {}", e.getMessage());
            return null;
        }
    }

    private static String deviceLabel() {
        String name = System.getenv("COMPUTERNAME");
        return name != null && !name.isBlank() ? name : "PhonePro";
    }

    // =====================================================================
    //  IDENTIFIERS
    // =====================================================================

    public synchronized String getOrCreateInstallationId(UUID storeId) {
        return getSetting(storeId, K_INSTALLATION).orElseGet(() -> {
            String newId = "INST-PP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase();
            saveSetting(storeId, K_INSTALLATION, newId, "PhonePro unique installation identifier");
            return newId;
        });
    }

    /**
     * Windows MachineGuid based device id, falling back to a hashed machine name.
     * The old implementation hashed COMPUTERNAME+USERNAME, which is trivially spoofed.
     */
    public String getDeviceId() {
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("win")) {
            try {
                Process p = new ProcessBuilder("reg", "query",
                        "HKLM\\SOFTWARE\\Microsoft\\Cryptography", "/v", "MachineGuid")
                        .redirectErrorStream(true).start();
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        if (line.contains("MachineGuid")) {
                            String[] parts = line.trim().split("\\s{2,}");
                            String guid = parts[parts.length - 1].trim();
                            if (!guid.isEmpty()) return "HW-" + sha256Short(guid);
                        }
                    }
                }
            } catch (Exception e) {
                log.debug("MachineGuid lookup failed: {}", e.getMessage());
            }
        }
        String seed = System.getenv().getOrDefault("COMPUTERNAME", "PC") + "|"
                + System.getProperty("os.arch", "") + "|"
                + System.getProperty("user.name", "user");
        return "HW-" + sha256Short(seed);
    }

    private static String sha256Short(String input) {
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", h[i]));
            return sb.toString().toUpperCase();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode()).toUpperCase();
        }
    }

    // =====================================================================
    //  REGISTRATION (kept for compatibility with AuthController)
    // =====================================================================

    @Transactional
    public Store completeRegistration(UUID storeId, TrialRegistrationDto req, String encodedPassword) {
        Store store = storeRepository.findById(storeId).orElseGet(() -> {
            Store s = new Store();
            s.setId(storeId);
            s.setCode("MAIN");
            return s;
        });
        store.setName(req.getStoreName());
        store.setPhone(req.getPhone());
        store.setAddress(req.getAddress());
        store.setStateWilaya(req.getWilaya() != null ? req.getWilaya() : "Algeria");
        store.setActive(true);
        Store saved = storeRepository.save(store);

        saveSetting(storeId, K_STORE_NAME, req.getStoreName(), "Store name");
        saveSetting(storeId, K_OWNER, req.getOwnerName(), "Owner name");
        saveSetting(storeId, K_PHONE, req.getPhone(), "Registered phone");
        saveSetting(storeId, K_EMAIL, req.getEmail(), "Registered email");
        if (req.getWilaya() != null) saveSetting(storeId, K_WILAYA, req.getWilaya(), "Wilaya");

        return saved;
    }

    // =====================================================================
    //  SETTINGS
    // =====================================================================

    public Optional<String> getSetting(UUID storeId, String key) {
        return settingRepository.findByStoreIdAndSettingKey(storeId, key)
                .map(SystemSetting::getSettingValue);
    }

    public void saveSetting(UUID storeId, String key, String value, String desc) {
        SystemSetting setting = settingRepository.findByStoreIdAndSettingKey(storeId, key)
                .orElseGet(() -> SystemSetting.builder()
                        .storeId(storeId)
                        .settingKey(key)
                        .build());
        setting.setSettingValue(value);
        setting.setDescription(desc);
        setting.setUpdatedAt(Instant.now());
        settingRepository.save(setting);
    }

    private static Instant parseInstant(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return Instant.parse(value);
        } catch (Exception e) {
            return null;
        }
    }

    /** Scheduled entry point (see LicenceScheduler). */
    public void refreshAllStores() {
        for (Store store : storeRepository.findAll()) {
            try {
                refreshIfNeeded(store.getId());
            } catch (Exception e) {
                log.warn("[LICENSE] Heartbeat failed for store {}: {}", store.getId(), e.getMessage());
            }
        }
    }
}
