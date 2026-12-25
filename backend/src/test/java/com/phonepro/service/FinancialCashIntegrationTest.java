package com.phonepro.service;

import com.phonepro.controller.FinancialCashController;
import com.phonepro.security.AuthPrincipal;
import com.phonepro.dto.CreatePurchaseDto;
import com.phonepro.dto.CreatePurchaseItemDto;
import com.phonepro.dto.CreateRepairTicketDto;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class FinancialCashIntegrationTest {
    static final UUID STORE =
        UUID.fromString("a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d");
    static final UUID USER =
        UUID.fromString("00000000-0000-0000-0000-000000000001");

    static final String DB;
    static {
        try {
            DB = Files.createTempDirectory("phonepro-finance-test-")
                    .resolve("finance.db").toString().replace('\\', '/');
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
            () -> "jdbc:sqlite:" + DB +
                "?journal_mode=WAL&busy_timeout=5000&foreign_keys=on");
        registry.add("app.jwt.secret",
            () -> "test-only-secret-123456789012345678901234567890");
        registry.add("app.security.encryption-key",
            () -> "test-only-encryption-key-12345678");
        registry.add("app.security.emergency-pin-salt",
            () -> "test-only-salt-1234567890");
        registry.add("app.license.signing-salt",
            () -> "test-only-salt-1234567890");
    }

    @Autowired FinancialCashService finance;
    @Autowired FinancialDebtService debtService;
    @Autowired SupplierService supplierService;
    @Autowired RepairService repairService;
    @Autowired FinancialCashController controller;
    @Autowired JdbcTemplate jdbc;
    @Autowired jakarta.persistence.EntityManager entityManager;
    @Autowired PlatformTransactionManager transactionManager;

    final AuthPrincipal owner = new AuthPrincipal(USER, STORE, "admin", "OWNER");

    @BeforeEach
    void authenticate() {
        var auth = new UsernamePasswordAuthenticationToken(
            owner, null, List.of(new SimpleGrantedAuthority("ROLE_OWNER")));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @Transactional
    void cashPurchaseRecordsActualPayment() {
        UUID productId = UUID.randomUUID();
        jdbc.update(
            "INSERT INTO products " +
            "(id, store_id, name, product_type, active, cost_price, retail_price, " +
            "current_stock, min_stock_alert, created_at, updated_at) " +
            "VALUES (?, ?, 'Finance test', 'ACCESSORY', 1, 5, 12.50, 0, 2, " +
            "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
            productId.toString(), STORE.toString());

        CreatePurchaseItemDto item = new CreatePurchaseItemDto();
        item.setProductId(productId);
        item.setQuantity(2);
        item.setUnitCost(new BigDecimal("5.00"));

        CreatePurchaseDto dto = new CreatePurchaseDto();
        dto.setStoreId(STORE);
        dto.setUserId(USER);
        dto.setItems(List.of(item));
        dto.setPaymentMethod("CASH");
        dto.setPaidAmount(new BigDecimal("6.00"));

        var purchase = supplierService.createPurchase(dto, "test");

        Long amount = jdbc.queryForObject(
            "SELECT amount_minor FROM financial_cash_movements " +
            "WHERE source_type='PURCHASE' AND source_id=?",
            Long.class, purchase.getId().toString());

        assertEquals(600L, amount.longValue());
        assertEquals(0, purchase.getBalanceDue().compareTo(new BigDecimal("4.00")));
        Long debt = jdbc.queryForObject(
            "SELECT remaining_minor FROM financial_obligations " +
            "WHERE store_id=? AND source_type='PURCHASE' AND source_id=? " +
            "AND direction='PAYABLE'",
            Long.class, STORE.toString(), purchase.getId().toString());
        assertEquals(400L, debt.longValue());

        entityManager.flush();
        String debtId = jdbc.queryForObject(
            "SELECT id FROM financial_obligations " +
            "WHERE store_id=? AND source_type='PURCHASE' AND source_id=?",
            String.class, STORE.toString(), purchase.getId().toString());

        UUID requestId = UUID.randomUUID();
        debtService.pay(owner, UUID.fromString(debtId), requestId,
            new BigDecimal("2.00"), "CASH");

        Long remaining = jdbc.queryForObject(
            "SELECT remaining_minor FROM financial_obligations WHERE id=?",
            Long.class, debtId);
        Long cashPayment = jdbc.queryForObject(
            "SELECT amount_minor FROM financial_cash_movements " +
            "WHERE source_type='DEBT_PAYMENT' AND source_id=? AND direction='OUT'",
            Long.class, requestId.toString());

        assertEquals(200L, remaining.longValue());
        assertEquals(200L, cashPayment.longValue());

        assertThrows(RuntimeException.class, () ->
            debtService.pay(owner, UUID.fromString(debtId), requestId,
                new BigDecimal("2.00"), "CASH"));
    }

    @Test
    @Transactional
    void repairDepositAndPaymentRecordCash() {
        CreateRepairTicketDto dto = new CreateRepairTicketDto();
        dto.setStoreId(STORE);
        dto.setUserId(USER);
        dto.setCustomerName("Finance test customer");
        dto.setCustomerPhone("099" + UUID.randomUUID().toString().substring(0, 7));
        dto.setBrandName("Finance test brand");
        dto.setModelName("Finance test model");
        dto.setProblemDescription("Test repair");
        dto.setLaborCost(new BigDecimal("20.00"));
        dto.setEstimatedCost(new BigDecimal("20.00"));
        dto.setDepositAmount(new BigDecimal("7.50"));
        dto.setPaymentMethod("CASH");

        var ticket = repairService.createTicket(dto);
        var payment = repairService.addPayment(
            ticket.getId(), new BigDecimal("2.50"),
            "FINAL_PAYMENT", "CASH", USER, "test");

        Long paymentAmount = jdbc.queryForObject(
            "SELECT amount_minor FROM financial_cash_movements " +
            "WHERE source_type='REPAIR_PAYMENT' AND source_id=?",
            Long.class, payment.getId().toString());

        entityManager.flush();
        Long repairCash = jdbc.queryForObject(
            "SELECT COALESCE(SUM(amount_minor), 0) " +
            "FROM financial_cash_movements WHERE source_type='REPAIR_PAYMENT' " +
            "AND source_id IN " +
            "(SELECT id FROM repair_payments WHERE ticket_id=?)",
            Long.class, ticket.getId().toString());

        assertEquals(250L, paymentAmount.longValue());
        assertEquals(1000L, repairCash.longValue());
    }

    @Test
    @Transactional
    void cashIsRecordedButElectronicPaymentIsNotCash() {
        UUID cashId = UUID.randomUUID();
        UUID cardId = UUID.randomUUID();

        finance.recordCash(STORE, USER, "IN", new BigDecimal("12.50"),
            "CASH", "TEST", cashId, "cash");
        finance.recordCash(STORE, USER, "IN", new BigDecimal("25.00"),
            "CARD", "TEST", cardId, "card");

        Long amount = jdbc.queryForObject(
            "SELECT amount_minor FROM financial_cash_movements " +
            "WHERE source_type='TEST' AND source_id=?",
            Long.class, cashId.toString());
        Integer cardCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM financial_cash_movements " +
            "WHERE source_type='TEST' AND source_id=?",
            Integer.class, cardId.toString());

        assertEquals(1250L, amount.longValue());
        assertEquals(0, cardCount.intValue());
    }

    @Test
    @Transactional
    void forgedActorAndInvalidAmountAreRejected() {
        assertThrows(AccessDeniedException.class, () ->
            finance.recordCash(STORE, UUID.randomUUID(), "IN",
                new BigDecimal("1.00"), "CASH",
                "TEST", UUID.randomUUID(), "forged"));

        assertThrows(IllegalArgumentException.class, () ->
            finance.recordCash(STORE, USER, "IN",
                new BigDecimal("-1.00"), "CASH",
                "TEST", UUID.randomUUID(), "invalid"));
    }

    @Test
    void cashMovementRollsBackWithItsTransaction() {
        UUID source = UUID.randomUUID();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {
            finance.recordCash(STORE, USER, "OUT", new BigDecimal("3.25"),
                "CASH", "TEST", source, "rollback");
            status.setRollbackOnly();
        });

        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM financial_cash_movements " +
            "WHERE source_type='TEST' AND source_id=?",
            Integer.class, source.toString());
        assertEquals(0, count.intValue());
    }

    @Test
    @Transactional
    void manualMovementUsesRequestIdAndRejectsDuplicate() {
        UUID requestId = UUID.randomUUID();
        var input = new FinancialCashController.ManualMovement(
            requestId, "IN", new BigDecimal("10.00"), "opening cash");

        assertEquals(requestId.toString(),
            controller.addManual(owner, input).get("requestId"));

        assertThrows(RuntimeException.class,
            () -> controller.addManual(owner, input));
    }
}