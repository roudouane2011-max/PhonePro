package com.phonepro.controller;

import com.phonepro.domain.model.Store;
import com.phonepro.domain.model.User;
import com.phonepro.domain.repository.StoreRepository;
import com.phonepro.domain.repository.UserRepository;
import com.phonepro.dto.AuthResponseDto;
import com.phonepro.dto.LicenseStatusDto;
import com.phonepro.security.JwtService;
import com.phonepro.service.EmailVerificationService;
import com.phonepro.service.LicensingService;
import com.phonepro.service.ProvisioningService;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Phase 0 fix 3: POST /api/v1/auth/local-desktop-token mints a full session,
 * so it must answer only a direct launcher call from this machine: no
 * proxy/tunnel forwarding headers, the per-install secret header present
 * and correct, and a loopback remote address. Everything else is 403.
 */
class LocalDesktopTokenSecurityTest {

    static final String SECRET = "test-desktop-secret";
    static final UUID STORE_ID = UUID.fromString("a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d");

    AuthController controller() {
        LicensingService licensing = mock(LicensingService.class);
        when(licensing.getLicenseStatus(any())).thenReturn(
                LicenseStatusDto.builder().status("ACTIVE").expired(false).storeName("Shop").build());
        UserRepository users = mock(UserRepository.class);
        User owner = mock(User.class);
        when(owner.isActive()).thenReturn(true);
        when(owner.getId()).thenReturn(UUID.fromString("00000000-0000-0000-0000-000000000001"));
        when(owner.getUsername()).thenReturn("admin");
        when(owner.getFullName()).thenReturn("Admin");
        when(users.findAll()).thenReturn(List.of(owner));
        StoreRepository stores = mock(StoreRepository.class);
        Store store = new Store();
        store.setId(STORE_ID);
        when(stores.findAll()).thenReturn(List.of(store));
        JwtService jwt = mock(JwtService.class);
        when(jwt.issueAccess(any())).thenReturn("access-token");
        when(jwt.issueRefresh(any())).thenReturn("refresh-token");
        when(jwt.getAccessTtlSeconds()).thenReturn(900L);
        AuthController c = new AuthController(licensing, mock(EmailVerificationService.class), users,
                stores, mock(PasswordEncoder.class), jwt, mock(ProvisioningService.class));
        ReflectionTestUtils.setField(c, "desktopLocalSecret", SECRET);
        return c;
    }

    MockHttpServletRequest request() {
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.setRemoteAddr("127.0.0.1");
        return r;
    }

    @Test void missingSecretIsRefused() {
        assertEquals(403, controller().getLocalDesktopToken(request()).getStatusCode().value());
    }

    @Test void wrongSecretIsRefused() {
        MockHttpServletRequest r = request();
        r.addHeader("X-Desktop-Secret", "not-the-secret");
        assertEquals(403, controller().getLocalDesktopToken(r).getStatusCode().value());
    }

    @Test void forwardedForHeaderIsRefusedEvenWithSecret() {
        MockHttpServletRequest r = request();
        r.addHeader("X-Desktop-Secret", SECRET);
        r.addHeader("X-Forwarded-For", "203.0.113.9");
        assertEquals(403, controller().getLocalDesktopToken(r).getStatusCode().value());
    }

    @Test void cloudflareHeaderIsRefusedEvenWithSecret() {
        MockHttpServletRequest r = request();
        r.addHeader("X-Desktop-Secret", SECRET);
        r.addHeader("CF-Connecting-IP", "203.0.113.9");
        assertEquals(403, controller().getLocalDesktopToken(r).getStatusCode().value());
    }

    @Test void nonLoopbackIsRefusedEvenWithSecret() {
        MockHttpServletRequest r = request();
        r.setRemoteAddr("192.168.1.20");
        r.addHeader("X-Desktop-Secret", SECRET);
        assertEquals(403, controller().getLocalDesktopToken(r).getStatusCode().value());
    }

    @Test void unconfiguredSecretFailsClosed() {
        AuthController c = controller();
        ReflectionTestUtils.setField(c, "desktopLocalSecret", "");
        MockHttpServletRequest r = request();
        r.addHeader("X-Desktop-Secret", SECRET);
        assertEquals(403, c.getLocalDesktopToken(r).getStatusCode().value());
    }

    @Test void correctSecretFromLoopbackSucceeds() {
        MockHttpServletRequest r = request();
        r.addHeader("X-Desktop-Secret", SECRET);
        ResponseEntity<AuthResponseDto> res = controller().getLocalDesktopToken(r);
        assertEquals(200, res.getStatusCode().value());
        assertEquals("access-token", res.getBody().getToken());
    }
}
