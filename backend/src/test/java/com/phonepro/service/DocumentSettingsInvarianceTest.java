package com.phonepro.service;

import com.phonepro.common.security.AesGcmEncryptionService;
import com.phonepro.domain.model.Customer;
import com.phonepro.domain.model.DeviceBrand;
import com.phonepro.domain.model.DeviceModel;
import com.phonepro.domain.model.RepairTicket;
import com.phonepro.domain.model.Store;
import com.phonepro.domain.model.SystemSetting;
import com.phonepro.domain.model.UsedPhonePurchase;
import com.phonepro.domain.repository.AuditLogRepository;
import com.phonepro.domain.repository.CustomerRepository;
import com.phonepro.domain.repository.DeviceBrandRepository;
import com.phonepro.domain.repository.DeviceModelRepository;
import com.phonepro.domain.repository.ImeiBlacklistRepository;
import com.phonepro.domain.repository.ProductCategoryRepository;
import com.phonepro.domain.repository.ProductRepository;
import com.phonepro.domain.repository.RepairPaymentRepository;
import com.phonepro.domain.repository.RepairTicketPartRepository;
import com.phonepro.domain.repository.RepairTicketPhotoRepository;
import com.phonepro.domain.repository.RepairTicketRepository;
import com.phonepro.domain.repository.StockPhoneRepository;
import com.phonepro.domain.repository.StoreRepository;
import com.phonepro.domain.repository.SystemSettingRepository;
import com.phonepro.domain.repository.UsedPhonePurchaseRepository;
import com.phonepro.domain.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Defaults-invariance for the two printable documents: with no settings rows
 * (or rows equal to the defaults) the receipt and the contract must render
 * exactly as the pre-settings code did — the only sanctioned difference is
 * the neutral "-" phone fallback when the store has no phone number (the old
 * fallback was a hardcoded personal number, removed on the owner's order).
 */
class DocumentSettingsInvarianceTest {

    private final Map<String, String> rows = new HashMap<>();
    private StoreSettingsService settings;
    private RepairService repairService;
    private UsedPhoneService usedPhoneService;

    private final UUID storeId = UUID.randomUUID();
    private final UUID ticketId = UUID.randomUUID();
    private final UUID purchaseId = UUID.randomUUID();
    private Store store;

    @BeforeEach
    void setUp() {
        rows.clear();
        SystemSettingRepository settingsRepository = mock(SystemSettingRepository.class);
        when(settingsRepository.findByStoreIdAndSettingKey(any(), any())).thenAnswer(inv -> {
            String value = rows.get(inv.getArgument(1));
            return value == null ? Optional.empty() : Optional.of(SystemSetting.builder()
                    .storeId(inv.getArgument(0)).settingKey(inv.getArgument(1)).settingValue(value).build());
        });
        when(settingsRepository.findByStoreId(any())).thenAnswer(inv -> rows.entrySet().stream()
                .map(e -> SystemSetting.builder().storeId(inv.getArgument(0))
                        .settingKey(e.getKey()).settingValue(e.getValue()).build())
                .toList());
        settings = new StoreSettingsService(settingsRepository);

        store = Store.builder().id(storeId).code("PP-1").name("محل النور")
                .address("المنيعة").rcNumber("RC-123").nif("NIF-456").build(); // phone intentionally null

        DeviceBrand samsung = DeviceBrand.builder().name("Samsung").build();
        DeviceModel a54 = DeviceModel.builder().brand(samsung).modelName("Galaxy A54").build();
        Customer customer = Customer.builder().fullName("زبون تجريبي").phone("0550000000").build();
        RepairTicket ticket = RepairTicket.builder()
                .id(ticketId).storeId(storeId).ticketNumber("REP-2026-00001")
                .customer(customer).deviceBrand(samsung).deviceModel(a54)
                .imeiOrSerial("123456789012345").problemDescription("شاشة مكسورة")
                .estimatedCost(new BigDecimal("8000")).depositAmount(new BigDecimal("2000"))
                .balanceDue(new BigDecimal("6000")).createdAt(Instant.now())
                .build();

        RepairTicketRepository ticketRepository = mock(RepairTicketRepository.class);
        when(ticketRepository.findById(ticketId)).thenReturn(Optional.of(ticket));
        StoreRepository storeRepository = mock(StoreRepository.class);
        when(storeRepository.findById(storeId)).thenReturn(Optional.of(store));

        repairService = new RepairService(
                ticketRepository,
                mock(com.phonepro.domain.repository.RepairTicketStatusHistoryRepository.class),
                mock(RepairTicketPartRepository.class),
                mock(RepairPaymentRepository.class),
                mock(RepairTicketPhotoRepository.class),
                mock(ImeiBlacklistRepository.class),
                mock(CustomerRepository.class),
                mock(DeviceBrandRepository.class),
                mock(DeviceModelRepository.class),
                mock(ProductRepository.class),
                storeRepository,
                mock(AuditLogRepository.class),
                mock(AesGcmEncryptionService.class),
                mock(FinancialCashService.class),
                settings,
                mock(DocumentNumberService.class));

        UsedPhonePurchase purchase = new UsedPhonePurchase();
        purchase.setId(purchaseId);
        purchase.setStore(store);
        purchase.setPurchaseNumber("UPP-2026-50786");
        purchase.setSellerFullName("بائع تجريبي");
        purchase.setSellerPhone("0661112233");
        purchase.setSellerIdType("CIN");
        purchase.setSellerIdEncrypted("cipher");
        purchase.setSellerAddress("المنيعة");
        purchase.setDeviceModel(a54);
        purchase.setImei1("321346543215421");
        purchase.setBatteryHealthPct(88);
        purchase.setConditionGrade("GRADE_B");
        purchase.setPurchasePrice(new BigDecimal("50000"));
        purchase.setCreatedAt(Instant.now());

        UsedPhonePurchaseRepository purchaseRepository = mock(UsedPhonePurchaseRepository.class);
        when(purchaseRepository.findById(purchaseId)).thenReturn(Optional.of(purchase));
        AesGcmEncryptionService encryption = mock(AesGcmEncryptionService.class);
        when(encryption.decrypt("cipher")).thenReturn("123456789012345678");

        usedPhoneService = new UsedPhoneService(
                purchaseRepository,
                mock(StockPhoneRepository.class),
                mock(ImeiBlacklistRepository.class),
                mock(DeviceBrandRepository.class),
                mock(DeviceModelRepository.class),
                mock(ProductRepository.class),
                mock(ProductCategoryRepository.class),
                storeRepository,
                mock(UserRepository.class),
                mock(AuditLogRepository.class),
                encryption,
                settings,
                mock(DocumentNumberService.class));
    }

    private void saveAllDefaultsAsRows() {
        rows.putAll(StoreSettingsService.DEFAULTS);
    }

    // ------------------------------------------------------------------
    // Receipt
    // ------------------------------------------------------------------

    @Test
    void receiptDefaultsMatchHistoricalTemplate() {
        String html = repairService.generateIntakeReceiptHtml(ticketId);
        assertTrue(html.contains("@page { margin: 0; size: 80mm auto; }"), "default paper is 80mm");
        assertTrue(html.contains("width: 78mm;"), "default body width is 78mm");
        assertFalse(html.contains("<script"), "no auto-print script by default");
        assertFalse(html.contains("سجل تجاري:"), "no RC/NIF line by default");
        // neutral fallback: the old hardcoded personal number is gone
        assertTrue(html.contains("الهاتف: -"));
        assertFalse(html.contains("0660395352"));
    }

    @Test
    void receiptWithDefaultRowsIsByteIdenticalToNoRows() {
        String withoutRows = repairService.generateIntakeReceiptHtml(ticketId);
        saveAllDefaultsAsRows();
        String withDefaultRows = repairService.generateIntakeReceiptHtml(ticketId);
        assertEquals(withoutRows, withDefaultRows);
    }

    @Test
    void receiptAppliesSavedSettings() {
        rows.put(StoreSettingsService.KEY_RECEIPT_PAPER, "mm58");
        rows.put(StoreSettingsService.KEY_RECEIPT_AUTO_PRINT, "true");
        rows.put(StoreSettingsService.KEY_RECEIPT_SHOW_RC_NIF, "true");
        rows.put(StoreSettingsService.KEY_RECEIPT_FOOTER, "شكراً لثقتكم بنا");
        String html = repairService.generateIntakeReceiptHtml(ticketId);
        assertTrue(html.contains("size: 58mm auto"));
        assertTrue(html.contains("width: 56mm;"));
        assertTrue(html.contains("<script>window.addEventListener('load'"));
        assertTrue(html.contains("سجل تجاري: RC-123"));
        assertTrue(html.contains("الرقم الجبائي: NIF-456"));
        assertTrue(html.contains("شكراً لثقتكم بنا"));
    }

    @Test
    void receiptPaperA4() {
        rows.put(StoreSettingsService.KEY_RECEIPT_PAPER, "a4");
        String html = repairService.generateIntakeReceiptHtml(ticketId);
        assertTrue(html.contains("size: A4; }"));
        assertTrue(html.contains("width: 100%;"));
    }

    // ------------------------------------------------------------------
    // Contract
    // ------------------------------------------------------------------

    @Test
    void contractDefaultsMatchHistoricalTemplate() {
        String html = usedPhoneService.generatePoliceContractHtml(purchaseId);
        assertTrue(html.contains(StoreSettingsService.DEFAULT_CONTRACT_CLAUSES),
                "default clauses render verbatim");
        assertTrue(html.contains("رابعاً: الإقرار والتصريح الشرفي القانوني للبائع"));
        assertTrue(html.contains("بصمة الإبهام الأيمن"), "thumbprint box intact");
        assertFalse(html.contains("0660395352"));
        assertTrue(html.contains("<span class=\"ltr\">-</span>"), "neutral phone fallback");
    }

    @Test
    void contractWithDefaultRowsIsByteIdenticalToNoRows() {
        String withoutRows = usedPhoneService.generatePoliceContractHtml(purchaseId);
        saveAllDefaultsAsRows();
        String withDefaultRows = usedPhoneService.generatePoliceContractHtml(purchaseId);
        assertEquals(withoutRows, withDefaultRows);
    }

    @Test
    void contractAppliesCustomClausesAndFooter() {
        rows.put(StoreSettingsService.KEY_CONTRACT_CLAUSES, "بنود مخصصة: يقر البائع بملكية الجهاز.");
        rows.put(StoreSettingsService.KEY_CONTRACT_FOOTER, "محل النور — المنيعة");
        String html = usedPhoneService.generatePoliceContractHtml(purchaseId);
        assertTrue(html.contains("بنود مخصصة: يقر البائع بملكية الجهاز."));
        assertFalse(html.contains("المسؤولية الجزائية والمدنية الكاملة"));
        assertTrue(html.contains("رابعاً: الإقرار والتصريح الشرفي القانوني للبائع"),
                "section structure stays even with custom clauses");
        int footerAt = html.indexOf("محل النور — المنيعة");
        int buttonAt = html.indexOf("<button class=\"print-btn no-print\"");
        assertTrue(footerAt >= 0 && buttonAt > footerAt, "custom footer sits above the print button");
    }

    @Test
    void contractPreviewUsesDraftsAndSampleData() {
        String html = usedPhoneService.generateContractPreviewHtml(store, "مسودة بنود للمعاينة", "تذييل مسودة");
        assertTrue(html.contains("اسم البائع (معاينة)"));
        assertTrue(html.contains("مسودة بنود للمعاينة"));
        assertTrue(html.contains("تذييل مسودة"));
        assertTrue(html.contains("محل النور"), "preview uses the real store profile");
    }
}
