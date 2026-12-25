package com.phonepro.controller;

import com.phonepro.domain.model.Store;
import com.phonepro.domain.model.User;
import com.phonepro.domain.repository.StoreRepository;
import com.phonepro.domain.repository.UserRepository;
import com.phonepro.security.AuthPrincipal;
import com.phonepro.security.JwtService;
import com.phonepro.service.StoreSettingsService;
import com.phonepro.service.UsedPhoneService;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Settings page endpoints (owner decision 2026-11-19): store profile,
 * print/receipt/contract options, phone-linking info and user management.
 * OWNER-only, enforced exactly like SystemUpdateController: a technician
 * principal is rejected before any logic runs. Everything here is additive;
 * no existing endpoint changes.
 */
@RestController
@RequestMapping("/api/v1/settings")
@RequiredArgsConstructor
public class SettingsController {

    private final StoreRepository storeRepository;
    private final UserRepository userRepository;
    private final StoreSettingsService settingsService;
    private final UsedPhoneService usedPhoneService;
    private final PasswordEncoder passwordEncoder;

    @Value("${server.port:8095}")
    private int serverPort;

    private void requireOwner(AuthPrincipal principal) {
        if (principal == null || !principal.isOwner()) {
            throw new AccessDeniedException("Owner access required");
        }
    }

    private Store requireStore(AuthPrincipal principal) {
        return storeRepository.findById(principal.storeId())
                .orElseThrow(() -> new EntityNotFoundException("المحل غير موجود."));
    }

    // =====================================================================
    //  STORE PROFILE
    // =====================================================================

    @GetMapping("/store")
    public Map<String, Object> getStore(@AuthenticationPrincipal AuthPrincipal principal) {
        requireOwner(principal);
        return storeView(requireStore(principal));
    }

    @PutMapping("/store")
    public Map<String, Object> updateStore(@AuthenticationPrincipal AuthPrincipal principal,
                                           @RequestBody Map<String, String> body) {
        requireOwner(principal);
        Store store = requireStore(principal);
        if (body == null) {
            throw new IllegalArgumentException("لا توجد بيانات لحفظها.");
        }
        if (body.containsKey("name")) {
            String name = trimToNull(body.get("name"));
            if (name == null) {
                throw new IllegalArgumentException("اسم المحل مطلوب ولا يمكن أن يكون فارغاً.");
            }
            store.setName(name);
        }
        if (body.containsKey("legalName")) store.setLegalName(trimToNull(body.get("legalName")));
        if (body.containsKey("phone")) store.setPhone(trimToNull(body.get("phone")));
        if (body.containsKey("address")) store.setAddress(trimToNull(body.get("address")));
        if (body.containsKey("city")) store.setCity(trimToNull(body.get("city")));
        if (body.containsKey("stateWilaya")) store.setStateWilaya(trimToNull(body.get("stateWilaya")));
        if (body.containsKey("rcNumber")) store.setRcNumber(trimToNull(body.get("rcNumber")));
        if (body.containsKey("nif")) store.setNif(trimToNull(body.get("nif")));
        if (body.containsKey("nis")) store.setNis(trimToNull(body.get("nis")));
        if (body.containsKey("aiNumber")) store.setAiNumber(trimToNull(body.get("aiNumber")));
        // id / code / active are never editable through this endpoint.
        return storeView(storeRepository.save(store));
    }

    private Map<String, Object> storeView(Store s) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", s.getId());
        v.put("code", s.getCode());
        v.put("name", s.getName());
        v.put("legalName", s.getLegalName());
        v.put("rcNumber", s.getRcNumber());
        v.put("nif", s.getNif());
        v.put("nis", s.getNis());
        v.put("aiNumber", s.getAiNumber());
        v.put("phone", s.getPhone());
        v.put("address", s.getAddress());
        v.put("city", s.getCity());
        v.put("stateWilaya", s.getStateWilaya());
        return v;
    }

    // =====================================================================
    //  DOCUMENT / PRINT OPTIONS
    // =====================================================================

    @GetMapping("/options")
    public Map<String, String> getOptions(@AuthenticationPrincipal AuthPrincipal principal) {
        requireOwner(principal);
        return settingsService.resolveAll(principal.storeId());
    }

    @PutMapping("/options")
    public Map<String, String> updateOptions(@AuthenticationPrincipal AuthPrincipal principal,
                                             @RequestBody Map<String, String> body) {
        requireOwner(principal);
        return settingsService.saveAll(principal.storeId(), body);
    }

    /** Factory defaults, so the page can offer "restore default" per field. */
    @GetMapping("/defaults")
    public Map<String, String> getDefaults(@AuthenticationPrincipal AuthPrincipal principal) {
        requireOwner(principal);
        return StoreSettingsService.DEFAULTS;
    }

    // =====================================================================
    //  CONTRACT PREVIEW (draft values, persists nothing)
    // =====================================================================

    @PostMapping(value = "/contract-preview", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> contractPreview(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @RequestBody(required = false) Map<String, String> body) {
        requireOwner(principal);
        Store store = requireStore(principal);
        String clauses = body != null ? body.get("clausesText") : null;
        String footer = body != null ? body.get("footerText") : null;
        if (clauses != null && clauses.length() > 20000) {
            throw new IllegalArgumentException("نص بنود العقد طويل جداً (الحد الأقصى 20000 حرف).");
        }
        if (footer != null && footer.length() > 500) {
            throw new IllegalArgumentException("نص التذييل طويل جداً (الحد الأقصى 500 حرف).");
        }
        return ResponseEntity.ok(usedPhoneService.generateContractPreviewHtml(store, clauses, footer));
    }

    // =====================================================================
    //  PHONE LINKING
    // =====================================================================

    @GetMapping("/connection-info")
    public Map<String, Object> connectionInfo(@AuthenticationPrincipal AuthPrincipal principal) {
        requireOwner(principal);
        List<String> lanUrls = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addresses = ni.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (address instanceof Inet4Address && !address.isLoopbackAddress()) {
                        String url = "http://" + address.getHostAddress() + ":" + serverPort;
                        if (!lanUrls.contains(url)) lanUrls.add(url);
                    }
                }
            }
        } catch (Exception ignored) {
            // no LAN interface found: the card still shows the tunnel URL
        }
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("port", serverPort);
        info.put("lanUrls", lanUrls);
        info.put("tunnelUrl", "https://api-phone.elgoleadevl.com/");
        return info;
    }

    // =====================================================================
    //  USERS (same store as the principal)
    // =====================================================================

    @GetMapping("/users")
    public List<Map<String, Object>> listUsers(@AuthenticationPrincipal AuthPrincipal principal) {
        requireOwner(principal);
        List<User> users = new ArrayList<>(userRepository.findByStore_Id(principal.storeId()));
        users.sort((a, b) -> {
            if (a.getCreatedAt() == null && b.getCreatedAt() == null) return 0;
            if (a.getCreatedAt() == null) return 1;
            if (b.getCreatedAt() == null) return -1;
            return a.getCreatedAt().compareTo(b.getCreatedAt());
        });
        List<Map<String, Object>> out = new ArrayList<>();
        for (User u : users) out.add(userView(u));
        return out;
    }

    @PostMapping("/users")
    public ResponseEntity<Map<String, Object>> createUser(@AuthenticationPrincipal AuthPrincipal principal,
                                                          @RequestBody Map<String, Object> body) {
        requireOwner(principal);
        Store store = requireStore(principal);
        String fullName = trimToNull(asString(body != null ? body.get("fullName") : null));
        String username = trimToNull(asString(body != null ? body.get("username") : null));
        String password = asString(body != null ? body.get("password") : null);
        if (fullName == null) {
            throw new IllegalArgumentException("الاسم الكامل للمستخدم مطلوب.");
        }
        if (username == null) {
            throw new IllegalArgumentException("اسم الدخول مطلوب.");
        }
        if (password == null || password.length() < 6) {
            throw new IllegalArgumentException("كلمة المرور يجب أن تكون 6 أحرف على الأقل.");
        }
        if (userRepository.findByStore_IdAndUsername(store.getId(), username).isPresent()) {
            throw new IllegalStateException("اسم الدخول «" + username + "» مستخدم بالفعل في هذا المحل.");
        }
        User user = new User();
        user.setStore(store);
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setFullName(fullName);
        user.setPhone(trimToNull(asString(body.get("phone"))));
        user.setEmail(trimToNull(asString(body.get("email"))));
        user.setTechnician(asBoolean(body.get("technician")));
        user.setCommissionRatePct(asRate(body.get("commissionRatePct")));
        user.setActive(true);
        return ResponseEntity.status(HttpStatus.CREATED).body(userView(userRepository.save(user)));
    }

    @PutMapping("/users/{id}/active")
    public Map<String, Object> setUserActive(@AuthenticationPrincipal AuthPrincipal principal,
                                             @PathVariable UUID id,
                                             @RequestBody Map<String, Object> body) {
        requireOwner(principal);
        User target = requireStoreUser(principal, id);
        boolean active = asBoolean(body != null ? body.get("active") : null);
        if (!active) {
            if (target.getId().equals(principal.userId())) {
                throw new IllegalArgumentException("لا يمكنك تعطيل حسابك الذي تستعمله الآن.");
            }
            // The auth layer derives OWNER from the technician flag
            // (JwtService.roleOf): an account with technician=false holds
            // owner authority, so it can never be deactivated here.
            if (JwtService.ROLE_OWNER.equals(JwtService.roleOf(target))) {
                throw new IllegalArgumentException("لا يمكن تعطيل حساب مالك المحل.");
            }
        }
        target.setActive(active);
        return userView(userRepository.save(target));
    }

    @PostMapping("/users/{id}/reset-password")
    public Map<String, Object> resetUserPassword(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @PathVariable UUID id,
                                                 @RequestBody Map<String, Object> body) {
        requireOwner(principal);
        User target = requireStoreUser(principal, id);
        String newPassword = asString(body != null ? body.get("newPassword") : null);
        if (newPassword == null || newPassword.length() < 6) {
            throw new IllegalArgumentException("كلمة المرور الجديدة يجب أن تكون 6 أحرف على الأقل.");
        }
        target.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(target);
        return Map.of("success", true, "message", "تم تعيين كلمة المرور الجديدة بنجاح.");
    }

    private User requireStoreUser(AuthPrincipal principal, UUID id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("المستخدم غير موجود."));
        if (user.getStoreId() == null || !user.getStoreId().equals(principal.storeId())) {
            throw new AccessDeniedException("User belongs to a different store");
        }
        return user;
    }

    private Map<String, Object> userView(User u) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", u.getId());
        v.put("username", u.getUsername());
        v.put("fullName", u.getFullName());
        v.put("phone", u.getPhone());
        v.put("email", u.getEmail());
        v.put("technician", u.isTechnician());
        v.put("commissionRatePct", u.getCommissionRatePct());
        v.put("active", u.isActive());
        v.put("lastLogin", u.getLastLogin());
        v.put("createdAt", u.getCreatedAt());
        return v;
    }

    // =====================================================================
    //  helpers
    // =====================================================================

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static String asString(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static boolean asBoolean(Object o) {
        if (o instanceof Boolean b) return b;
        return o != null && "true".equalsIgnoreCase(String.valueOf(o).trim());
    }

    private static BigDecimal asRate(Object o) {
        if (o == null) return BigDecimal.ZERO;
        try {
            BigDecimal rate = new BigDecimal(String.valueOf(o).trim());
            if (rate.signum() < 0) {
                throw new IllegalArgumentException("نسبة العمولة لا يمكن أن تكون سالبة.");
            }
            return rate;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("نسبة العمولة يجب أن تكون رقماً.");
        }
    }
}
