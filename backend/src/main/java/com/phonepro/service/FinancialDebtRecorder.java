package com.phonepro.service;

import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Called inside the same transaction as the source sale or purchase.
 */
final class FinancialDebtRecorder {
    private FinancialDebtRecorder() {}

    static void record(
            JdbcTemplate jdbc, UUID storeId, UUID userId,
            String sourceType, UUID sourceId,
            BigDecimal total, BigDecimal paid) {

        if (storeId == null || userId == null || sourceId == null) {
            throw new IllegalArgumentException("Debt source is required");
        }
        FinancialCashService.validateAmount(total);
        FinancialCashService.validateAmount(paid);

        String direction;
        if ("SALE".equals(sourceType)) {
            direction = "RECEIVABLE";
        } else if ("PURCHASE".equals(sourceType)) {
            direction = "PAYABLE";
        } else {
            throw new IllegalArgumentException("Unsupported debt source");
        }

        BigDecimal remaining = total.subtract(paid.min(total));
        if (remaining.signum() <= 0) return;

        long amountMinor = remaining.movePointRight(2).longValueExact();
        jdbc.update(
                "INSERT INTO financial_obligations " +
                "(id, store_id, direction, source_type, source_id, " +
                "original_minor, remaining_minor, created_by) " +
                "VALUES (?,?,?,?,?,?,?,?)",
                UUID.randomUUID().toString(),
                storeId.toString(),
                direction,
                sourceType,
                sourceId.toString(),
                amountMinor,
                amountMinor,
                userId.toString()
        );
    }
}