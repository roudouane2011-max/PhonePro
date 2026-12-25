package com.phonepro.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Idempotent data repairs that must hold on EVERY boot, not just once:
 * they run after the schema migrations (SqliteMigrationRunner is an
 * InitializingBean) and are written as no-ops when the data already
 * satisfies the invariant, so a healthy database is never touched.
 */
@Component
public class StartupDataRepair implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(StartupDataRepair.class);

    private final JdbcTemplate jdbc;

    public StartupDataRepair(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
        repairUsedPhoneCounters();
        purgeLegacyPendingPassword();
    }

    /**
     * Older builds wrote the trial-registration password in plaintext to
     * system_settings as "license_pending_pwd" (with a literal "123456"
     * fallback) and never read or cleared it. The write is gone; delete the
     * leftover rows so no shop database keeps a credential forever.
     */
    void purgeLegacyPendingPassword() {
        int removed = jdbc.update("DELETE FROM system_settings WHERE setting_key = 'license_pending_pwd'");
        if (removed > 0) {
            log.info("[REPAIR] Removed {} leftover license_pending_pwd row(s)", removed);
        }
    }

    /**
     * Used phones are unit-tracked: every purchase adds one StockPhone row
     * and every sale claims exactly one row, so for any product that has
     * StockPhone rows the catalog counter (products.current_stock) must equal
     * the number of IN_STOCK rows. Installs written before the purchase-side
     * increment existed carry a counter stuck at 1 with several units in
     * stock, which makes the extra units unsellable; recompute those
     * counters from the unit rows. Products without StockPhone rows are
     * bulk-tracked and are never touched.
     */
    void repairUsedPhoneCounters() {
        int updated = jdbc.update("""
                UPDATE products
                SET current_stock = (
                    SELECT COUNT(*) FROM stock_phones sp
                    WHERE sp.product_id = products.id AND sp.status = 'IN_STOCK' AND sp.deleted_at IS NULL
                )
                WHERE id IN (SELECT product_id FROM stock_phones WHERE product_id IS NOT NULL)
                  AND current_stock <> (
                    SELECT COUNT(*) FROM stock_phones sp
                    WHERE sp.product_id = products.id AND sp.status = 'IN_STOCK' AND sp.deleted_at IS NULL
                  )
                """);
        if (updated > 0) {
            log.info("[REPAIR] Recomputed current_stock from StockPhone unit rows for {} product(s)", updated);
        }
    }
}
