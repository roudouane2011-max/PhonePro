package com.phonepro.controller;

import com.phonepro.security.AuthPrincipal;
import com.phonepro.service.FinancialDebtService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/finance/debts")
@RequiredArgsConstructor
public class FinancialDebtController {
    private final FinancialDebtService debts;

    public record PaymentRequest(
        UUID requestId, BigDecimal amount, String paymentMethod) {}

    @GetMapping
    public Map<String, Object> list(@AuthenticationPrincipal AuthPrincipal principal) {
        return debts.list(principal);
    }

    @PostMapping("/{id}/payments")
    public Map<String, String> pay(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable UUID id,
            @RequestBody PaymentRequest request) {
        if (request == null) throw new IllegalArgumentException("Payment is required");
        debts.pay(principal, id, request.requestId(),
                request.amount(), request.paymentMethod());
        return Map.of("requestId", request.requestId().toString());
    }
}