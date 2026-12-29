package com.phonepro.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.phonepro.domain.model.Store;
import com.phonepro.domain.model.User;
import com.phonepro.domain.repository.StoreRepository;
import com.phonepro.domain.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.UUID;

/**
 * Direct entry for the personalised EL GOLEA installer.
 *
 * The installer writes %LOCALAPPDATA%\ELGOLEA\phonepro\provisioning.json
 * (no secrets in it):
 *   {v:1, programId:'phonepro', customerName, ownerName, email, phone,
 *    storeName, licenseEndsAt, licenseKind:'trial'|'paid'|'founder', issuedAt}
 *
 * On startup, and again when the desktop launcher asks for its local token,
 * this service consumes that file when the local database is still in its
 * seeded state (no user, or only the two V2 seed users admin/technicien
 * that every fresh database ships with): it creates/updates the store
 * (name + phone, address left empty for the owner to fill from Settings),
 * creates the owner user with an unusable random password (entry is the
 * desktop auto-login, not a typed password), and writes the local licence
 * settings so the desktop token and LicensingService.isLicenceUsable both
 * succeed until licenseEndsAt (a founder file without a date gets one
 * year from now). When the provisioning identity already matches a local
 * user, only the licence settings and the owner marker are refreshed.
 *
 * Hard rules:
 *  - an existing real account is never overwritten or deleted; the seed
 *    users stay untouched beside the provisioned owner.
 *  - a corrupt file or another program's file is ignored, never breaks boot.
 *  - after consumption the file is renamed provisioning.consumed.json;
 *    a file refused because a real, different account exists is renamed
 *    provisioning.ignored.json so it is not retried on every launch.
 *
 * ELGOLEA_PROVISIONING_PATH overrides the file location (tests).
 */
@Service
@org.springframework.core.annotation.Order(1) // before the cloud licence check (@Order(2))
public class ProvisioningService implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ProvisioningService.class);

    static final UUID DEFAULT_STORE_ID =
            UUID.fromString("a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d");

    private final UserRepository userRepository;
    private final StoreRepository storeRepository;
    private final LicensingService licensingService;
    private final PasswordEncoder passwordEncoder;
    private final ObjectMapper objectMapper;

    @Value("${ELGOLEA_PROVISIONING_PATH:}")
    private String provisioningPathOverride;

    public ProvisioningService(UserRepository userRepository,
                               StoreRepository storeRepository,
                               LicensingService licensingService,
                               PasswordEncoder passwordEncoder,
                               ObjectMapper objectMapper) {
        this.userRepository = userRepository;
        this.storeRepository = storeRepository;
        this.licensingService = licensingService;
        this.passwordEncoder = passwordEncoder;
        this.objectMapper = objectMapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        provisionIfNeeded();
    }

    Path provisioningFile() {
        if (provisioningPathOverride != null && !provisioningPathOverride.isBlank()) {
            return Path.of(provisioningPathOverride.trim());
        }
        String localAppData = System.getenv("LOCALAPPDATA");
        Path base = (localAppData != null && !localAppData.isBlank())
                ? Path.of(localAppData)
                : Path.of(System.getProperty("user.home"), "AppData", "Local");
        return base.resolve("ELGOLEA").resolve("phonepro").resolve("provisioning.json");
    }

    /**
     * Consume the provisioning file if present and the install is still
     * empty. Returns true only when a store+owner were provisioned.
     * Never throws: provisioning must not break startup or desktop entry.
     */
    @Transactional
    public synchronized boolean provisionIfNeeded() {
        try {
            return doProvision();
        } catch (Exception e) {
            log.warn("[PROVISIONING] Ignored provisioning file: {}", e.getMessage());
            return false;
        }
    }

    private boolean doProvision() throws Exception {
        Path file = provisioningFile();
        if (!Files.isRegularFile(file)) {
            return false;
        }
        JsonNode root = objectMapper.readTree(Files.readString(file));
        if (root == null || !root.isObject()) {
            log.warn("[PROVISIONING] File is not a JSON object, ignored");
            return false;
        }
        if (root.path("v").asInt(0) != 1
                || !"phonepro".equalsIgnoreCase(text(root, "programId"))) {
            log.warn("[PROVISIONING] File is not a v1 phonepro provisioning file, ignored");
            return false;
        }
        String kind = text(root, "licenseKind").toLowerCase();
        if (kind.isBlank()) kind = "trial";
        if (!kind.equals("trial") && !kind.equals("paid") && !kind.equals("founder")) {
            log.warn("[PROVISIONING] Unknown licenseKind '{}', ignored", kind);
            return false;
        }
        String email = text(root, "email").toLowerCase();
        String phone = text(root, "phone");
        String username = !email.isBlank() ? email : phone;
        if (username.isBlank()) {
            log.warn("[PROVISIONING] No email or phone to use as username, ignored");
            return false;
        }
        String ownerName = firstNonBlank(text(root, "ownerName"), text(root, "customerName"),
                text(root, "storeName"), "PhonePro");
        String storeName = firstNonBlank(text(root, "storeName"), text(root, "customerName"),
                ownerName, "PhonePro");

        Instant expiresAt = parseInstant(root.get("licenseEndsAt"));
        if (expiresAt == null) {
            if (!kind.equals("founder")) {
                log.warn("[PROVISIONING] No usable licenseEndsAt for kind '{}', ignored", kind);
                return false;
            }
            expiresAt = Instant.now().plus(365, ChronoUnit.DAYS);
        }

        // ---- who already lives in this database? ----
        // Every fresh database is seeded with admin + technicien (V2 seed),
        // so "any user exists" must not block provisioning: only a real,
        // non-seed account that is not this customer does.
        java.util.List<User> existing = userRepository.findAll();
        User matched = existing.stream()
                .filter(u -> username.equalsIgnoreCase(u.getUsername())
                        || (!email.isBlank() && email.equalsIgnoreCase(u.getEmail())))
                .findFirst().orElse(null);
        boolean seedOnly = existing.stream().allMatch(ProvisioningService::isSeedUser);
        if (matched == null && !seedOnly) {
            log.warn("[PROVISIONING] A real local account already exists and does not "
                    + "match the provisioning identity; file set aside, nothing overwritten");
            renameAfterCommit(file, "provisioning.ignored.json");
            return false;
        }

        if (matched != null) {
            // Same customer already registered locally: refresh only the
            // licence + owner marker, never his account or store data.
            UUID storeId = matched.getStore() != null ? matched.getStore().getId() : DEFAULT_STORE_ID;
            writeLicenceSettings(storeId, kind, storeName, ownerName, phone, email, expiresAt);
            licensingService.saveSetting(storeId, LicensingService.K_PROVISIONED_OWNER,
                    matched.getUsername(), "Provisioned owner (direct entry)");
            renameConsumedAfterCommit(file);
            log.info("[PROVISIONING] Licence refreshed for existing owner={} kind={} until={}",
                    matched.getUsername(), kind, expiresAt);
            return true;
        }

        // ---- store: create or update the single local store ----
        Store store = storeRepository.findAll().stream().findFirst().orElseGet(() -> {
            Store s = new Store();
            s.setId(DEFAULT_STORE_ID);
            s.setCode("MAIN");
            s.setStateWilaya("Algeria");
            return s;
        });
        if (store.getCode() == null || store.getCode().isBlank()) store.setCode("MAIN");
        store.setName(storeName);
        store.setPhone(phone.isBlank() ? null : phone);
        store.setAddress(""); // owner completes it later from Settings
        store.setActive(true);
        store.setUpdatedAt(Instant.now());
        Store savedStore = storeRepository.save(store);
        UUID storeId = savedStore.getId();

        // ---- owner user with an unusable random password ----
        User user = new User();
        user.setStore(savedStore);
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(randomUnusablePassword()));
        user.setFullName(ownerName);
        user.setPhone(phone.isBlank() ? null : phone);
        user.setEmail(email.isBlank() ? null : email);
        user.setActive(true);
        userRepository.save(user);

        // ---- local licence settings (display + validity) ----
        writeLicenceSettings(storeId, kind, storeName, ownerName, phone, email, expiresAt);
        licensingService.saveSetting(storeId, LicensingService.K_PROVISIONED_OWNER,
                username, "Provisioned owner (direct entry)");

        renameConsumedAfterCommit(file);
        log.info("[PROVISIONING] Direct entry provisioned: store={} owner={} kind={} until={}",
                storeName, username, kind, expiresAt);
        return true;
    }

    /** The two users the V2 seed migration plants in every fresh database. */
    public static boolean isSeedUser(User u) {
        return u != null && u.getId() != null
                && (u.getId().toString().equals("00000000-0000-0000-0000-000000000001")
                || u.getId().toString().equals("00000000-0000-0000-0000-000000000002"));
    }

    private void writeLicenceSettings(UUID storeId, String kind, String storeName,
                                      String ownerName, String phone, String email,
                                      Instant expiresAt) {
        String plan = switch (kind) {
            case "paid" -> "PRO_365_DAYS";
            case "founder" -> "FOUNDER";
            default -> "TRIAL";
        };
        licensingService.saveSetting(storeId, LicensingService.K_STORE_NAME, storeName, "Store name (provisioned)");
        licensingService.saveSetting(storeId, LicensingService.K_OWNER, ownerName, "Owner name (provisioned)");
        licensingService.saveSetting(storeId, LicensingService.K_PHONE, phone, "Registered phone (provisioned)");
        licensingService.saveSetting(storeId, LicensingService.K_EMAIL, email, "Registered email (provisioned)");
        licensingService.saveSetting(storeId, LicensingService.K_LOCAL_TRIAL, "true", "Local licence granted by EL GOLEA provisioning");
        licensingService.saveSetting(storeId, LicensingService.K_PLAN, plan, "Provisioned licence plan");
        licensingService.saveSetting(storeId, LicensingService.K_STATUS,
                expiresAt.isAfter(Instant.now()) ? "ACTIVE" : "EXPIRED", "Provisioned licence status");
        licensingService.saveSetting(storeId, LicensingService.K_EXPIRES, expiresAt.toString(), "Provisioned licence expiry");
        licensingService.saveSetting(storeId, "license_sync_status", "PROVISIONED", "Provisioned by EL GOLEA installer");
        licensingService.getOrCreateInstallationId(storeId);
    }

    private void renameConsumedAfterCommit(Path file) {
        renameAfterCommit(file, "provisioning.consumed.json");
    }

    private void renameAfterCommit(Path file, String targetName) {
        Runnable rename = () -> {
            try {
                Path consumed = file.resolveSibling(targetName);
                Files.move(file, consumed, StandardCopyOption.REPLACE_EXISTING);
            } catch (Exception e) {
                log.warn("[PROVISIONING] Could not rename consumed file: {}", e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { rename.run(); }
            });
        } else {
            rename.run();
        }
    }

    private static String randomUnusablePassword() {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static String text(JsonNode root, String field) {
        JsonNode node = root.get(field);
        return node == null || node.isNull() ? "" : node.asText("").trim();
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v;
        }
        return "";
    }

    /** Accepts ISO instant / offset date-time / plain date / epoch millis. */
    static Instant parseInstant(JsonNode node) {
        if (node == null || node.isNull()) return null;
        if (node.isNumber()) {
            long v = node.asLong();
            return v > 10_000_000_000L ? Instant.ofEpochMilli(v) : Instant.ofEpochSecond(v);
        }
        String s = node.asText("").trim();
        if (s.isBlank()) return null;
        try { return Instant.parse(s); } catch (Exception ignored) {}
        try { return OffsetDateTime.parse(s).toInstant(); } catch (Exception ignored) {}
        try { return LocalDate.parse(s).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant(); }
        catch (Exception ignored) {}
        return null;
    }
}
