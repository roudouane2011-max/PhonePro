package com.phonepro.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.phonepro.controller.AuthController;
import com.phonepro.domain.model.Store;
import com.phonepro.domain.model.SystemSetting;
import com.phonepro.domain.model.User;
import com.phonepro.domain.repository.StoreRepository;
import com.phonepro.domain.repository.SystemSettingRepository;
import com.phonepro.domain.repository.UserRepository;
import com.phonepro.dto.AuthResponseDto;
import com.phonepro.security.JwtService;
import com.phonepro.security.LicenseTokenVerifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Direct entry: the personalised EL GOLEA installer leaves provisioning.json;
 * the owner must enter with his own data and no local login card, an
 * existing account must never be overwritten, and a corrupt/foreign file
 * must never break startup or desktop entry. Fictional data only.
 */
class ProvisioningServiceTest {

    static final String SECRET = "test-desktop-secret";

    /** In-memory fakes behind the repository interfaces. */
    static class Fixture {
        final List<User> users = new ArrayList<>();
        final List<Store> stores = new ArrayList<>();
        final Map<String, SystemSetting> settings = new HashMap<>();
        final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        final LicensingService licensing;
        final ProvisioningService provisioning;
        final AuthController controller;
        final Path file;

        Fixture(Path dir) {
            this.file = dir.resolve("provisioning.json");

            UserRepository userRepo = mock(UserRepository.class);
            when(userRepo.count()).thenAnswer(inv -> (long) users.size());
            when(userRepo.findAll()).thenAnswer(inv -> new ArrayList<>(users));
            when(userRepo.save(any(User.class))).thenAnswer(inv -> {
                User u = inv.getArgument(0);
                if (u.getId() == null) u.setId(UUID.randomUUID());
                if (!users.contains(u)) users.add(u);
                return u;
            });

            StoreRepository storeRepo = mock(StoreRepository.class);
            when(storeRepo.findAll()).thenAnswer(inv -> new ArrayList<>(stores));
            when(storeRepo.findById(any())).thenAnswer(inv ->
                    stores.stream().filter(s -> s.getId().equals(inv.getArgument(0))).findFirst());
            when(storeRepo.save(any(Store.class))).thenAnswer(inv -> {
                Store s = inv.getArgument(0);
                if (s.getId() == null) s.setId(UUID.randomUUID());
                if (!stores.contains(s)) stores.add(s);
                return s;
            });

            SystemSettingRepository settingRepo = mock(SystemSettingRepository.class);
            when(settingRepo.findByStoreIdAndSettingKey(any(), anyString())).thenAnswer(inv ->
                    Optional.ofNullable(settings.get(inv.getArgument(0) + "|" + inv.getArgument(1))));
            when(settingRepo.save(any(SystemSetting.class))).thenAnswer(inv -> {
                SystemSetting s = inv.getArgument(0);
                settings.put(s.getStoreId() + "|" + s.getSettingKey(), s);
                return s;
            });

            licensing = new LicensingService(settingRepo, storeRepo,
                    mock(DeveloperCenterClient.class), mock(LicenseTokenVerifier.class));
            provisioning = new ProvisioningService(userRepo, storeRepo, licensing, encoder, new ObjectMapper());
            ReflectionTestUtils.setField(provisioning, "provisioningPathOverride", file.toString());

            JwtService jwt = mock(JwtService.class);
            when(jwt.issueAccess(any())).thenReturn("access-token");
            when(jwt.issueRefresh(any())).thenReturn("refresh-token");
            when(jwt.getAccessTtlSeconds()).thenReturn(900L);
            controller = new AuthController(licensing, mock(EmailVerificationService.class),
                    userRepo, storeRepo, encoder, jwt, provisioning);
            ReflectionTestUtils.setField(controller, "desktopLocalSecret", SECRET);
        }

        void writeFile(String json) throws Exception {
            Files.writeString(file, json);
        }

        MockHttpServletRequest desktopRequest() {
            MockHttpServletRequest r = new MockHttpServletRequest();
            r.setRemoteAddr("127.0.0.1");
            r.addHeader("X-Desktop-Secret", SECRET);
            return r;
        }
    }

    static String provisioningJson(String kind, String licenseEndsAtJson) {
        return """
                {"v":1,"programId":"phonepro","customerName":"زبون تجريبي","ownerName":"مالك تجريبي",
                 "email":"Owner@Example.dz","phone":"0550000000","storeName":"محل تجريبي",
                 "licenseEndsAt":%s,"licenseKind":"%s","issuedAt":"2026-12-29T10:00:00Z"}
                """.formatted(licenseEndsAtJson, kind);
    }

    @Test
    void provisionsFromFileThenDesktopAutoLoginSucceeds(@TempDir Path dir) throws Exception {
        Fixture f = new Fixture(dir);
        Instant ends = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        f.writeFile(provisioningJson("trial", "\"" + ends + "\""));

        ResponseEntity<AuthResponseDto> res = f.controller.getLocalDesktopToken(f.desktopRequest());

        assertEquals(200, res.getStatusCode().value());
        AuthResponseDto body = res.getBody();
        assertNotNull(body);
        assertTrue(body.isSuccess());
        assertEquals("access-token", body.getToken());
        assertEquals("owner@example.dz", body.getUsername());
        assertEquals("مالك تجريبي", body.getFullName());
        assertEquals("محل تجريبي", body.getStoreName());
        assertNotNull(body.getLicense());
        assertTrue(body.getLicense().isRegistered());
        assertFalse(body.getLicense().isExpired());
        assertTrue(body.getLicense().isTrialActive());
        assertEquals(ends, body.getLicense().getExpiresAt());
        assertEquals("مالك تجريبي", body.getLicense().getOwnerName());
        assertEquals("0550000000", body.getLicense().getPhone());
        assertEquals("owner@example.dz", body.getLicense().getEmail());

        assertEquals(1, f.users.size());
        User owner = f.users.get(0);
        assertTrue(owner.isActive());
        assertTrue(owner.getPasswordHash().startsWith("$2"));
        assertFalse(f.encoder.matches("", owner.getPasswordHash()));
        assertFalse(f.encoder.matches("123456", owner.getPasswordHash()));

        assertEquals(1, f.stores.size());
        assertEquals("محل تجريبي", f.stores.get(0).getName());
        assertEquals("0550000000", f.stores.get(0).getPhone());
        assertEquals("", f.stores.get(0).getAddress());

        assertTrue(f.licensing.isLicenceUsable(f.stores.get(0).getId()));
        assertFalse(Files.exists(f.file), "provisioning file must be consumed");
        assertTrue(Files.exists(dir.resolve("provisioning.consumed.json")));

        // Second entry: still succeeds, still exactly one user.
        assertEquals(200, f.controller.getLocalDesktopToken(f.desktopRequest()).getStatusCode().value());
        assertEquals(1, f.users.size());
    }

    @Test
    void existingUserIsNeverOverwritten(@TempDir Path dir) throws Exception {
        Fixture f = new Fixture(dir);
        Store store = new Store();
        store.setId(UUID.randomUUID());
        store.setCode("MAIN");
        store.setName("محل قديم");
        store.setAddress("عنوان قديم");
        f.stores.add(store);
        User existing = new User();
        existing.setStore(store);
        existing.setUsername("existing-owner");
        existing.setFullName("المالك الحالي");
        existing.setActive(true);
        f.users.add(existing);
        f.writeFile(provisioningJson("trial", "\"" + Instant.now().plus(7, ChronoUnit.DAYS) + "\""));

        assertFalse(f.provisioning.provisionIfNeeded());

        assertEquals(1, f.users.size());
        assertEquals("existing-owner", f.users.get(0).getUsername());
        assertEquals("محل قديم", f.stores.get(0).getName());
        assertEquals("عنوان قديم", f.stores.get(0).getAddress());
        assertFalse(Files.exists(f.file), "refused file is set aside, not retried");
        assertTrue(Files.exists(dir.resolve("provisioning.ignored.json")));
    }

    @Test
    void corruptFileDoesNotBreakAnything(@TempDir Path dir) throws Exception {
        Fixture f = new Fixture(dir);
        f.writeFile("{not json at all");

        assertFalse(f.provisioning.provisionIfNeeded());
        assertEquals(0, f.users.size());
        // Desktop entry answers honestly (no user), it does not blow up.
        assertEquals(404, f.controller.getLocalDesktopToken(f.desktopRequest()).getStatusCode().value());
    }

    @Test
    void otherProgramFileIsIgnored(@TempDir Path dir) throws Exception {
        Fixture f = new Fixture(dir);
        f.writeFile(provisioningJson("trial", "\"" + Instant.now().plus(7, ChronoUnit.DAYS) + "\"")
                .replace("\"phonepro\"", "\"clinicpro\""));

        assertFalse(f.provisioning.provisionIfNeeded());
        assertEquals(0, f.users.size());
        assertTrue(Files.exists(f.file));
    }

    @Test
    void founderWithoutDateGetsOneYear(@TempDir Path dir) throws Exception {
        Fixture f = new Fixture(dir);
        f.writeFile(provisioningJson("founder", "null"));
        Instant before = Instant.now();

        assertTrue(f.provisioning.provisionIfNeeded());

        var status = f.licensing.getLicenseStatus(f.stores.get(0).getId());
        assertEquals("FOUNDER", status.getPlan());
        assertFalse(status.isTrialActive());
        assertFalse(status.isExpired());
        assertTrue(status.getExpiresAt().isAfter(before.plus(364, ChronoUnit.DAYS)));
        assertTrue(status.getExpiresAt().isBefore(before.plus(366, ChronoUnit.DAYS)));
        assertTrue(f.licensing.isLicenceUsable(f.stores.get(0).getId()));
    }

    @Test
    void paidLicenceIsUsableUntilItsDate(@TempDir Path dir) throws Exception {
        Fixture f = new Fixture(dir);
        Instant ends = Instant.now().plus(365, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        f.writeFile(provisioningJson("paid", "\"" + ends + "\""));

        assertTrue(f.provisioning.provisionIfNeeded());

        var status = f.licensing.getLicenseStatus(f.stores.get(0).getId());
        assertEquals("PRO_365_DAYS", status.getPlan());
        assertFalse(status.isTrialActive());
        assertEquals(ends, status.getExpiresAt());
        assertTrue(f.licensing.isLicenceUsable(f.stores.get(0).getId()));
    }

    @Test
    void seededFreshDatabaseStillProvisionsOwner(@TempDir Path dir) throws Exception {
        // The exact field defect: every fresh database ships with the V2
        // seed users admin + technicien, so provisioning must not treat
        // their presence as an existing real account.
        Fixture f = new Fixture(dir);
        Store store = new Store();
        store.setId(ProvisioningService.DEFAULT_STORE_ID);
        store.setCode("MAIN");
        store.setName("PhonePro Flagship Store");
        store.setAddress("Rue de la Liberte");
        f.stores.add(store);
        User admin = new User();
        admin.setId(UUID.fromString("00000000-0000-0000-0000-000000000001"));
        admin.setStore(store); admin.setUsername("admin");
        admin.setFullName("Admin Responsable"); admin.setActive(true);
        User tech = new User();
        tech.setId(UUID.fromString("00000000-0000-0000-0000-000000000002"));
        tech.setStore(store); tech.setUsername("technicien");
        tech.setFullName("Fouad Expert"); tech.setActive(true);
        f.users.add(admin); f.users.add(tech);
        f.writeFile(provisioningJson("trial", "\"" + Instant.now().plus(7, ChronoUnit.DAYS) + "\""));

        ResponseEntity<AuthResponseDto> res = f.controller.getLocalDesktopToken(f.desktopRequest());

        assertEquals(200, res.getStatusCode().value());
        assertEquals("owner@example.dz", res.getBody().getUsername(),
                "direct entry must open as the customer, not the seed admin");
        assertEquals(3, f.users.size(), "seed users stay, owner is added");
        assertEquals("محل تجريبي", f.stores.get(0).getName());
        assertEquals("", f.stores.get(0).getAddress());
        assertFalse(Files.exists(f.file));
        assertTrue(Files.exists(dir.resolve("provisioning.consumed.json")));
    }

    @Test
    void matchedExistingOwnerGetsLicenceRefreshOnly(@TempDir Path dir) throws Exception {
        Fixture f = new Fixture(dir);
        Store store = new Store();
        store.setId(UUID.randomUUID()); store.setCode("MAIN");
        store.setName("محلي الحقيقي"); store.setAddress("عنواني الحقيقي");
        f.stores.add(store);
        User owner = new User();
        owner.setId(UUID.randomUUID()); owner.setStore(store);
        owner.setUsername("owner@example.dz"); owner.setEmail("owner@example.dz");
        owner.setFullName("اسمي الحقيقي"); owner.setActive(true);
        f.users.add(owner);
        Instant ends = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        f.writeFile(provisioningJson("trial", "\"" + ends + "\""));

        assertTrue(f.provisioning.provisionIfNeeded());

        assertEquals(1, f.users.size());
        assertEquals("اسمي الحقيقي", f.users.get(0).getFullName());
        assertEquals("محلي الحقيقي", f.stores.get(0).getName());
        assertEquals("عنواني الحقيقي", f.stores.get(0).getAddress());
        assertEquals(ends, f.licensing.getLicenseStatus(store.getId()).getExpiresAt());
        assertEquals(200, f.controller.getLocalDesktopToken(f.desktopRequest()).getStatusCode().value());
    }
}
