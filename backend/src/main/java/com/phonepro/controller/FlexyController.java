package com.phonepro.controller;

import com.phonepro.domain.model.FlexyOperator;
import com.phonepro.domain.model.FlexyTransaction;
import com.phonepro.security.AuthPrincipal;
import com.phonepro.service.FlexyService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/flexy")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class FlexyController {

    private final FlexyService flexyService;

    // Phase 0 fix 7: store and cashier come from the authenticated
    // principal; client-sent values are accepted and ignored.
    @GetMapping("/operators")
    public ResponseEntity<List<FlexyOperator>> getOperators(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) UUID storeId) {
        return ResponseEntity.ok(flexyService.getOperators(AuthPrincipal.requireStoreId(principal)));
    }

    @PostMapping("/topup")
    public ResponseEntity<FlexyTransaction> topup(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestBody Map<String, Object> payload) {
        UUID storeId = AuthPrincipal.requireStoreId(principal);
        String operatorCode = (String) payload.get("operatorCode");
        BigDecimal amount = new BigDecimal(payload.get("amount").toString());
        UUID cashierId = AuthPrincipal.requireUserId(principal);

        return ResponseEntity.ok(flexyService.topupOperatorBalance(storeId, operatorCode, amount, cashierId));
    }

    @PostMapping("/sell")
    public ResponseEntity<FlexyTransaction> sell(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestBody Map<String, Object> payload) {
        UUID storeId = AuthPrincipal.requireStoreId(principal);
        String operatorCode = (String) payload.get("operatorCode");
        String phoneNumber = (String) payload.get("phoneNumber");
        BigDecimal amount = new BigDecimal(payload.get("amount").toString());
        UUID cashierId = AuthPrincipal.requireUserId(principal);

        return ResponseEntity.ok(flexyService.sellFlexy(storeId, operatorCode, phoneNumber, amount, cashierId));
    }

    @GetMapping("/transactions")
    public ResponseEntity<Page<FlexyTransaction>> getTransactions(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) UUID storeId,
            Pageable pageable) {
        return ResponseEntity.ok(flexyService.getTransactions(AuthPrincipal.requireStoreId(principal), pageable));
    }
}
