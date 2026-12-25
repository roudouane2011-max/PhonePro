package com.phonepro.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Year;

/**
 * Sequential document numbers (Phase 0 fix 5), replacing the Math.random()
 * suffixes that repair tickets, repair receipts and used-phone purchases
 * used to carry under a unique constraint with no retry.
 *
 * Backed by the document_counters table (migration V7): one row per
 * (prefix, year), seeded by the migration from the highest number
 * already present in the document's own table, so a historical number is
 * never reissued. The increment runs inside the caller's transaction —
 * the SQLite write lock serializes concurrent callers and a rollback
 * hands the number back — the same pattern SaleService uses for sale
 * invoice numbers. Callers must therefore invoke these methods from a
 * transactional method. A row is only created lazily when a new year
 * starts (the migration seeded the year it ran in).
 */
@Service
public class DocumentNumberService {

    private final JdbcTemplate jdbc;

    public DocumentNumberService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Next repair ticket number, e.g. REP-2026-00042. */
    public String nextTicketNumber() {
        return next("REP", "repair_tickets", "ticket_number");
    }

    /** Next repair payment receipt number, e.g. REC-2026-00042. */
    public String nextReceiptNumber() {
        return next("REC", "repair_payments", "receipt_number");
    }

    /** Next used-phone purchase number, e.g. UPP-2026-00042. */
    public String nextPurchaseNumber() {
        return next("UPP", "used_phone_purchases", "purchase_number");
    }

    /** Next installment contract number, e.g. INS-2026-00042. */
    public String nextInstallmentContractNumber() {
        return next("INS", "installment_contracts", "contract_number");
    }

    private String next(String prefix, String table, String column) {
        int year = Year.now().getValue();
        String key = prefix + "-" + year;

        // Hot path (the row exists, seeded by migration V7): increment
        // first, exactly like SaleService's invoice counter. A write as the
        // first statement also avoids read-then-write snapshot contention.
        if (increment(key) == 1) {
            return key + "-" + String.format("%05d", currentValue(key));
        }

        // The row is missing: a new year has started since the migration
        // ran. Seed it from the highest numeric suffix already issued for
        // this (prefix, year) — rows whose suffix is not purely numeric are
        // ignored — then take the hot path. First creation can race with
        // another caller doing the same, so the insert retries briefly on
        // a busy database instead of failing the caller's transaction.
        String likePrefix = key + "-";
        int suffixStart = likePrefix.length() + 1; // 1-based substr position of the numeric suffix
        Long seed = jdbc.queryForObject(
                "SELECT COALESCE(MAX(CAST(substr(" + column + ", " + suffixStart + ") AS INTEGER)), 0)"
                        + " FROM " + table
                        + " WHERE " + column + " LIKE ?"
                        + " AND substr(" + column + ", " + suffixStart + ") NOT GLOB '*[^0-9]*'",
                Long.class, likePrefix + "%");
        insertSeedRow(key, seed == null ? 0L : seed);
        if (increment(key) != 1) {
            throw new IllegalStateException("Document counter unavailable or exhausted: " + key);
        }
        return key + "-" + String.format("%05d", currentValue(key));
    }

    private int increment(String key) {
        return jdbc.update(
                "UPDATE document_counters SET last_value = last_value + 1"
                        + " WHERE counter_key = ? AND last_value < 9223372036854775807",
                key);
    }

    private long currentValue(String key) {
        Long value = jdbc.queryForObject(
                "SELECT last_value FROM document_counters WHERE counter_key = ?", Long.class, key);
        if (value == null || value < 1) {
            throw new IllegalStateException("Invalid document counter: " + key);
        }
        return value;
    }

    private void insertSeedRow(String key, long seed) {
        for (int attempt = 1; ; attempt++) {
            try {
                jdbc.update("INSERT OR IGNORE INTO document_counters (counter_key, last_value) VALUES (?, ?)",
                        key, seed);
                return;
            } catch (org.springframework.dao.DataAccessException e) {
                String msg = String.valueOf(e.getMessage()).toLowerCase(java.util.Locale.ROOT);
                if (attempt >= 40 || !(msg.contains("busy") || msg.contains("locked"))) {
                    throw e;
                }
                try {
                    Thread.sleep(25);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }
}
