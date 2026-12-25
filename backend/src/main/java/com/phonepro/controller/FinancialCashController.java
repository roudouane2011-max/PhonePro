package com.phonepro.controller;

import com.phonepro.security.AuthPrincipal;
import com.phonepro.service.FinancialCashService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/finance/cash")
@RequiredArgsConstructor
public class FinancialCashController {
    private final FinancialCashService finance;
    private final JdbcTemplate jdbc;

    private void requireOwner(AuthPrincipal principal) {
        if (principal == null || !principal.isOwner()) {
            throw new AccessDeniedException("Owner access required");
        }
        finance.requireActor(principal.storeId(), principal.userId());
    }

    public record ManualMovement(
            UUID requestId,
            String direction,
            BigDecimal amount,
            String description) {}

    @GetMapping
    @Transactional(readOnly = true)
    public Map<String, Object> summary(@AuthenticationPrincipal AuthPrincipal principal) {
        requireOwner(principal);

        Long balance = jdbc.queryForObject(
                "SELECT COALESCE(SUM(CASE WHEN direction='IN' " +
                "THEN amount_minor ELSE -amount_minor END), 0) " +
                "FROM financial_cash_movements WHERE store_id=?",
                Long.class, principal.storeId().toString());

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, direction, amount_minor, source_type, source_id, " +
                "description, created_at FROM financial_cash_movements " +
                "WHERE store_id=? ORDER BY created_at DESC, id DESC LIMIT 100",
                principal.storeId().toString());

        List<Map<String, Object>> safeRows = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> safe = new LinkedHashMap<>(row);
            safe.put("amount_minor", String.valueOf(row.get("amount_minor")));
            safeRows.add(safe);
        }

        Long totalIn = jdbc.queryForObject(
                "SELECT COALESCE(SUM(amount_minor), 0) " +
                "FROM financial_cash_movements WHERE store_id=? AND direction='IN'",
                Long.class, principal.storeId().toString());
        Long totalOut = jdbc.queryForObject(
                "SELECT COALESCE(SUM(amount_minor), 0) " +
                "FROM financial_cash_movements WHERE store_id=? AND direction='OUT'",
                Long.class, principal.storeId().toString());

        return Map.of(
                "balanceMinor", String.valueOf(balance),
                "totalInMinor", String.valueOf(totalIn),
                "totalOutMinor", String.valueOf(totalOut),
                "movements", safeRows
        );
    }

    @PostMapping("/manual")
    @Transactional
    public Map<String, String> addManual(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestBody ManualMovement input) {
        requireOwner(principal);

        if (input == null || input.requestId() == null
                || input.description() == null
                || input.description().isBlank()
                || input.description().length() > 200) {
            throw new IllegalArgumentException("Request and description are required");
        }

        FinancialCashService.validateAmount(input.amount());
        if (input.amount().signum() <= 0) {
            throw new IllegalArgumentException("Amount must be positive");
        }

        finance.recordCash(
                principal.storeId(), principal.userId(),
                input.direction(), input.amount(), "CASH",
                "MANUAL", input.requestId(), input.description().trim());

        return Map.of("requestId", input.requestId().toString());
    }
}