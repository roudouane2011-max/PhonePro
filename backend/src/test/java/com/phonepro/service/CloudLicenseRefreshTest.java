package com.phonepro.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.phonepro.domain.model.Store;
import com.phonepro.domain.model.SystemSetting;
import com.phonepro.domain.repository.StoreRepository;
import com.phonepro.domain.repository.SystemSettingRepository;
import com.phonepro.dto.LicenseStatusDto;
import com.phonepro.security.LicenseTokenVerifier;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 1.3.9: trial -> annual conversion in the EL GOLEA CLOUD store must reach
 * the installed PhonePro on its next connected opening, with no reinstall.
 * The cloud is always mocked (mock client / local HTTP server) — never
 * production. Fictional key only.
 */
class CloudLicenseRefreshTest {

    static final String KEY = "ELG-PHONE-TEST-0000-1111";
    static final UUID STORE = UUID.fromString("a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d");

    static class Fixture {
        final Map<String, SystemSetting> settings = new HashMap<>();
        final LicensingService licensing;
        final ElGoleaCloudClient cloud = mock(ElGoleaCloudClient.class);
        final Path keyFile;

        Fixture(Path dir) {
            this.keyFile = dir.resolve("activation-key.txt");
            SystemSettingRepository settingRepo = mock(SystemSettingRepository.class);
            when(settingRepo.findByStoreIdAndSettingKey(any(), anyString())).thenAnswer(inv ->
                    Optional.ofNullable(settings.get(inv.getArgument(0) + "|" + inv.getArgument(1))));
            when(settingRepo.save(any(SystemSetting.class))).thenAnswer(inv -> {
                SystemSetting s = inv.getArgument(0);
                settings.put(s.getStoreId() + "|" + s.getSettingKey(), s);
                return s;
            });
            StoreRepository storeRepo = mock(StoreRepository.class);
            when(storeRepo.findAll()).thenReturn(List.of(Store.builder().id(STORE).build()));

            licensing = new LicensingService(settingRepo, storeRepo,
                    mock(DeveloperCenterClient.class), mock(LicenseTokenVerifier.class));
            licensing.setCloudClient(cloud);
            ReflectionTestUtils.setField(licensing, "activationKeyPathOverride", keyFile.toString());
        }

        /** Local licence as provisioning leaves it for a 7-day trial. */
        void localTrial(Instant ends) {
            licensing.saveSetting(STORE, LicensingService.K_LOCAL_TRIAL, "true", "t");
            licensing.saveSetting(STORE, LicensingService.K_PLAN, "TRIAL", "t");
            licensing.saveSetting(STORE, LicensingService.K_STATUS, "ACTIVE", "t");
            licensing.saveSetting(STORE, LicensingService.K_EXPIRES, ends.toString(), "t");
        }

        void cloudAnswers(ElGoleaCloudClient.CloudLicense answer) {
            when(cloud.verifyLocalKey(eq(KEY), anyString(), anyString()))
                    .thenReturn(Optional.ofNullable(answer));
        }
    }

    @Test
    void annualAnswerExtendsTrialWithoutReinstall(@TempDir Path dir) throws Exception {
        Fixture f = new Fixture(dir);
        Files.writeString(f.keyFile, KEY + "\n");
        Instant trialEnds = Instant.now().plus(3, ChronoUnit.DAYS);
        Instant annualEnds = Instant.now().plus(365, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        f.localTrial(trialEnds);
        f.cloudAnswers(new ElGoleaCloudClient.CloudLicense(true, "active", "active", annualEnds));

        assertTrue(f.licensing.refreshCloudLicense(STORE));

        LicenseStatusDto s = f.licensing.getLicenseStatus(STORE);
        assertEquals("PRO_365_DAYS", s.getPlan());
        assertEquals("ACTIVE", s.getStatus());
        assertFalse(s.isExpired());
        assertFalse(s.isTrialActive());
        assertEquals(annualEnds, s.getExpiresAt());
        assertTrue(f.licensing.isLicenceUsable(STORE));
    }

    @Test
    void offlineKeepsLocalLicenceExactly(@TempDir Path dir) throws Exception {
        Fixture f = new Fixture(dir);
        Files.writeString(f.keyFile, KEY);
        Instant trialEnds = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        f.localTrial(trialEnds);
        f.cloudAnswers(null); // unreachable

        assertFalse(f.licensing.refreshCloudLicense(STORE));

        LicenseStatusDto s = f.licensing.getLicenseStatus(STORE);
        assertEquals("TRIAL", s.getPlan());
        assertTrue(s.isTrialActive());
        assertEquals(trialEnds, s.getExpiresAt());
    }

    @Test
    void explicitExpiredAnswerClosesLicence(@TempDir Path dir) throws Exception {
        Fixture f = new Fixture(dir);
        Files.writeString(f.keyFile, KEY);
        f.localTrial(Instant.now().plus(3, ChronoUnit.DAYS));
        Instant ended = Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        f.cloudAnswers(new ElGoleaCloudClient.CloudLicense(false, "expired", "expired", ended));

        assertTrue(f.licensing.refreshCloudLicense(STORE));

        LicenseStatusDto s = f.licensing.getLicenseStatus(STORE);
        assertTrue(s.isExpired());
        assertEquals("EXPIRED", s.getStatus());
        assertFalse(f.licensing.isLicenceUsable(STORE));
    }

    @Test
    void unknownKeyAnswerNeverClosesLocalLicence(@TempDir Path dir) throws Exception {
        Fixture f = new Fixture(dir);
        Files.writeString(f.keyFile, KEY);
        Instant trialEnds = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        f.localTrial(trialEnds);
        f.cloudAnswers(new ElGoleaCloudClient.CloudLicense(false, "not_found", "not_found", null));

        assertFalse(f.licensing.refreshCloudLicense(STORE));
        assertEquals(trialEnds, f.licensing.getLicenseStatus(STORE).getExpiresAt());
        assertTrue(f.licensing.getLicenseStatus(STORE).isTrialActive());
    }

    @Test
    void syncLicenseAndPeriodicRefreshPickUpAnnual(@TempDir Path dir) throws Exception {
        Fixture f = new Fixture(dir);
        Files.writeString(f.keyFile, KEY);
        f.localTrial(Instant.now().minus(1, ChronoUnit.DAYS)); // trial already over
        Instant annualEnds = Instant.now().plus(365, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        f.cloudAnswers(new ElGoleaCloudClient.CloudLicense(true, "trial", "active", annualEnds));

        LicenseStatusDto s = f.licensing.syncFromDeveloperCenter(STORE);
        assertEquals("PRO_365_DAYS", s.getPlan());
        assertFalse(s.isExpired());

        // Periodic path: back to an expired trial, refreshIfNeeded extends.
        f.localTrial(Instant.now().minus(1, ChronoUnit.DAYS));
        f.licensing.refreshIfNeeded(STORE);
        assertEquals("PRO_365_DAYS", f.licensing.getLicenseStatus(STORE).getPlan());
    }

    @Test
    void typedCloudKeyActivatesAndIsKeptForLaterRefresh(@TempDir Path dir) {
        Fixture f = new Fixture(dir); // no key file: customer types the key
        Instant annualEnds = Instant.now().plus(365, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        f.cloudAnswers(new ElGoleaCloudClient.CloudLicense(true, "active", "active", annualEnds));

        LicensingService.ActivationResult r = f.licensing.activateProLicense(STORE, " " + KEY.toLowerCase() + " ");
        assertTrue(r.success(), r.message());
        assertEquals("PRO_365_DAYS", r.status().getPlan());
        // Stored for the next refresh; the status DTO never carries the key.
        assertEquals(KEY, f.licensing.getSetting(STORE, LicensingService.K_CLOUD_KEY).orElse(null));
    }

    @Test
    void typedCloudKeyOfflineOrInvalidGrantsNothing(@TempDir Path dir) {
        Fixture f = new Fixture(dir);
        f.cloudAnswers(null);
        assertFalse(f.licensing.activateProLicense(STORE, KEY).success());
        assertFalse(f.licensing.getLicenseStatus(STORE).isRegistered());

        f.cloudAnswers(new ElGoleaCloudClient.CloudLicense(false, "not_found", "not_found", null));
        assertFalse(f.licensing.activateProLicense(STORE, KEY).success());
        assertFalse(f.licensing.getLicenseStatus(STORE).isRegistered());
    }

    @Test
    void founderLicenceIsNotDowngradedByCloud(@TempDir Path dir) throws Exception {
        Fixture f = new Fixture(dir);
        Files.writeString(f.keyFile, KEY);
        Instant founderEnds = Instant.now().plus(365, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        licensingSave(f, "FOUNDER", founderEnds);
        f.cloudAnswers(new ElGoleaCloudClient.CloudLicense(true, "trial", "trial",
                Instant.now().plus(7, ChronoUnit.DAYS)));

        assertTrue(f.licensing.refreshCloudLicense(STORE));
        LicenseStatusDto s = f.licensing.getLicenseStatus(STORE);
        assertEquals("FOUNDER", s.getPlan());
        assertEquals(founderEnds, s.getExpiresAt());
    }

    private static void licensingSave(Fixture f, String plan, Instant ends) {
        f.licensing.saveSetting(STORE, LicensingService.K_LOCAL_TRIAL, "true", "t");
        f.licensing.saveSetting(STORE, LicensingService.K_PLAN, plan, "t");
        f.licensing.saveSetting(STORE, LicensingService.K_STATUS, "ACTIVE", "t");
        f.licensing.saveSetting(STORE, LicensingService.K_EXPIRES, ends.toString(), "t");
    }

    /** Real HTTP against a local mock server: request shape + parsing. */
    @Test
    void clientPostsVerifyLocalKeyAndParsesAnswer() throws Exception {
        AtomicReference<String> seenBody = new AtomicReference<>();
        AtomicReference<String> seenPath = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            seenPath.set(exchange.getRequestURI().getPath());
            seenBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] resp = ("{\"valid\":true,\"status\":\"active\",\"effectiveStatus\":\"active\","
                    + "\"endsAt\":\"2027-12-29T00:00:00Z\"}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });
        server.start();
        try {
            ElGoleaCloudClient client = new ElGoleaCloudClient(new ObjectMapper(),
                    "http://127.0.0.1:" + server.getAddress().getPort(), "1.3.9", 3);
            Optional<ElGoleaCloudClient.CloudLicense> r =
                    client.verifyLocalKey(KEY, "HW-TEST", "TEST-PC");
            assertTrue(r.isPresent());
            assertTrue(r.get().valid());
            assertEquals("active", r.get().effective());
            assertEquals(Instant.parse("2027-12-29T00:00:00Z"), r.get().endsAt());
            assertEquals("/api/storefront/licenses/verify-local-key", seenPath.get());
            assertTrue(seenBody.get().contains("\"programId\":\"phonepro\""), seenBody.get());
            assertTrue(seenBody.get().contains("\"localKey\":\"" + KEY + "\""), seenBody.get());
            assertTrue(seenBody.get().contains("\"deviceFingerprint\":\"HW-TEST\""), seenBody.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void clientOfflineReturnsEmpty() {
        ElGoleaCloudClient client = new ElGoleaCloudClient(new ObjectMapper(),
                "http://127.0.0.1:1", "1.3.9", 2);
        assertTrue(client.verifyLocalKey(KEY, "HW-TEST", "TEST-PC").isEmpty());
    }
}
