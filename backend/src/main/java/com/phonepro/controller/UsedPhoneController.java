package com.phonepro.controller;

import com.phonepro.domain.model.ImeiBlacklist;
import com.phonepro.domain.model.UsedPhonePurchase;
import com.phonepro.dto.PurchaseUsedPhoneDto;
import com.phonepro.security.AuthPrincipal;
import com.phonepro.service.UsedPhoneService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/used-phones")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class UsedPhoneController {

    private final UsedPhoneService usedPhoneService;

    // Phase 0 fix 7: store and actor come from the authenticated principal;
    // client-sent values are accepted for compatibility and overwritten.
    @PostMapping("/purchase")
    public ResponseEntity<UsedPhonePurchase> purchaseUsedPhone(
            @RequestBody PurchaseUsedPhoneDto dto,
            @AuthenticationPrincipal AuthPrincipal principal,
            HttpServletRequest request) {
        dto.setStoreId(AuthPrincipal.requireStoreId(principal));
        dto.setUserId(AuthPrincipal.requireUserId(principal));
        return ResponseEntity.ok(usedPhoneService.purchaseUsedPhone(dto, request.getRemoteAddr()));
    }

    @GetMapping("/police-register")
    public ResponseEntity<Page<UsedPhonePurchase>> getPoliceRegister(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) UUID storeId,
            Pageable pageable) {
        return ResponseEntity.ok(usedPhoneService.getPoliceRegister(AuthPrincipal.requireStoreId(principal), pageable));
    }

    @GetMapping("/blacklist-check")
    public ResponseEntity<Map<String, Object>> checkImei(@RequestParam String imei) {
        boolean blacklisted = usedPhoneService.isImeiBlacklisted(imei);
        Optional<ImeiBlacklist> entry = usedPhoneService.getBlacklistEntry(imei);
        Map<String, Object> resp = new java.util.HashMap<>();
        resp.put("imei", imei);
        resp.put("isBlacklisted", blacklisted);
        resp.put("details", entry.orElse(null));
        return ResponseEntity.ok(resp);
    }

    @GetMapping("/{id}/reveal-cin")
    public ResponseEntity<Map<String, String>> revealCin(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) UUID auditorId,
            @RequestParam(defaultValue = "Contrôle judiciaire ") String reason,
            HttpServletRequest request) {
        String decryptedCin = usedPhoneService.revealSellerCin(id, AuthPrincipal.requireUserId(principal), reason, request.getRemoteAddr());
        return ResponseEntity.ok(Map.of(
                "purchaseId", id.toString(),
                "sellerIdNumber", decryptedCin
        ));
    }

    @GetMapping(value = "/{id}/contract", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> printPoliceContract(@PathVariable UUID id) {
        return ResponseEntity.ok(usedPhoneService.generatePoliceContractHtml(id));
    }
}
