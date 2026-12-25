package com.phonepro.service;

import com.phonepro.common.security.AesGcmEncryptionService;
import com.phonepro.domain.model.*;
import com.phonepro.domain.repository.*;
import com.phonepro.dto.PurchaseUsedPhoneDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class UsedPhoneService {

    private final UsedPhonePurchaseRepository usedPurchaseRepository;
    private final StockPhoneRepository stockPhoneRepository;
    private final ImeiBlacklistRepository blacklistRepository;
    private final DeviceBrandRepository brandRepository;
    private final DeviceModelRepository modelRepository;
    private final ProductRepository productRepository;
    private final ProductCategoryRepository categoryRepository;
    private final StoreRepository storeRepository;
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;
    private final AesGcmEncryptionService encryptionService;
    private final StoreSettingsService settingsService;
    private final DocumentNumberService documentNumbers;

    public boolean isImeiBlacklisted(String imei) {
        if (imei == null || imei.isBlank()) return false;
        return blacklistRepository.existsByImeiAndActiveTrue(imei.trim());
    }

    public Optional<ImeiBlacklist> getBlacklistEntry(String imei) {
        if (imei == null || imei.isBlank()) return Optional.empty();
        return blacklistRepository.findByImeiAndActiveTrue(imei.trim());
    }

    @Transactional
    public UsedPhonePurchase purchaseUsedPhone(PurchaseUsedPhoneDto dto, String ipAddress) {
        String imei1 = dto.getImei1() != null ? dto.getImei1().trim() : "";
        if (imei1.isBlank()) {
            throw new IllegalArgumentException("IMEI 1 est obligatoire pour enregistrer l'appareil dans le registre des achats");
        }

        // 1. Strict Blacklist Check
        if (isImeiBlacklisted(imei1)) {
            ImeiBlacklist bl = getBlacklistEntry(imei1).orElse(null);
            throw new IllegalStateException("CRITICAL_ALERT: IMEI 1 " + imei1 + " est fiché comme volé/recherché! Motif: " + (bl != null ? bl.getReason() : "STOLEN"));
        }
        if (dto.getImei2() != null && !dto.getImei2().isBlank() && isImeiBlacklisted(dto.getImei2().trim())) {
            throw new IllegalStateException("CRITICAL_ALERT: IMEI 2 " + dto.getImei2() + " est fiché comme volé/recherché!");
        }

        // 1b. Duplicate-in-stock guard: the partial unique index
        // uq_stock_phones_imei1 forbids two IN_STOCK phones with the same
        // IMEI, but its violation only surfaces at transaction commit as an
        // opaque 500. Check up front and answer with a clear message instead.
        if (stockPhoneRepository.existsByImei1AndStatusAndDeletedAtIsNull(imei1, "IN_STOCK")) {
            throw new IllegalArgumentException("هذا الجهاز مسجّل في المخزون أصلاً بنفس رقم IMEI (" + imei1 + ") — لا يمكن شراء نفس الجهاز مرتين وهو في المخزون. راجع سجل الشراء أو مخزون الهواتف.");
        }

        Store store = storeRepository.findById(dto.getStoreId())
                .orElseThrow(() -> new IllegalArgumentException("Magasin introuvable: " + dto.getStoreId()));

        User user = userRepository.findById(dto.getUserId())
                .orElseThrow(() -> new IllegalArgumentException("Utilisateur introuvable: " + dto.getUserId()));

        // 2. Fetch or create device model
        DeviceModel model;
        if (dto.getDeviceModelId() != null) {
            model = modelRepository.findById(dto.getDeviceModelId())
                    .orElseThrow(() -> new IllegalArgumentException("Modèle introuvable: " + dto.getDeviceModelId()));
        } else if (dto.getModelName() != null && !dto.getModelName().isBlank()) {
            DeviceBrand brand = null;
            if (dto.getBrandId() != null) {
                brand = brandRepository.findById(dto.getBrandId()).orElse(null);
            }
            if (brand == null) {
                brand = brandRepository.findAll().stream().findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("Aucune marque disponible"));
            }
            final DeviceBrand finalBrand = brand;
            model = modelRepository.findByBrand_IdAndModelNameIgnoreCase(finalBrand.getId(), dto.getModelName().trim())
                    .orElseGet(() -> modelRepository.save(DeviceModel.builder()
                            .brand(finalBrand)
                            .modelName(dto.getModelName().trim())
                            .build()));
        } else {
            throw new IllegalArgumentException("Veuillez spécifier le modèle de l'appareil (deviceModelId ou modelName)");
        }

        // 3. Encrypt Seller National ID (CIN / Passport) with AES-256-GCM
        String rawCin = dto.getSellerIdNumber() != null ? dto.getSellerIdNumber().trim() : "NON_FOURNI";
        String encryptedCin = encryptionService.encrypt(rawCin);

        // 4. Generate Purchase Number UPP-YYYY-XXXXX (sequential, see DocumentNumberService)
        String purchaseNumber = documentNumbers.nextPurchaseNumber();

        // 5. Ensure a Product catalog item exists for this phone model
        ProductCategory phoneCategory = categoryRepository.findByCode("PHONES")
                .orElseGet(() -> categoryRepository.save(ProductCategory.builder()
                        .code("PHONES").name("هواتف نقالة").build()));

        String productName = model.getBrand().getName() + " " + model.getModelName() + " (Occasion - " + dto.getConditionGrade() + ")";
        BigDecimal sellingPrice = dto.getEffectiveSellingPrice();
        String sku = "USED-" + model.getModelName().replaceAll("\\s+", "-").toUpperCase() + "-" + dto.getConditionGrade();

        // One catalog product per (store, model, grade): a repeat purchase of the
        // same model and grade reuses it instead of violating the unique SKU index.
        // The catalog counter must mirror the unit rows (one StockPhone per
        // purchase): SaleService decrements the counter for every sale line, so
        // a repeat purchase that left the counter at 1 made the second unit
        // impossible to sell. Increment atomically on reuse.
        Product product;
        Optional<Product> existingProduct = productRepository.findByStore_IdAndSku(store.getId(), sku);
        if (existingProduct.isPresent()) {
            product = existingProduct.get();
            if (productRepository.incrementAvailable(product.getId().toString(), store.getId().toString(), 1) != 1) {
                throw new IllegalStateException("Inconsistent stock counter for product " + sku);
            }
            product.setCurrentStock(product.getCurrentStock() + 1);
        } else {
            product = productRepository.save(Product.builder()
                    .store(store)
                    .category(phoneCategory)
                    .name(productName)
                    .sku(sku)
                    .costPrice(dto.getPurchasePrice())
                    .retailPrice(sellingPrice)
                    .currentStock(1)
                    .productType("PHONE")
                    .build());
        }

        // 6. Create Stock Phone with status IN_STOCK and Condition Grade
        StockPhone stockPhone = StockPhone.builder()
                .store(store)
                .product(product)
                .model(model)
                .imei1(imei1)
                .imei2(dto.getImei2() != null ? dto.getImei2().trim() : null)
                .color(null)
                .conditionType("USED")
                .conditionGrade(dto.getConditionGrade() != null ? dto.getConditionGrade() : "GRADE_B")
                .batteryHealthPct(dto.getBatteryHealthPct())
                .purchasePrice(dto.getPurchasePrice())
                .salePrice(sellingPrice)
                .status("IN_STOCK")
                .notes("Acheté auprès de: " + dto.getSellerFullName() + " (" + purchaseNumber + ")")
                .build();
        stockPhone = stockPhoneRepository.save(stockPhone);

        // 7. Save UsedPhonePurchase (official purchase register entry)
        UsedPhonePurchase purchase = UsedPhonePurchase.builder()
                .store(store)
                .purchaseNumber(purchaseNumber)
                .sellerFullName(dto.getSellerFullName())
                .sellerPhone(dto.getSellerPhone())
                .sellerIdType(dto.getSellerIdType() != null ? dto.getSellerIdType() : "CIN")
                .sellerIdEncrypted(encryptedCin)
                .sellerAddress(dto.getSellerAddress())
                .deviceModel(model)
                .imei1(imei1)
                .imei2(dto.getImei2())
                .batteryHealthPct(dto.getBatteryHealthPct())
                .conditionGrade(dto.getConditionGrade())
                .purchasePrice(dto.getPurchasePrice())
                .stockPhone(stockPhone)
                .sellerSignatureData(dto.getSellerSignatureData())
                .legalDeclarationSigned(dto.getLegalDeclarationSigned() != null ? dto.getLegalDeclarationSigned() : true)
                .notes(dto.getNotes())
                .createdBy(user)
                .build();
        purchase = usedPurchaseRepository.save(purchase);

        // 8. Audit log the purchase in the register
        auditLogRepository.save(AuditLog.builder()
                .storeId(dto.getStoreId())
                .userId(dto.getUserId())
                .action("CREATE")
                .entityType("USED_PURCHASE")
                .entityId(purchase.getId().toString())
                .details("Entry in purchase register: " + purchaseNumber + " IMEI: " + imei1 + " Seller: " + dto.getSellerFullName())
                .ipAddress(ipAddress)
                .build());

        log.info("Purchase register: successfully registered used phone purchase: {} with IMEI: {}", purchaseNumber, imei1);
        return purchase;
    }

    public Page<UsedPhonePurchase> getPoliceRegister(UUID storeId, Pageable pageable) {
        return usedPurchaseRepository.findByStore_Id(storeId, pageable);
    }

    public String revealSellerCin(UUID purchaseId, UUID auditorId, String reason, String ipAddress) {
        UsedPhonePurchase purchase = usedPurchaseRepository.findById(purchaseId)
                .orElseThrow(() -> new IllegalArgumentException("Purchase record not found"));

        auditLogRepository.save(AuditLog.builder()
                .storeId(purchase.getStoreId())
                .userId(auditorId)
                .action("VIEW_SENSITIVE")
                .entityType("USED_PURCHASE")
                .entityId(purchase.getId().toString())
                .details("Audited seller National ID (CIN) decryption. Reason: " + reason)
                .ipAddress(ipAddress)
                .build());

        return encryptionService.decrypt(purchase.getSellerIdEncrypted());
    }

    @Transactional(readOnly = true)
    public String generatePoliceContractHtml(UUID purchaseId) {
        UsedPhonePurchase p = usedPurchaseRepository.findById(purchaseId)
                .orElseThrow(() -> new IllegalArgumentException("Purchase record not found: " + purchaseId));

        String decryptedId = "";
        try {
            decryptedId = encryptionService.decrypt(p.getSellerIdEncrypted());
        } catch (Exception e) {
            decryptedId = "محمي بالتشفير";
        }
        return renderContractHtml(p, decryptedId, null, null);
    }

    /**
     * Settings-page preview: renders the contract with clearly-sample data
     * and the caller's draft clauses/footer. Persists nothing.
     */
    public String generateContractPreviewHtml(Store store, String clausesDraft, String footerDraft) {
        DeviceBrand brand = new DeviceBrand();
        brand.setName("Samsung");
        DeviceModel model = new DeviceModel();
        model.setBrand(brand);
        model.setModelName("Galaxy A54 (معاينة)");

        UsedPhonePurchase sample = new UsedPhonePurchase();
        sample.setStore(store);
        sample.setPurchaseNumber("UPP-0000-00000");
        sample.setSellerFullName("اسم البائع (معاينة)");
        sample.setSellerPhone("0600000000");
        sample.setSellerIdType("CIN");
        sample.setSellerAddress("عنوان إقامة البائع (معاينة)");
        sample.setDeviceModel(model);
        sample.setImei1("000000000000000");
        sample.setBatteryHealthPct(90);
        sample.setConditionGrade("GRADE_B");
        sample.setPurchasePrice(new BigDecimal("50000"));
        sample.setCreatedAt(java.time.Instant.now());
        return renderContractHtml(sample, "000000000000000000", clausesDraft, footerDraft);
    }

    /**
     * Renders the purchase contract for an in-memory purchase record (a real
     * one, or the settings page's sample). clausesOverride/footerOverride are
     * draft values from the settings page; null means "use the saved setting".
     * The template below is byte-identical to the historical one; the settings
     * are applied afterwards by {@link #applyDocumentSettings}.
     */
    private String renderContractHtml(UsedPhonePurchase p, String decryptedId,
                                      String clausesOverride, String footerOverride) {
        Store store = p.getStore();
        String storeName = store != null && store.getName() != null ? store.getName() : "PhonePro Store";
        String storeRc = store != null && store.getRcNumber() != null ? store.getRcNumber() : "-";
        String storeNif = store != null && store.getNif() != null ? store.getNif() : "-";
        String storeAddress = store != null && store.getAddress() != null ? store.getAddress() : "الجزائر";
        String storePhone = store != null && store.getPhone() != null ? store.getPhone() : "-";

        String brand = p.getDeviceModel() != null && p.getDeviceModel().getBrand() != null ? p.getDeviceModel().getBrand().getName() : "";
        String model = p.getDeviceModel() != null ? p.getDeviceModel().getModelName() : "";
        String fullDevice = (brand + " " + model).trim();

        String idTypeText = p.getSellerIdType();
        if ("CIN".equals(idTypeText)) idTypeText = "بطاقة التعريف الوطنية";
        else if ("PERMIS".equals(idTypeText)) idTypeText = "رخصة السياقة";
        else if ("PASSPORT".equals(idTypeText)) idTypeText = "جواز السفر";

        java.time.format.DateTimeFormatter dtf = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                .withZone(java.time.ZoneId.of("Africa/Algiers"));
        String dateStr = p.getCreatedAt() != null ? dtf.format(p.getCreatedAt()) : "-";

        String gradeText = p.getConditionGrade();
        if ("GRADE_A_PLUS".equals(gradeText)) gradeText = "كالجديد ممتاز (Grade A+)";
        else if ("GRADE_A".equals(gradeText)) gradeText = "ممتاز جداً (Grade A)";
        else if ("GRADE_B".equals(gradeText)) gradeText = "حالة جيدة (Grade B)";
        else if ("GRADE_C".equals(gradeText)) gradeText = "متوسط / خدوش خفيفة (Grade C)";

        String sigImgHtml = "";
        if (p.getSellerSignatureData() != null && p.getSellerSignatureData().startsWith("data:image")) {
            sigImgHtml = "<img src=\"" + p.getSellerSignatureData() + "\" style=\"max-height: 64px; max-width: 180px; display: block; margin: 5px auto;\" />";
        }

        double price = p.getPurchasePrice() != null ? p.getPurchasePrice().doubleValue() : 0.0;
        long dinars = (long) Math.floor(price);
        long centimes = Math.round((price - dinars) * 100);
        String priceFormatted = String.format("%,d", dinars);
        String priceWords = ArabicAmountWords.dinarsText(dinars, centimes);
        String batteryText = p.getBatteryHealthPct() != null ? p.getBatteryHealthPct() + "%" : "غير محدد";
        String imei2Text = p.getImei2() != null ? p.getImei2() : "-";
        String sellerAddressText = p.getSellerAddress() != null ? p.getSellerAddress() : "-";

        String html = """
            <!DOCTYPE html>
            <html dir="rtl" lang="ar">
            <head>
              <meta charset="UTF-8">
              <title>عقد شراء هاتف مستعمل - {{PURCHASE_NUMBER}}</title>
              <style>
                @font-face { font-family: 'Almarai'; src: url('/assets/fonts/Almarai-Regular.ttf') format('truetype'); font-weight: 400; }
                @font-face { font-family: 'Almarai'; src: url('/assets/fonts/Almarai-Bold.ttf') format('truetype'); font-weight: 700; }
                @font-face { font-family: 'Almarai'; src: url('/assets/fonts/Almarai-ExtraBold.ttf') format('truetype'); font-weight: 800; }
                @font-face { font-family: 'Cairo'; src: url('/assets/fonts/Cairo-Regular.ttf') format('truetype'); font-weight: 400; }
                @font-face { font-family: 'Cairo'; src: url('/assets/fonts/Cairo-Bold.ttf') format('truetype'); font-weight: 700; }
              </style>
              <style>
                @page { size: A4; margin: 10mm; }
                * { box-sizing: border-box; margin: 0; padding: 0; }
                html { direction: rtl; }
                body { font-family: 'Almarai', Tahoma, Arial, sans-serif; background: #fff; color: #14171C; font-size: 12.5px; line-height: 1.5; text-align: right; }
                .ltr { direction: ltr; unicode-bidi: isolate; display: inline-block; }
                .republic { text-align: center; font-weight: 700; font-size: 13px; color: #0F1A3D; }
                .register-line { text-align: center; font-size: 11.5px; color: #6B7280; margin-top: 2px; }
                .shop-head { text-align: center; border-bottom: 3px solid #0F1A3D; padding: 6px 0 8px; margin-top: 4px; }
                .shop-name { font-family: 'Cairo', 'Almarai', sans-serif; font-size: 20px; font-weight: 700; color: #0F1A3D; }
                .shop-sub { font-size: 12px; color: #4B5563; margin-top: 2px; line-height: 1.55; }
                .gold-rule { height: 2px; background: #C9A84C; margin-top: 7px; }
                .doc-title { text-align: center; margin: 10px 0 0; }
                .doc-title h1 { font-family: 'Cairo', 'Almarai', sans-serif; font-size: 18px; font-weight: 700; color: #0F1A3D; }
                .doc-title .law { font-size: 11px; color: #6B7280; margin-top: 2px; }
                .meta-row { display: flex; justify-content: space-between; align-items: center; margin: 8px 0 2px; font-size: 12.5px; }
                .receipt-no { border: 1.5px solid #C9A84C; color: #0F1A3D; font-weight: 800; padding: 3px 14px; border-radius: 6px; background: #FBF6E9; }
                .section { margin-top: 10px; }
                .section-title { font-family: 'Cairo', 'Almarai', sans-serif; font-size: 13px; font-weight: 700; color: #fff; background: #0F1A3D; padding: 4px 10px; border-radius: 6px; border-inline-start: 5px solid #C9A84C; }
                table.data { width: 100%; border-collapse: collapse; margin-top: 6px; }
                table.data td { border: 1px solid #D8DAE0; padding: 5px 9px; text-align: right; vertical-align: middle; }
                table.data td.lbl { width: 24%; background: #F4F2EA; font-weight: 700; color: #0F1A3D; }
                .price-words { background: #FBF6E9; border: 1px dashed #C9A84C; border-radius: 6px; padding: 6px 11px; line-height: 1.7; margin-top: 6px; }
                .declaration { border: 1.5px solid #0F1A3D; border-radius: 6px; padding: 9px 12px; margin-top: 6px; font-size: 12px; line-height: 1.75; text-align: justify; background: #FDFCF8; }
                .sigs { display: grid; grid-template-columns: 1fr 110px 1fr; gap: 14px; margin-top: 14px; }
                .sig-box { border: 1px dashed #9CA3AF; border-radius: 6px; min-height: 94px; padding: 7px 10px; font-size: 12.5px; color: #374151; }
                .sig-box .role { font-family: 'Cairo', 'Almarai', sans-serif; font-weight: 700; color: #0F1A3D; font-size: 13px; margin-bottom: 6px; }
                .sig-box.thumb { text-align: center; color: #6B7280; }
                .sig-box.thumb .role { text-align: center; }
                .footer { margin-top: 12px; border-top: 1px solid #D8DAE0; padding-top: 6px; font-size: 11px; color: #6B7280; display: flex; justify-content: space-between; }
                .print-btn { display: block; margin: 14px auto 0; padding: 10px 26px; font-family: 'Almarai', sans-serif; font-size: 14px; font-weight: 700; background: #0F1A3D; color: #fff; border: none; border-radius: 6px; cursor: pointer; }
                @media print { .no-print { display: none; } .section, .sigs { break-inside: avoid; } body { font-size: 12px; } }
                @media screen { body { padding: 18px 22px; } }
              </style>
            </head>
            <body>
              <div class="republic">الجمهورية الجزائرية الديمقراطية الشعبية</div>
              <div class="register-line">سجل قيد بيع وشراء الهواتف المستعملة — طبقاً للمرسوم التنفيذي وقوانين تنظيم تجارة الأجهزة الكهرومنزلية والإلكترونية المستعملة</div>

              <div class="shop-head">
                <div class="shop-name">{{STORE_NAME}}</div>
                <div class="shop-sub">
                  بيع وصيانة الهواتف النقالة &nbsp;|&nbsp; سجل تجاري: <span class="ltr">{{STORE_RC}}</span> &nbsp;|&nbsp; الرقم الجبائي: <span class="ltr">{{STORE_NIF}}</span><br>
                  العنوان: {{STORE_ADDRESS}} &nbsp;|&nbsp; الهاتف: <span class="ltr">{{STORE_PHONE}}</span>
                </div>
                <div class="gold-rule"></div>
              </div>

              <div class="doc-title">
                <h1>عقد شراء هاتف مستعمل وتصريح شرفي</h1>
                <div class="law">يُحرَّر هذا العقد في نسختين — نسخة للبائع ونسخة تُحفظ في سجل شراء الهواتف المستعملة لدى المحل</div>
              </div>

              <div class="meta-row">
                <div>رقم العقد / التسجيل: <span class="receipt-no"><span class="ltr">{{PURCHASE_NUMBER}}</span></span></div>
                <div>تاريخ ووقت المعاملة: <b><span class="ltr">{{DATE_STR}}</span></b></div>
              </div>

              <div class="section">
                <div class="section-title">أولاً: بيانات البائع (المصرّح)</div>
                <table class="data">
                  <tr><td class="lbl">الاسم واللقب الكامل</td><td><strong>{{SELLER_NAME}}</strong></td><td class="lbl">رقم الهاتف</td><td><span class="ltr">{{SELLER_PHONE}}</span></td></tr>
                  <tr><td class="lbl">نوع وثيقة الهوية</td><td>{{SELLER_ID_TYPE}}</td><td class="lbl">رقم وثيقة التعريف</td><td><strong><span class="ltr">{{SELLER_ID_NUMBER}}</span></strong></td></tr>
                  <tr><td class="lbl">عنوان الإقامة</td><td colspan="3">{{SELLER_ADDRESS}}</td></tr>
                </table>
              </div>

              <div class="section">
                <div class="section-title">ثانياً: مواصفات وتفاصيل الجهاز المباع</div>
                <table class="data">
                  <tr><td class="lbl">نوع وطراز الجهاز</td><td><strong><span class="ltr">{{DEVICE_FULL}}</span></strong></td><td class="lbl">الحالة العامة للجهاز</td><td>{{GRADE_TEXT}}</td></tr>
                  <tr><td class="lbl">الرقم التسلسلي (IMEI 1)</td><td><strong><span class="ltr">{{IMEI1}}</span></strong></td><td class="lbl">الرقم التسلسلي (IMEI 2)</td><td><span class="ltr">{{IMEI2}}</span></td></tr>
                  <tr><td class="lbl">صحة البطارية</td><td><span class="ltr">{{BATTERY}}</span></td><td class="lbl">سعر الشراء المتفق عليه</td><td><strong><span class="ltr">{{PRICE_FORMATTED}}</span> دج</strong></td></tr>
                </table>
              </div>

              <div class="section">
                <div class="section-title">ثالثاً: ثمن الشراء</div>
                <div class="price-words">
                  اتفق الطرفان على ثمن شراء قدره: <b><span class="ltr">{{PRICE_FORMATTED}}</span> دج</b> — بالأحرف: <b>{{PRICE_WORDS}}</b>،
                  استلمه البائع كاملاً نقداً عند توقيع هذا العقد، ويُقرّ بذلك.
                </div>
              </div>

              <div class="section">
                <div class="section-title">رابعاً: الإقرار والتصريح الشرفي القانوني للبائع</div>
                <div class="declaration">
                  <strong>تصريح وإقرار بالملكية الكاملة:</strong><br>
                  أصرّح أنا البائع المذكور أعلاه بكامل قواي العقلية والتصرفية والقانونية، بأنني المالك الحصري والشرعي للهاتف المذكور مواصفاته ورقم الـ IMEI الخاص به في هذا العقد. وأشهد بأن الجهاز غير مسروق وخالٍ من أي شبهة أو نزاع قضائي أو بلاغ بالسرقة لدى مصالح الأمن أو الدرك الوطني. كما أصرّح بصحة المعلومات والوثائق المقدمة، وأتحمل المسؤولية الجزائية والمدنية الكاملة وفقاً للمواد القانونية السارية في الجمهورية الجزائرية الديمقراطية الشعبية في حال ثبت خلاف ذلك.
                </div>
              </div>

              <div class="sigs">
                <div class="sig-box">
                  <div class="role">توقيع البائع (المصرّح)</div>
                  {{SIG_IMG}}
                  <div style="margin-top: 18px; color: #777; font-size: 11px;">التوقيع</div>
                </div>
                <div class="sig-box thumb">
                  <div class="role">بصمة البائع</div>
                  <br>بصمة الإبهام الأيمن
                </div>
                <div class="sig-box">
                  <div class="role">ختم وتوقيع مسيّر المحل (المشتري)</div>
                  <div style="margin-top: 30px; color: #777; font-size: 11px;">ختم المحل التجاري والتوقيع</div>
                </div>
              </div>

              <div class="footer">
                <div>وثيقة مولّدة آلياً من نظام <span class="ltr">PhonePro</span> — <span class="ltr">EL GOLEA DEV</span></div>
                <div>صفحة 1 من 1 — تُحفظ نسخة في سجل الشراء</div>
              </div>

              <button class="print-btn no-print" onclick="window.print()">طباعة عقد الشراء</button>
              <script>
                window.addEventListener('load', function () {
                  function go() { setTimeout(function () { window.print(); }, 80); }
                  if (document.fonts && document.fonts.ready) { document.fonts.ready.then(go); } else { go(); }
                });
              </script>
            </body>
            </html>
            """;
        String rendered = html
                .replace("{{PURCHASE_NUMBER}}", String.valueOf(p.getPurchaseNumber()))
                .replace("{{DATE_STR}}", dateStr)
                .replace("{{STORE_NAME}}", storeName)
                .replace("{{STORE_RC}}", storeRc)
                .replace("{{STORE_NIF}}", storeNif)
                .replace("{{STORE_ADDRESS}}", StoreSettingsService.escapeHtml(storeAddress))
                .replace("{{STORE_PHONE}}", storePhone)
                .replace("{{SELLER_NAME}}", StoreSettingsService.escapeHtml(p.getSellerFullName()))
                .replace("{{SELLER_PHONE}}", StoreSettingsService.escapeHtml(p.getSellerPhone()))
                .replace("{{SELLER_ID_TYPE}}", String.valueOf(idTypeText))
                .replace("{{SELLER_ID_NUMBER}}", decryptedId)
                .replace("{{SELLER_ADDRESS}}", StoreSettingsService.escapeHtml(sellerAddressText))
                .replace("{{DEVICE_FULL}}", fullDevice)
                .replace("{{GRADE_TEXT}}", String.valueOf(gradeText))
                .replace("{{IMEI1}}", String.valueOf(p.getImei1()))
                .replace("{{IMEI2}}", imei2Text)
                .replace("{{BATTERY}}", batteryText)
                .replace("{{PRICE_FORMATTED}}", priceFormatted)
                .replace("{{PRICE_WORDS}}", priceWords)
                .replace("{{SIG_IMG}}", sigImgHtml);
        return applyDocumentSettings(rendered, store != null ? store.getId() : null, clausesOverride, footerOverride);
    }

    /**
     * Applies the store's contract settings to a rendered contract. With no
     * saved rows (or values equal to the defaults) the HTML is returned
     * untouched, byte-for-byte. A custom footer becomes one extra centered
     * line above the print button; custom clauses replace the default legal
     * declaration block in place — structure, parties, signature boxes and
     * the thumbprint box are never touched.
     */
    private String applyDocumentSettings(String html, UUID storeId, String clausesOverride, String footerOverride) {
        String clauses = clausesOverride != null ? clausesOverride
                : settingsService.get(storeId, StoreSettingsService.KEY_CONTRACT_CLAUSES);
        if (clauses != null && !clauses.equals(StoreSettingsService.DEFAULT_CONTRACT_CLAUSES)) {
            html = html.replace(StoreSettingsService.DEFAULT_CONTRACT_CLAUSES, clauses);
        }
        String footer = footerOverride != null ? footerOverride
                : settingsService.get(storeId, StoreSettingsService.KEY_CONTRACT_FOOTER);
        if (footer != null && !footer.isBlank()) {
            String footerHtml = "  <div style=\"text-align: center; font-size: 11px; color: #6B7280; margin-top: 6px;\">"
                    + StoreSettingsService.escapeHtml(footer) + "</div>\n";
            html = html.replace("  <button class=\"print-btn no-print\"",
                    footerHtml + "  <button class=\"print-btn no-print\"");
        }
        return html;
    }
}
