package com.phonepro.service;

import com.phonepro.dto.*;
import com.phonepro.security.AuthPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import java.nio.file.Files;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class SaleSqliteIntegrationTest {
    static final String STORE = "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d";
    static final String USER = "00000000-0000-0000-0000-000000000001";
    static String db;
    static { try { db = Files.createTempDirectory("phonepro-sale-test-").resolve("test.db").toString().replace('\\','/'); } catch (Exception ex) { throw new RuntimeException(ex); } }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> "jdbc:sqlite:" + db + "?journal_mode=WAL&busy_timeout=5000&foreign_keys=on");
        r.add("app.jwt.secret", () -> "test-only-secret-123456789012345678901234567890");
        r.add("app.security.encryption-key", () -> "test-only-encryption-key-12345678");
        r.add("app.security.emergency-pin-salt", () -> "test-only-salt-1234567890");
        r.add("app.license.signing-salt", () -> "test-only-salt-1234567890");
    }
    @Autowired SaleService service;
    @Autowired JdbcTemplate jdbc;
    AuthPrincipal principal = new AuthPrincipal(UUID.fromString(USER), UUID.fromString(STORE), "admin", "OWNER");
    String product(int stock) {
        String id=UUID.randomUUID().toString();
        jdbc.update("INSERT INTO products (id,store_id,name,product_type,active,cost_price,retail_price,current_stock,min_stock_alert,created_at,updated_at) VALUES (?,?,?,'ACCESSORY',1,1,12.50,?,2,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",id,STORE,"Test",stock);
        return id;
    }
    String phone(String product) {
        String id=UUID.randomUUID().toString();
        String imei=UUID.randomUUID().toString().replace("-","").substring(0,15);
        jdbc.update("INSERT INTO stock_phones (id,store_id,product_id,imei_1,status,condition_type,purchase_price,sale_price,created_at,updated_at) VALUES (?,?,?,?,'IN_STOCK','NEW',1,12.50,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",id,STORE,product,imei);
        return id;
    }
    CreateSaleItemDto item(String product, String phone) {
        CreateSaleItemDto i=new CreateSaleItemDto(); i.setProductId(UUID.fromString(product)); i.setQuantity(1); i.setUnitPrice(new BigDecimal("12.50")); if(phone!=null)i.setStockPhoneId(UUID.fromString(phone)); return i;
    }
    CreateSaleDto sale(CreateSaleItemDto... items) { CreateSaleDto d=new CreateSaleDto(); d.setItems(Arrays.asList(items)); return d; }
    int stock(String id) { return jdbc.queryForObject("SELECT current_stock FROM products WHERE id=?",Integer.class,id); }
    String status(String id) { return jdbc.queryForObject("SELECT status FROM stock_phones WHERE id=?",String.class,id); }
    @Test void consecutiveInvoicesAndRollbackAreAtomic() {
        String p = product(3);
        long before = jdbc.queryForObject("SELECT last_value FROM sale_invoice_counter WHERE id=1", Long.class);
        var first = service.createSale(sale(item(p,null)), principal, "test");
        assertEquals(Long.toString(before + 1), first.getInvoiceNumber());
        String empty = product(0);
        assertThrows(RuntimeException.class, () -> service.createSale(sale(item(empty,null)), principal, "test"));
        assertEquals(before + 1, jdbc.queryForObject("SELECT last_value FROM sale_invoice_counter WHERE id=1", Long.class));
        var second = service.createSale(sale(item(p,null)), principal, "test");
        assertEquals(Long.toString(before + 2), second.getInvoiceNumber());
    }
    @Test void cashSaleRecordsNetCashButCardDoesNot() {
        String p = product(2);

        CreateSaleDto cashSale = sale(item(p, null));
        cashSale.setPaymentMethod("CASH");
        cashSale.setPaidAmount(new BigDecimal("20.00"));
        var savedCash = service.createSale(cashSale, principal, "test");

        Long amount = jdbc.queryForObject(
            "SELECT amount_minor FROM financial_cash_movements " +
            "WHERE store_id=? AND source_type='SALE' AND source_id=?",
            Long.class, STORE, savedCash.getId().toString()
        );
        assertEquals(1250L, amount.longValue());

        CreateSaleDto cardSale = sale(item(p, null));
        cardSale.setPaymentMethod("CARD");
        cardSale.setPaidAmount(new BigDecimal("12.50"));
        var savedCard = service.createSale(cardSale, principal, "test");

        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM financial_cash_movements " +
            "WHERE store_id=? AND source_type='SALE' AND source_id=?",
            Integer.class, STORE, savedCard.getId().toString()
        );
        assertEquals(0, count.intValue());
    }

    @Test void partiallyPaidSaleCreatesReceivable() {
        String p = product(1);
        CreateSaleDto dto = sale(item(p, null));
        dto.setPaidAmount(new BigDecimal("2.50"));
        var saved = service.createSale(dto, principal, "test");

        Long remaining = jdbc.queryForObject(
            "SELECT remaining_minor FROM financial_obligations " +
            "WHERE store_id=? AND source_type='SALE' AND source_id=? " +
            "AND direction='RECEIVABLE'",
            Long.class, STORE, saved.getId().toString());

        assertEquals(1000L, remaining.longValue());
    }

    @Test void saleAndOverSaleAgainstActualDatabase() {
        String p=product(1); var saved=service.createSale(sale(item(p,null)),principal,"test");
        assertNotNull(saved.getId()); assertEquals(0,stock(p));
        assertThrows(RuntimeException.class,()->service.createSale(sale(item(p,null)),principal,"test"));
        assertEquals(0,stock(p)); assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM sale_items WHERE product_id=?",Integer.class,p));
    }
    @Test void failedSecondItemRollsBackFirstPhoneAndStock() {
        String p=product(1), ph=phone(p), empty=product(0);
        assertThrows(RuntimeException.class,()->service.createSale(sale(item(p,ph),item(empty,null)),principal,"test"));
        assertEquals(1,stock(p)); assertEquals("IN_STOCK",status(ph));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM sale_items WHERE product_id=?",Integer.class,p));
    }
    @Test void phoneSaleAndWrongProductAreHandled() {
        String p=product(1), other=product(1), ph=phone(p);
        assertThrows(RuntimeException.class, () -> service.createSale(sale(item(other,ph)),principal,"test"));
        assertEquals(1, stock(other)); assertEquals("IN_STOCK",status(ph));
        service.createSale(sale(item(p,ph)),principal,"test");
        assertEquals(0,stock(p)); assertEquals("SOLD",status(ph));
        assertThrows(RuntimeException.class, () -> service.createSale(sale(item(p,ph)),principal,"test"));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM sale_items WHERE product_id=?",Integer.class,p));
    }
    @Test void duplicatePhoneInCartRollsBack() {
        String p=product(2), ph=phone(p);
        assertThrows(RuntimeException.class, () -> service.createSale(sale(item(p,ph),item(p,ph)),principal,"test"));
        assertEquals(2,stock(p)); assertEquals("IN_STOCK",status(ph));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM sale_items WHERE product_id=?",Integer.class,p));
    }
    @Test void adjustmentsRequireCurrentOwnerAndCannotExceedSubtotal() {
        String p=product(3);
        AuthPrincipal tech = new AuthPrincipal(UUID.fromString("00000000-0000-0000-0000-000000000002"), UUID.fromString(STORE), "technicien", "TECHNICIAN");
        CreateSaleDto discounted=sale(item(p,null)); discounted.setDiscountAmount(new BigDecimal("2.00"));
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> service.createSale(discounted,tech,"test"));
        CreateSaleDto taxed=sale(item(p,null)); taxed.setTaxAmount(new BigDecimal("1.00"));
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> service.createSale(taxed,tech,"test"));
        assertEquals(3,stock(p));
        discounted.setDiscountAmount(new BigDecimal("13.00")); discounted.setTaxAmount(new BigDecimal("1.00"));
        assertThrows(IllegalArgumentException.class, () -> service.createSale(discounted,principal,"test"));
        assertEquals(3,stock(p));
        discounted.setDiscountAmount(new BigDecimal("2.00"));
        var saved=service.createSale(discounted,principal,"test");
        assertEquals(0,saved.getTotalAmount().compareTo(new BigDecimal("11.50")));
        assertEquals(2,stock(p));
    }
    @Test void staleOwnerRoleCannotBypassDatabaseRole() {
        String p=product(1);
        AuthPrincipal stale = new AuthPrincipal(UUID.fromString("00000000-0000-0000-0000-000000000002"), UUID.fromString(STORE), "technicien", "OWNER");
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> service.createSale(sale(item(p,null)),stale,"test"));
        assertEquals(1,stock(p));
    }
    @Test void concurrentSalesNeverSellLastUnitTwice() throws Exception {
        String p=product(1); ExecutorService pool=Executors.newFixedThreadPool(2); CountDownLatch start=new CountDownLatch(1);
        Callable<Boolean> task=()-> { start.await(); try {service.createSale(sale(item(p,null)),principal,"test");return true;} catch (RuntimeException ex) {return false;} };
        try { Future<Boolean> a=pool.submit(task), b=pool.submit(task); start.countDown(); boolean one=a.get(20,TimeUnit.SECONDS), two=b.get(20,TimeUnit.SECONDS); assertTrue(one ^ two, "exactly one must commit"); assertEquals(0,stock(p)); assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM sale_items WHERE product_id=?",Integer.class,p)); }
        finally {pool.shutdownNow();}
    }
}
