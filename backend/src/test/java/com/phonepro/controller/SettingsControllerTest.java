package com.phonepro.controller;

import com.phonepro.domain.model.Store;
import com.phonepro.domain.model.User;
import com.phonepro.domain.repository.StoreRepository;
import com.phonepro.domain.repository.UserRepository;
import com.phonepro.security.AuthPrincipal;
import com.phonepro.security.JwtService;
import com.phonepro.service.StoreSettingsService;
import com.phonepro.service.UsedPhoneService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Settings endpoints: OWNER enforcement mirrors SystemUpdateController, the
 * store profile only exposes the editable fields, and user management keeps
 * its guards (no self-deactivation, no owner deactivation, no cross-store
 * access, duplicate usernames rejected with 409 semantics).
 */
class SettingsControllerTest {

    private final StoreRepository storeRepository = mock(StoreRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final StoreSettingsService settingsService = mock(StoreSettingsService.class);
    private final UsedPhoneService usedPhoneService = mock(UsedPhoneService.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final SettingsController controller = new SettingsController(
            storeRepository, userRepository, settingsService, usedPhoneService, passwordEncoder);

    private final UUID storeId = UUID.randomUUID();
    private final UUID ownerId = UUID.randomUUID();
    private Store store;
    private final AuthPrincipal owner =
            new AuthPrincipal(ownerId, storeId, "0660000000", JwtService.ROLE_OWNER);
    private final AuthPrincipal technician =
            new AuthPrincipal(UUID.randomUUID(), storeId, "tech", JwtService.ROLE_TECHNICIAN);

    @BeforeEach
    void setUp() {
        store = Store.builder().id(storeId).code("PP-1").name("محل النور").build();
        ReflectionTestUtils.setField(controller, "serverPort", 8095);
        when(storeRepository.findById(storeId)).thenReturn(Optional.of(store));
    }

    // ------------------------------------------------------------------
    // OWNER enforcement
    // ------------------------------------------------------------------

    @Test
    void technicianIsRejectedEverywhere() {
        assertThrows(AccessDeniedException.class, () -> controller.getStore(technician));
        assertThrows(AccessDeniedException.class, () -> controller.getOptions(technician));
        assertThrows(AccessDeniedException.class, () -> controller.listUsers(technician));
        assertThrows(AccessDeniedException.class,
                () -> controller.createUser(technician, Map.of()));
        assertThrows(AccessDeniedException.class, () -> controller.connectionInfo(technician));
    }

    // ------------------------------------------------------------------
    // Store profile
    // ------------------------------------------------------------------

    @Test
    void storeProfileExposesEditableFieldsOnly() {
        Map<String, Object> view = controller.getStore(owner);
        assertEquals("محل النور", view.get("name"));
        assertEquals("PP-1", view.get("code"));
        assertTrue(view.containsKey("rcNumber"));
        assertTrue(view.containsKey("nif"));
        assertFalse(view.containsKey("active"));
    }

    @Test
    void storeUpdateIgnoresIdCodeAndActiveAndTrims() {
        when(storeRepository.save(any(Store.class))).thenAnswer(inv -> inv.getArgument(0));
        Map<String, Object> view = controller.updateStore(owner, Map.of(
                "name", "  محل النور الجديد  ",
                "phone", "0550112233",
                "address", "",
                "code", "HACKED",
                "active", "false"));
        assertEquals("محل النور الجديد", view.get("name"));
        assertEquals("0550112233", view.get("phone"));
        assertEquals(null, view.get("address"));
        assertEquals("PP-1", store.getCode());
        assertTrue(store.isActive());
    }

    @Test
    void storeUpdateRejectsBlankName() {
        assertThrows(IllegalArgumentException.class,
                () -> controller.updateStore(owner, Map.of("name", "   ")));
    }

    // ------------------------------------------------------------------
    // Options + preview + connection info
    // ------------------------------------------------------------------

    @Test
    void optionsDelegateToSettingsService() {
        when(settingsService.resolveAll(storeId)).thenReturn(Map.of("k", "v"));
        assertEquals("v", controller.getOptions(owner).get("k"));
        when(settingsService.saveAll(eq(storeId), any())).thenReturn(Map.of("k2", "v2"));
        assertEquals("v2", controller.updateOptions(owner, Map.of("k2", "v2")).get("k2"));
    }

    @Test
    void contractPreviewDelegatesWithDraftValues() {
        when(usedPhoneService.generateContractPreviewHtml(store, "بنود", "تذييل"))
                .thenReturn("<html>preview</html>");
        ResponseEntity<String> res = controller.contractPreview(owner,
                Map.of("clausesText", "بنود", "footerText", "تذييل"));
        assertEquals("<html>preview</html>", res.getBody());
    }

    @Test
    void connectionInfoShape() {
        Map<String, Object> info = controller.connectionInfo(owner);
        assertEquals(8095, info.get("port"));
        assertEquals("https://api-phone.elgoleadevl.com/", info.get("tunnelUrl"));
        assertTrue(info.get("lanUrls") instanceof List);
    }

    // ------------------------------------------------------------------
    // Users
    // ------------------------------------------------------------------

    private User user(UUID id, boolean technicianFlag, boolean active) {
        User u = new User();
        u.setId(id);
        u.setStore(store);
        u.setUsername("user-" + id.toString().substring(0, 4));
        u.setFullName("مستخدم");
        u.setPasswordHash("$2a$hash");
        u.setTechnician(technicianFlag);
        u.setActive(active);
        return u;
    }

    @Test
    void createUserHashesPasswordAndReturnsSafeView() {
        when(userRepository.findByStore_IdAndUsername(storeId, "tech1")).thenReturn(Optional.empty());
        when(passwordEncoder.encode("secret1")).thenReturn("$2a$encoded");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        ResponseEntity<Map<String, Object>> res = controller.createUser(owner, Map.of(
                "fullName", "تقني أول", "username", "tech1", "password", "secret1",
                "technician", true, "commissionRatePct", "10"));

        assertEquals(201, res.getStatusCode().value());
        assertEquals("tech1", res.getBody().get("username"));
        assertEquals(Boolean.TRUE, res.getBody().get("technician"));
        assertFalse(res.getBody().containsKey("passwordHash"));
        verify(passwordEncoder).encode("secret1");
    }

    @Test
    void createUserRejectsDuplicateUsernameWithConflict() {
        when(userRepository.findByStore_IdAndUsername(storeId, "tech1"))
                .thenReturn(Optional.of(user(UUID.randomUUID(), true, true)));
        assertThrows(IllegalStateException.class, () -> controller.createUser(owner, Map.of(
                "fullName", "تقني", "username", "tech1", "password", "secret1")));
    }

    @Test
    void createUserRejectsShortPassword() {
        assertThrows(IllegalArgumentException.class, () -> controller.createUser(owner, Map.of(
                "fullName", "تقني", "username", "tech1", "password", "123")));
    }

    @Test
    void cannotDeactivateOwnAccount() {
        User self = user(ownerId, false, true);
        when(userRepository.findById(ownerId)).thenReturn(Optional.of(self));
        assertThrows(IllegalArgumentException.class,
                () -> controller.setUserActive(owner, ownerId, Map.of("active", false)));
    }

    @Test
    void cannotDeactivateAnotherOwnerAccount() {
        UUID otherOwner = UUID.randomUUID();
        when(userRepository.findById(otherOwner))
                .thenReturn(Optional.of(user(otherOwner, false, true)));
        assertThrows(IllegalArgumentException.class,
                () -> controller.setUserActive(owner, otherOwner, Map.of("active", false)));
    }

    @Test
    void technicianCanBeDeactivatedAndReactivated() {
        UUID techId = UUID.randomUUID();
        User tech = user(techId, true, true);
        when(userRepository.findById(techId)).thenReturn(Optional.of(tech));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> off = controller.setUserActive(owner, techId, Map.of("active", false));
        assertEquals(Boolean.FALSE, off.get("active"));
        Map<String, Object> on = controller.setUserActive(owner, techId, Map.of("active", true));
        assertEquals(Boolean.TRUE, on.get("active"));
    }

    @Test
    void crossStoreUserIsRefused() {
        UUID foreignId = UUID.randomUUID();
        User foreign = user(foreignId, true, true);
        foreign.setStore(Store.builder().id(UUID.randomUUID()).code("OTHER").name("غيره").build());
        when(userRepository.findById(foreignId)).thenReturn(Optional.of(foreign));
        assertThrows(AccessDeniedException.class,
                () -> controller.setUserActive(owner, foreignId, Map.of("active", false)));
        assertThrows(AccessDeniedException.class,
                () -> controller.resetUserPassword(owner, foreignId, Map.of("newPassword", "secret1")));
    }

    @Test
    void resetPasswordRehashes() {
        UUID techId = UUID.randomUUID();
        when(userRepository.findById(techId)).thenReturn(Optional.of(user(techId, true, true)));
        when(passwordEncoder.encode("newpass1")).thenReturn("$2a$new");
        Map<String, Object> res = controller.resetUserPassword(owner, techId, Map.of("newPassword", "newpass1"));
        assertEquals(Boolean.TRUE, res.get("success"));
        verify(passwordEncoder).encode("newpass1");
        assertThrows(IllegalArgumentException.class,
                () -> controller.resetUserPassword(owner, techId, Map.of("newPassword", "123")));
    }
}
