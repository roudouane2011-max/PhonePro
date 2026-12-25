package com.phonepro.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Files;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Phase 0 fix 1 (reconciliation half): on boot, counters of unit-tracked
 * (used-phone) products are recomputed from their IN_STOCK StockPhone rows;
 * bulk-tracked products are never touched.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class StartupDataRepairTest {
    static final String STORE = "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d";
    static String db;
    static { try { db = Files.createTempDirectory("phonepro-repair-").resolve("test.db").toString().replace('\\', '/'); } catch (Exception ex) { throw new RuntimeException(ex); } }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> "jdbc:sqlite:" + db + "?journal_mode=WAL&busy_timeout=5000&foreign_keys=on");
        r.add("app.jwt.secret", () -> "test-only-secret-123456789012345678901234567890");
        r.add("app.security.encryption-key", () -> "test-only-encryption-key-12345678");
        r.add("app.security.emergency-pin-salt", () -> "test-only-salt-1234567890");
        r.add("app.license.signing-salt", () -> "test-only-salt-1234567890");
    }

    @Autowired StartupDataRepair repair;
    @Autowired JdbcTemplate jdbc;

    String product(int stock) {
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO products (id,store_id,name,product_type,active,cost_price,retail_price,current_stock,min_stock_alert,created_at,updated_at) VALUES (?,?,?,'PHONE',1,1,12.50,?,2,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",
                id, STORE, "P", stock);
        return id;
    }

    void unit(String productId, String status) {
        jdbc.update("INSERT INTO stock_phones (id,store_id,product_id,imei_1,status,condition_type,purchase_price,sale_price,created_at,updated_at) VALUES (?,?,?,? ,?,'USED',1,12.50,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",
                UUID.randomUUID().toString(), STORE, productId,
                UUID.randomUUID().toString().replace("-", "").substring(0, 15), status);
    }

    int stock(String productId) {
        return jdbc.queryForObject("SELECT current_stock FROM products WHERE id=?", Integer.class, productId);
    }

    @Test void counterIsRecomputedFromInStockUnits() {
        String p = product(99);
        unit(p, "IN_STOCK");
        unit(p, "IN_STOCK");
        unit(p, "SOLD");
        repair.repairUsedPhoneCounters();
        assertEquals(2, stock(p));
    }

    @Test void bulkProductWithoutUnitsIsUntouched() {
        String p = product(7);
        repair.repairUsedPhoneCounters();
        assertEquals(7, stock(p));
    }

    @Test void alreadyConsistentCounterIsUntouched() {
        String p = product(1);
        unit(p, "IN_STOCK");
        repair.repairUsedPhoneCounters();
        assertEquals(1, stock(p));
    }

    @Test void legacyPendingPasswordRowIsPurged() {
        jdbc.update("INSERT INTO system_settings (id, store_id, setting_key, setting_value, description, updated_at) VALUES (?, ?, 'license_pending_pwd', 'do-not-keep', 'Pending sync pwd', CURRENT_TIMESTAMP)",
                UUID.randomUUID().toString(), STORE);
        jdbc.update("INSERT INTO system_settings (id, store_id, setting_key, setting_value, description, updated_at) VALUES (?, ?, 'license_pending_email', 'a@b.c', 'Pending sync email', CURRENT_TIMESTAMP)",
                UUID.randomUUID().toString(), STORE);
        repair.purgeLegacyPendingPassword();
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM system_settings WHERE setting_key='license_pending_pwd'", Integer.class).intValue());
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM system_settings WHERE setting_key='license_pending_email'", Integer.class).intValue(),
                "other pending-sync keys are not credentials and must survive");
    }
}
