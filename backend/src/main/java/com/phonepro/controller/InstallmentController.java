package com.phonepro.controller;

import com.phonepro.security.AuthPrincipal;
import com.phonepro.service.InstallmentService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/installments")
@RequiredArgsConstructor
public class InstallmentController {

    private final InstallmentService installmentService;

    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> list(
            @RequestParam(required = false) UUID storeId,
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal AuthPrincipal principal) {
        UUID sid = storeId != null ? storeId : principal.storeId();
        return ResponseEntity.ok(installmentService.listContracts(sid, status, principal));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> details(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthPrincipal principal) {
        return ResponseEntity.ok(installmentService.getContractDetails(id, principal));
    }

    @PostMapping("/checkout")
    public ResponseEntity<Map<String, Object>> checkout(
            @RequestBody InstallmentService.CheckoutRequest request,
            @AuthenticationPrincipal AuthPrincipal principal,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(installmentService.checkoutWithInstallment(
                request, principal, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/{id}/pay")
    public ResponseEntity<Map<String, Object>> pay(
            @PathVariable UUID id,
            @RequestBody InstallmentService.PayRequest request,
            @AuthenticationPrincipal AuthPrincipal principal) {
        return ResponseEntity.ok(installmentService.payInstallment(id, request, principal));
    }
}
