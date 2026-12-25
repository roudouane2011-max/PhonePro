package com.phonepro.config;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import static org.junit.jupiter.api.Assertions.*;

class ProductIdentifierMigrationTest {
    @Test
    void indexesRejectNormalizedDuplicatesIncludingArchivedAndAllowOtherStores() throws Exception {
        Class.forName("org.sqlite.JDBC");
        try (Connection c = DriverManager.getConnection("jdbc:sqlite::memory:"); Statement s = c.createStatement()) {
            s.execute("CREATE TABLE products (store_id TEXT, barcode TEXT, sku TEXT, deleted_at TEXT)");
            String migration;
            try (var in = getClass().getResourceAsStream("/db/migration-sqlite/V3__product_identifier_uniqueness.sql")) {
                assertNotNull(in);
                migration = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            for (String sql : migration.replaceAll("(?m)^--.*$", "").split(";")) {
                if (!sql.isBlank()) s.execute(sql);
            }
            s.execute("INSERT INTO products VALUES ('s',' 123 ', ' abc ', 'archived')");
            assertThrows(SQLException.class, () -> s.execute("INSERT INTO products VALUES ('s','123','other',NULL)"));
            assertThrows(SQLException.class, () -> s.execute("INSERT INTO products VALUES ('s','other','ABC',NULL)"));
            assertDoesNotThrow(() -> s.execute("INSERT INTO products VALUES ('t','123','ABC',NULL)"));
            assertDoesNotThrow(() -> s.execute("INSERT INTO products VALUES ('s',NULL,NULL,NULL)"));
        }
    }
}
