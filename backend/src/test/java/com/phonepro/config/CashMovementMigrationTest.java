package com.phonepro.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

import java.nio.file.Path;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

class CashMovementMigrationTest {
    @TempDir Path directory;

    @Test
    void startsEmptyRejectsDuplicatesAndRollsBack() throws Exception {
        SQLiteDataSource ds = new SQLiteDataSource();
        ds.setUrl("jdbc:sqlite:" + directory.resolve("cash-test.db"));

        new SqliteMigrationRunner(ds).afterPropertiesSet();

        try (var c = ds.getConnection(); var s = c.createStatement()) {
            s.execute("PRAGMA foreign_keys=ON");

            try (var r = s.executeQuery(
                    "SELECT COUNT(*) FROM financial_cash_movements")) {
                assertTrue(r.next());
                assertEquals(0, r.getInt(1));
            }

            String insert =
                "INSERT INTO financial_cash_movements " +
                "(id, store_id, direction, amount_minor, source_type, " +
                "source_id, created_by) VALUES " +
                "('movement-1', 'a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', " +
                "'IN', 100, 'TEST', 'source-1', " +
                "'00000000-0000-0000-0000-000000000001')";

            c.setAutoCommit(false);
            s.executeUpdate(insert);

            assertThrows(SQLException.class, () ->
                s.executeUpdate(
                    "INSERT INTO financial_cash_movements " +
                    "(id, store_id, direction, amount_minor, source_type, " +
                    "source_id, created_by) VALUES " +
                    "('movement-2', 'a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', " +
                    "'IN', 100, 'TEST', 'source-1', " +
                    "'00000000-0000-0000-0000-000000000001')"
                )
            );

            c.rollback();
            c.setAutoCommit(true);

            try (var r = s.executeQuery(
                    "SELECT COUNT(*) FROM financial_cash_movements")) {
                assertTrue(r.next());
                assertEquals(0, r.getInt(1));
            }

            assertThrows(SQLException.class, () ->
                s.executeUpdate(
                    "INSERT INTO financial_cash_movements " +
                    "(id, store_id, direction, amount_minor, source_type, " +
                    "source_id, created_by) VALUES " +
                    "('movement-3', 'a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', " +
                    "'IN', 0, 'TEST', 'source-3', " +
                    "'00000000-0000-0000-0000-000000000001')"
                )
            );
        }
    }
}