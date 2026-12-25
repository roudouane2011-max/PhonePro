package com.phonepro.config;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Year;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 0 fix 5 (migration half): V7 seeds each (prefix, current-year)
 * document counter from the highest number already issued, ignoring other
 * years and non-numeric suffixes; a document type with no history still
 * gets its row at 0.
 */
class DocumentCounterMigrationTest {

    @Test
    void countersAreSeededFromHistoricalMaxima() throws Exception {
        Class.forName("org.sqlite.JDBC");
        String year = String.valueOf(Year.now().getValue());
        try (Connection c = DriverManager.getConnection("jdbc:sqlite::memory:"); Statement s = c.createStatement()) {
            s.execute("CREATE TABLE repair_tickets (ticket_number TEXT)");
            s.execute("CREATE TABLE repair_payments (receipt_number TEXT)");
            s.execute("CREATE TABLE used_phone_purchases (purchase_number TEXT)");
            s.execute("INSERT INTO repair_tickets VALUES ('REP-" + year + "-00417')");
            s.execute("INSERT INTO repair_tickets VALUES ('REP-" + year + "-00089')");
            s.execute("INSERT INTO repair_tickets VALUES ('REP-1999-99999')");
            s.execute("INSERT INTO repair_tickets VALUES ('REP-" + year + "-ABC12')");
            s.execute("INSERT INTO repair_payments VALUES ('REC-" + year + "-00007')");
            // no UPP history at all -> its row must still be created, at 0

            String migration;
            try (var in = getClass().getResourceAsStream("/db/migration-sqlite/V7__document_counters.sql")) {
                assertNotNull(in);
                migration = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            for (String sql : migration.replaceAll("(?m)^--.*$", "").split(";")) {
                if (!sql.isBlank()) s.execute(sql);
            }

            assertCounter(c, "REP-" + year, 417);
            assertCounter(c, "REC-" + year, 7);
            assertCounter(c, "UPP-" + year, 0);
        }
    }

    private void assertCounter(Connection c, String key, long expected) throws Exception {
        try (PreparedStatement ps = c.prepareStatement("SELECT last_value FROM document_counters WHERE counter_key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "counter row missing: " + key);
                assertEquals(expected, rs.getLong(1), "counter " + key);
            }
        }
    }
}
