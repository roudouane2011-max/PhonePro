package com.phonepro.service;

import com.phonepro.security.AuthPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FinancialDebtService {
    private final JdbcTemplate jdbc;
    private final FinancialCashService cash;

    private void requireOwner(AuthPrincipal principal) {
        if (principal == null || !principal.isOwner()) {
            throw new AccessDeniedException("Owner access required");
        }
        cash.requireActor(principal.storeId(), principal.userId());
    }

    private static BigDecimal money(Object value) {
        if (value == null) throw new IllegalStateException("Missing source amount");
        return new BigDecimal(value.toString()).setScale(2, RoundingMode.UNNECESSARY);
    }

    private static long minor(BigDecimal value) {
        FinancialCashService.validateAmount(value);
        return value.movePointRight(2).longValueExact();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> list(AuthPrincipal principal) {
        requireOwner(principal);
        String store = principal.storeId().toString();

        Long receivable = jdbc.queryForObject(
            "SELECT COALESCE(SUM(remaining_minor),0) FROM financial_obligations " +
            "WHERE store_id=? AND direction='RECEIVABLE'",
            Long.class, store);

        Long payable = jdbc.queryForObject(
            "SELECT COALESCE(SUM(remaining_minor),0) FROM financial_obligations " +
            "WHERE store_id=? AND direction='PAYABLE'",
            Long.class, store);

        List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT d.id, d.direction, d.source_type, d.source_id, " +
            "d.remaining_minor, d.created_at, " +
            "COALESCE(s.invoice_number,p.invoice_number,d.source_id) AS invoice " +
            "FROM financial_obligations d " +
            "LEFT JOIN sales s ON d.source_type='SALE' AND s.id=d.source_id " +
            "AND s.store_id=d.store_id " +
            "LEFT JOIN purchases p ON d.source_type='PURCHASE' AND p.id=d.source_id " +
            "AND p.store_id=d.store_id " +
            "WHERE d.store_id=? AND d.remaining_minor>0 " +
            "ORDER BY d.created_at DESC, d.id DESC LIMIT 100", store);

        List<Map<String, Object>> safe = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> copy = new LinkedHashMap<>(row);
            copy.put("remaining_minor", String.valueOf(row.get("remaining_minor")));
            safe.add(copy);
        }

        return Map.of(
            "receivableMinor", String.valueOf(receivable),
            "payableMinor", String.valueOf(payable),
            "obligations", safe
        );
    }

    @Transactional
    public void pay(
            AuthPrincipal principal, UUID obligationId, UUID requestId,
            BigDecimal amount, String paymentMethod) {
        requireOwner(principal);
        if (obligationId == null || requestId == null) {
            throw new IllegalArgumentException("Debt and request identifiers are required");
        }
        FinancialCashService.validateAmount(amount);
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("Payment must be positive");
        }

        String method = paymentMethod == null
            ? "" : paymentMethod.trim().toUpperCase(Locale.ROOT);
        if (!List.of("CASH", "CARD", "BARIDIMOB").contains(method)) {
            throw new IllegalArgumentException("Unsupported payment method");
        }

        String store = principal.storeId().toString();
        String actor = principal.userId().toString();
        Map<String, Object> debt = jdbc.queryForMap(
            "SELECT direction, source_type, source_id, remaining_minor " +
            "FROM financial_obligations WHERE id=? AND store_id=?",
            obligationId.toString(), store);

        String direction = String.valueOf(debt.get("direction"));
        String sourceType = String.valueOf(debt.get("source_type"));
        String sourceId = String.valueOf(debt.get("source_id"));
        long remaining = ((Number) debt.get("remaining_minor")).longValue();
        long amountMinor = minor(amount);

        if (amountMinor > remaining) {
            throw new IllegalArgumentException("Payment exceeds remaining debt");
        }

        Map<String, Object> source;
        if ("SALE".equals(sourceType) && "RECEIVABLE".equals(direction)) {
            source = jdbc.queryForMap(
                "SELECT total_amount, paid_amount FROM sales " +
                "WHERE id=? AND store_id=? AND deleted_at IS NULL " +
                "AND status='COMPLETED'", sourceId, store);
        } else if ("PURCHASE".equals(sourceType) && "PAYABLE".equals(direction)) {
            source = jdbc.queryForMap(
                "SELECT total_amount, paid_amount, balance_due, supplier_id " +
                "FROM purchases WHERE id=? AND store_id=? AND deleted_at IS NULL " +
                "AND status='COMPLETED'", sourceId, store);
        } else {
            throw new IllegalStateException("Unsupported debt source");
        }

        BigDecimal total = money(source.get("total_amount"));
        BigDecimal paid = money(source.get("paid_amount"));
        BigDecimal sourceDue = total.subtract(paid);
        if (sourceDue.signum() < 0 || minor(sourceDue) != remaining) {
            throw new IllegalStateException("Debt differs from source invoice");
        }
        if ("PURCHASE".equals(sourceType)
                && minor(money(source.get("balance_due"))) != remaining) {
            throw new IllegalStateException("Purchase balance differs from debt");
        }

        int changed = jdbc.update(
            "UPDATE financial_obligations SET remaining_minor=remaining_minor-? " +
            "WHERE id=? AND store_id=? AND remaining_minor>=?",
            amountMinor, obligationId.toString(), store, amountMinor);
        if (changed != 1) throw new IllegalStateException("Debt changed; retry after refresh");

        BigDecimal newPaid = paid.add(amount);
        if ("SALE".equals(sourceType)) {
            changed = jdbc.update(
                "UPDATE sales SET paid_amount=? WHERE id=? AND store_id=? " +
                "AND deleted_at IS NULL AND status='COMPLETED'",
                newPaid, sourceId, store);
        } else {
            BigDecimal newDue = BigDecimal.valueOf(remaining - amountMinor, 2);
            changed = jdbc.update(
                "UPDATE purchases SET paid_amount=?, balance_due=? " +
                "WHERE id=? AND store_id=? AND deleted_at IS NULL " +
                "AND status='COMPLETED'",
                newPaid, newDue, sourceId, store);

            Object supplierId = source.get("supplier_id");
            if (changed == 1 && supplierId != null) {
                Map<String, Object> supplier = jdbc.queryForMap(
                    "SELECT total_paid, balance_due FROM suppliers WHERE id=? AND store_id=?",
                    supplierId.toString(), store);
                BigDecimal supplierPaid = money(supplier.get("total_paid"));
                BigDecimal supplierDue = money(supplier.get("balance_due"));
                if (supplierDue.compareTo(amount) < 0) {
                    throw new IllegalStateException("Supplier balance is inconsistent");
                }
                int supplierChanged = jdbc.update(
                    "UPDATE suppliers SET total_paid=?, balance_due=?, " +
                    "updated_at=CURRENT_TIMESTAMP WHERE id=? AND store_id=?",
                    supplierPaid.add(amount), supplierDue.subtract(amount),
                    supplierId.toString(), store);
                if (supplierChanged != 1) {
                    throw new IllegalStateException("Supplier unavailable");
                }
            }
        }
        if (changed != 1) throw new IllegalStateException("Source invoice unavailable");

        jdbc.update(
            "INSERT INTO financial_obligation_payments " +
            "(id, obligation_id, amount_minor, payment_method, created_by) " +
            "VALUES (?,?,?,?,?)",
            requestId.toString(), obligationId.toString(), amountMinor, method, actor);

        cash.recordCash(
            principal.storeId(), principal.userId(),
            "RECEIVABLE".equals(direction) ? "IN" : "OUT",
            amount, method, "DEBT_PAYMENT", requestId,
            "Debt payment " + sourceType);
    }
}