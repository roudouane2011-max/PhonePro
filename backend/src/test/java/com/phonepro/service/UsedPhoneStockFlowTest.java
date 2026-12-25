package com.phonepro.service;

import com.phonepro.domain.model.UsedPhonePurchase;
import com.phonepro.dto.CreateSaleDto;
import com.phonepro.dto.CreateSaleItemDto;
import com.phonepro.dto.PurchaseUsedPhoneDto;
import com.phonepro.security.AuthPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Phase 0 fix 1: the catalog counter of a used-phone product must mirror its
 * StockPhone unit rows. Before the fix a repeat purchase reused the product
 * without incrementing the counter (stuck at 1), so the second identical
 * phone could never be sold.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class UsedPhoneStockFlowTest {
    static final String STORE = "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d";
    static final String USER = "00000000-0000-0000-0000-000000000001";
    static final String SAMSUNG = "221ffc9a-9703-50a2-87b4-f97dd06acdd4";
    static final String SKU = "USED-GALAXY-A54-GRADE_B";
    static String db;
    static { try { db = Files.createTempDirectory("phonepro-used-stock-").resolve("test.db").toString().replace('\\', '/'); } catch (Exception ex) { throw new RuntimeException(ex); } }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> "jdbc:sqlite:" + db + "?journal_mode=WAL&busy_timeout=5000&foreign_keys=on");
        r.add("app.jwt.secret", () -> "test-only-secret-123456789012345678901234567890");
        r.add("app.security.encryption-key", () -> "test-only-encryption-key-12345678");
        r.add("app.security.emergency-pin-salt", () -> "test-only-salt-1234567890");
        r.add("app.license.signing-salt", () -> "test-only-salt-1234567890");
    }

    @Autowired UsedPhoneService usedPhones;
    @Autowired SaleService sales;
    @Autowired JdbcTemplate jdbc;

    AuthPrincipal principal = new AuthPrincipal(UUID.fromString(USER), UUID.fromString(STORE), "admin", "OWNER");

    UsedPhonePurchase buy(String imei) {
        PurchaseUsedPhoneDto dto = new PurchaseUsedPhoneDto();
        dto.setStoreId(UUID.fromString(STORE));
        dto.setUserId(UUID.fromString(USER));
        dto.setSellerFullName("Test Seller");
        dto.setSellerPhone("0661112233");
        dto.setSellerIdNumber("123456789012345678");
        dto.setBrandId(UUID.fromString(SAMSUNG));
        dto.setModelName("Galaxy A54");
        dto.setImei1(imei);
        dto.setConditionGrade("GRADE_B");
        dto.setPurchasePrice(new BigDecimal("50000"));
        dto.setIntendedSellingPrice(new BigDecimal("60000"));
        return usedPhones.purchaseUsedPhone(dto, "test");
    }

    int counter() {
        return jdbc.queryForObject("SELECT current_stock FROM products WHERE store_id=? AND sku=?", Integer.class, STORE, SKU);
    }

    void sell(String imei) {
        String productId = jdbc.queryForObject("SELECT product_id FROM stock_phones WHERE imei_1=?", String.class, imei);
        String stockPhoneId = jdbc.queryForObject("SELECT id FROM stock_phones WHERE imei_1=?", String.class, imei);
        CreateSaleItemDto item = new CreateSaleItemDto();
        item.setProductId(UUID.fromString(productId));
        item.setStockPhoneId(UUID.fromString(stockPhoneId));
        item.setQuantity(1);
        CreateSaleDto dto = new CreateSaleDto();
        dto.setItems(List.of(item));
        sales.createSale(dto, principal, "test");
    }

    @Test void twoIdenticalUsedPhonesCanBothBeSold() {
        buy("321346543215421");
        assertEquals(1, counter());
        buy("321346543215422");
        assertEquals(2, counter(), "repeat purchase must increment the catalog counter");

        sell("321346543215421");
        assertEquals(1, counter());
        sell("321346543215422");
        assertEquals(0, counter());
        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM stock_phones WHERE status='SOLD'", Integer.class).intValue());
    }
}
