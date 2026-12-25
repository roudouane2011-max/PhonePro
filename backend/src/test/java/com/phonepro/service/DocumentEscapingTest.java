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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Phase 0 fix 6: user-controlled values interpolated into the repair
 * receipt and the used-phone purchase contract must be HTML-escaped
 * (previously only the settings footer/terms were).
 */
class DocumentEscapingTest {

    private final Map<String, String> rows = new HashMap<>();
    private RepairService repairService;
    private UsedPhoneService usedPhoneService;

    private final UUID storeId = UUID.randomUUID();
    private final UUID ticketId = UUID.randomUUID();
    private final UUID purchaseId = UUID.randomUUID();
    private Store store;

    @BeforeEach
    void setUp() {
        rows.clear();
        rows.put(StoreSettingsService.KEY_RECEIPT_SHOW_RC_NIF, "true");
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
        StoreSettingsService settings = new StoreSettingsService(settingsRepository);

        store = Store.builder().id(storeId).code("PP-1")
                .name("Shop <PhonePro> & Fils").address("Rue & Paix <Alger>").phone("0550&1")
                .rcNumber("RC<123>").nif("NIF&456").build();

        DeviceBrand brand = DeviceBrand.builder().name("Sam<sung").build();
        DeviceModel model = DeviceModel.builder().brand(brand).modelName("Galaxy A54").build();
        Customer customer = Customer.builder()
                .fullName("<script>alert(1)</script>").phone("0550&123").build();
        RepairTicket ticket = RepairTicket.builder()
                .id(ticketId).storeId(storeId).ticketNumber("REP-2026-00001")
                .customer(customer).deviceBrand(brand).deviceModel(model)
                .imeiOrSerial("123<456").color("Rouge > Bleu")
                .problemDescription("Ecran <b>casse</b> & vitre")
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
        purchase.setPurchaseNumber("UPP-2026-00001");
        purchase.setSellerFullName("Vendeur <b>Test</b>");
        purchase.setSellerPhone("0661&2");
        purchase.setSellerIdType("CIN");
        purchase.setSellerIdEncrypted("cipher");
        purchase.setSellerAddress("Quartier <Salam> & Paix");
        purchase.setDeviceModel(model);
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

    @Test void receiptEscapesCustomerDeviceProblemAndStoreFields() {
        String html = repairService.generateIntakeReceiptHtml(ticketId);
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"), "customer name must be escaped");
        assertFalse(html.contains("<script>alert"), "raw script tag must not reach the receipt");
        assertTrue(html.contains("Ecran &lt;b&gt;casse&lt;/b&gt; &amp; vitre"), "problem description must be escaped");
        assertTrue(html.contains("Sam&lt;sung"), "device brand must be escaped");
        assertTrue(html.contains("123&lt;456"), "IMEI must be escaped");
        assertTrue(html.contains("Rouge &gt; Bleu"), "color must be escaped");
        assertTrue(html.contains("0550&amp;123"), "customer phone must be escaped");
        assertTrue(html.contains("Shop &lt;PhonePro&gt; &amp; Fils"), "store name must be escaped");
        assertTrue(html.contains("Rue &amp; Paix &lt;Alger&gt;"), "store address must be escaped");
        assertTrue(html.contains("RC&lt;123&gt;"), "RC must be escaped");
        assertTrue(html.contains("NIF&amp;456"), "NIF must be escaped");
    }

    @Test void contractEscapesSellerAndStoreAddress() {
        String html = usedPhoneService.generatePoliceContractHtml(purchaseId);
        assertTrue(html.contains("Vendeur &lt;b&gt;Test&lt;/b&gt;"), "seller name must be escaped");
        assertFalse(html.contains("Vendeur <b>Test</b>"), "raw seller name must not reach the contract");
        assertTrue(html.contains("0661&amp;2"), "seller phone must be escaped");
        assertTrue(html.contains("Quartier &lt;Salam&gt; &amp; Paix"), "seller address must be escaped");
        assertTrue(html.contains("Rue &amp; Paix &lt;Alger&gt;"), "store address must be escaped");
    }
}
