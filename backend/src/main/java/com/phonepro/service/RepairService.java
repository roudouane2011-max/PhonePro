package com.phonepro.service;

import com.phonepro.common.security.AesGcmEncryptionService;
import com.phonepro.domain.model.*;
import com.phonepro.domain.repository.*;
import com.phonepro.dto.CreateRepairTicketDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.File;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class RepairService {

    private final RepairTicketRepository repairTicketRepository;
    private final RepairTicketStatusHistoryRepository historyRepository;
    private final RepairTicketPartRepository partRepository;
    private final RepairPaymentRepository paymentRepository;
    private final RepairTicketPhotoRepository photoRepository;
    private final ImeiBlacklistRepository blacklistRepository;
    private final CustomerRepository customerRepository;
    private final DeviceBrandRepository brandRepository;
    private final DeviceModelRepository modelRepository;
    private final ProductRepository productRepository;
    private final StoreRepository storeRepository;
    private final AuditLogRepository auditLogRepository;
    private final AesGcmEncryptionService encryptionService;
    private final FinancialCashService finance;
    private final StoreSettingsService settingsService;
    private final DocumentNumberService documentNumbers;

    @Transactional
    public RepairTicket createTicket(CreateRepairTicketDto dto) {
        if (dto == null) throw new IllegalArgumentException("Missing ticket");
        finance.requireActor(dto.getStoreId(), dto.getUserId());
        FinancialCashService.validateAmount(
                dto.getDepositAmount() != null ? dto.getDepositAmount() : BigDecimal.ZERO);
        // 1. Blacklist check on IMEI
        if (dto.getImeiOrSerial() != null && !dto.getImeiOrSerial().isBlank()) {
            String cleanImei = dto.getImeiOrSerial().trim();
            if (blacklistRepository.existsByImeiAndActiveTrue(cleanImei)) {
                throw new IllegalStateException("CRITICAL_SECURITY_ALERT: IMEI " + cleanImei + " is listed in POLICE_BLACKLIST / STOLEN database!");
            }
        }

        Store store = storeRepository.findById(dto.getStoreId())
                .orElseThrow(() -> new IllegalArgumentException("Store not found: " + dto.getStoreId()));

        // 2. Customer resolution or registration
        Customer customer;
        if (dto.getCustomerId() != null) {
            customer = customerRepository.findById(dto.getCustomerId())
                    .orElseThrow(() -> new IllegalArgumentException("Customer not found"));
        } else {
            String phone = dto.getCustomerPhone() != null ? dto.getCustomerPhone().trim() : "";
            customer = customerRepository.findByStore_IdAndPhone(dto.getStoreId(), phone)
                    .orElseGet(() -> {
                        String code = "CUST-" + System.currentTimeMillis() % 100000;
                        Customer newCust = Customer.builder()
                                .store(store)
                                .customerCode(code)
                                .fullName(dto.getCustomerName() != null ? dto.getCustomerName() : "Client Comptoir")
                                .phone(phone)
                                .build();
                        return customerRepository.save(newCust);
                    });
        }

        if (!dto.getStoreId().equals(customer.getStoreId())
                || !customer.isActive() || customer.getDeletedAt() != null) {
            throw new IllegalArgumentException("Customer unavailable");
        }

        // 3. Brand and Model resolution
        DeviceBrand brand;
        if (dto.getBrandId() != null) {
            brand = brandRepository.findById(dto.getBrandId())
                    .orElseThrow(() -> new IllegalArgumentException("Brand not found"));
        } else {
            String bName = dto.getBrandName() != null ? dto.getBrandName() : "Autre";
            brand = brandRepository.findByNameIgnoreCase(bName)
                    .orElseGet(() -> brandRepository.save(DeviceBrand.builder().name(bName).build()));
        }

        DeviceModel model;
        if (dto.getModelId() != null) {
            model = modelRepository.findById(dto.getModelId())
                    .orElseThrow(() -> new IllegalArgumentException("Model not found"));
        } else {
            String mName = dto.getModelName() != null ? dto.getModelName() : "Inconnu";
            model = modelRepository.findByBrand_IdAndModelNameIgnoreCase(brand.getId(), mName)
                    .orElseGet(() -> modelRepository.save(DeviceModel.builder().brand(brand).modelName(mName).build()));
        }

        // 4. Encrypt passcode / pattern with AES-256-GCM
        String encryptedPasscode = null;
        if (dto.getPasscodeOrPattern() != null && !dto.getPasscodeOrPattern().isBlank()) {
            encryptedPasscode = encryptionService.encrypt(dto.getPasscodeOrPattern().trim());
        }

        // 5. Generate ticket number REP-YYYY-XXXXX (sequential, see DocumentNumberService)
        String ticketNumber = documentNumbers.nextTicketNumber();

        BigDecimal deposit = dto.getDepositAmount() != null ? dto.getDepositAmount() : BigDecimal.ZERO;
        BigDecimal labor = dto.getLaborCost() != null ? dto.getLaborCost() : BigDecimal.ZERO;

        RepairTicket ticket = RepairTicket.builder()
                .storeId(dto.getStoreId())
                .ticketNumber(ticketNumber)
                .customer(customer)
                .deviceBrand(brand)
                .deviceModel(model)
                .imeiOrSerial(dto.getImeiOrSerial())
                .color(dto.getColor())
                .passcodeOrPatternEncrypted(encryptedPasscode)
                .problemDescription(dto.getProblemDescription())
                .technicianDiagnosis(dto.getTechnicianDiagnosis())
                .conditionNotes(dto.getConditionNotes())
                .inspectionChecklistJson(dto.getInspectionChecklistJson())
                .hasSimCard(dto.getHasSimCard() != null && dto.getHasSimCard())
                .hasSdCard(dto.getHasSdCard() != null && dto.getHasSdCard())
                .estimatedCost(dto.getEstimatedCost() != null ? dto.getEstimatedCost() : BigDecimal.ZERO)
                .laborCost(labor)
                .partsCost(BigDecimal.ZERO)
                .depositAmount(deposit)
                .assignedTechnicianId(dto.getAssignedTechnicianId())
                .warrantyDays(dto.getWarrantyDays() != null ? dto.getWarrantyDays() : 30)
                .isSoftwareService(dto.getIsSoftwareService() != null && dto.getIsSoftwareService())
                .proofOfOwnershipPath(dto.getProofOfOwnershipPath())
                .status("RECEIVED")
                .createdBy(dto.getUserId())
                .build();

        ticket.recalculateTotals();
        ticket = repairTicketRepository.save(ticket);

        // Record initial status history
        historyRepository.save(RepairTicketStatusHistory.builder()
                .ticketId(ticket.getId())
                .fromStatus(null)
                .toStatus("RECEIVED")
                .changedBy(dto.getUserId())
                .notes("Réception initiale de l'appareil à l'atelier")
                .build());

        // Record initial deposit payment if > 0
        if (deposit.compareTo(BigDecimal.ZERO) > 0) {
            String receiptNum = documentNumbers.nextReceiptNumber();
            RepairPayment initialPayment = paymentRepository.save(RepairPayment.builder()
                    .storeId(dto.getStoreId())
                    .ticketId(ticket.getId())
                    .receiptNumber(receiptNum)
                    .paymentType("DEPOSIT")
                    .amount(deposit)
                    .paymentMethod(dto.getPaymentMethod() != null ? dto.getPaymentMethod() : "CASH")
                    .cashierId(dto.getUserId())
                    .notes("Avance/Acompte lors de la réception")
                    .build());
            finance.recordCash(dto.getStoreId(), dto.getUserId(), "IN",
                    deposit, initialPayment.getPaymentMethod(), "REPAIR_PAYMENT",
                    initialPayment.getId(), "Repair deposit");
        }

        log.info("Repair ticket created successfully: {} for IMEI: {}", ticketNumber, ticket.getImeiOrSerial());
        return ticket;
    }

    @Transactional
    public RepairTicket updateStatus(UUID ticketId, String newStatus, String notes, UUID userId, String ipAddress) {
        RepairTicket ticket = repairTicketRepository.findById(ticketId)
                .orElseThrow(() -> new IllegalArgumentException("Ticket not found: " + ticketId));

        String oldStatus = ticket.getStatus();
        ticket.setStatus(newStatus);

        // Zero-Knowledge Passcode Purge Rule on DELIVERED
        if ("DELIVERED".equalsIgnoreCase(newStatus)) {
            ticket.setDeliveredAt(Instant.now());
            if (ticket.getWarrantyDays() != null && ticket.getWarrantyDays() > 0) {
                ticket.setWarrantyExpiresAt(Instant.now().plus(ticket.getWarrantyDays(), ChronoUnit.DAYS));
            }

            if (ticket.getPasscodeOrPatternEncrypted() != null) {
                ticket.setPasscodeOrPatternEncrypted(null);
                ticket.setPasscodeWipedAt(Instant.now());

                // Mandatory Audit Log
                auditLogRepository.save(AuditLog.builder()
                        .storeId(ticket.getStoreId())
                        .userId(userId)
                        .action("PASSCODE_WIPE")
                        .entityType("REPAIR_TICKET")
                        .entityId(ticket.getId().toString())
                        .details("Passcode/Pattern permanently purged upon customer delivery (Legal & Privacy Compliance)")
                        .ipAddress(ipAddress)
                        .build());
                log.info("Zero-Knowledge purge completed for ticket: {}", ticket.getTicketNumber());
            }
        }

        ticket = repairTicketRepository.save(ticket);

        historyRepository.save(RepairTicketStatusHistory.builder()
                .ticketId(ticket.getId())
                .fromStatus(oldStatus)
                .toStatus(newStatus)
                .changedBy(userId)
                .notes(notes)
                .build());

        return ticket;
    }

    @Transactional
    public RepairTicket addPartToTicket(UUID ticketId, UUID productId, int quantity) {
        RepairTicket ticket = repairTicketRepository.findById(ticketId)
                .orElseThrow(() -> new IllegalArgumentException("Ticket not found"));

        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product/Part not found"));

        if (product.getStockQuantity() < quantity) {
            throw new IllegalStateException("Stock insuffisant pour la pièce: " + product.getName() + " (Dispo: " + product.getStockQuantity() + ")");
        }

        // Deduct spare part stock
        product.setStockQuantity(product.getStockQuantity() - quantity);
        productRepository.save(product);

        // Add part record
        RepairTicketPart part = RepairTicketPart.builder()
                .ticketId(ticketId)
                .product(product)
                .quantity(quantity)
                .unitCost(product.getCostPrice() != null ? product.getCostPrice() : BigDecimal.ZERO)
                .unitPrice(product.getSellingPrice())
                .warrantyDays(30)
                .build();
        partRepository.save(part);

        // Update ticket parts cost
        BigDecimal additionalCost = product.getSellingPrice().multiply(BigDecimal.valueOf(quantity));
        ticket.setPartsCost(ticket.getPartsCost().add(additionalCost));
        ticket.recalculateTotals();

        return repairTicketRepository.save(ticket);
    }

    @Transactional
    public RepairPayment addPayment(UUID ticketId, BigDecimal amount, String paymentType, String method, UUID cashierId, String notes) {
        RepairTicket ticket = repairTicketRepository.findById(ticketId)
                .orElseThrow(() -> new IllegalArgumentException("Ticket not found"));
        finance.requireActor(ticket.getStoreId(), cashierId);
        FinancialCashService.validateAmount(amount);
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("Payment must be positive");
        }
        if (!"DEPOSIT".equalsIgnoreCase(paymentType)
                && !"FINAL_PAYMENT".equalsIgnoreCase(paymentType)) {
            throw new IllegalArgumentException("Unsupported repair payment type");
        }

        String receiptNum = documentNumbers.nextReceiptNumber();
        RepairPayment payment = RepairPayment.builder()
                .storeId(ticket.getStoreId())
                .ticketId(ticketId)
                .receiptNumber(receiptNum)
                .paymentType(paymentType)
                .amount(amount)
                .paymentMethod(method != null ? method : "CASH")
                .cashierId(cashierId)
                .notes(notes)
                .build();

        payment = paymentRepository.save(payment);
        finance.recordCash(ticket.getStoreId(), cashierId, "IN", amount,
                payment.getPaymentMethod(), "REPAIR_PAYMENT",
                payment.getId(), "Repair payment");

        if ("DEPOSIT".equalsIgnoreCase(paymentType) || "FINAL_PAYMENT".equalsIgnoreCase(paymentType)) {
            ticket.setDepositAmount(ticket.getDepositAmount().add(amount));
            ticket.recalculateTotals();
            repairTicketRepository.save(ticket);
        }

        return payment;
    }

    @Transactional
    public String revealPasscodeForTechnician(UUID ticketId, UUID technicianId, String reason, String ipAddress) {
        RepairTicket ticket = repairTicketRepository.findById(ticketId)
                .orElseThrow(() -> new IllegalArgumentException("Ticket not found"));

        if (ticket.getPasscodeOrPatternEncrypted() == null) {
            if (ticket.getPasscodeWipedAt() != null) {
                return "WIPED_AFTER_DELIVERY (Code purgé lors de la livraison)";
            }
            return "NO_PASSCODE_RECORDED";
        }

        // Audit view of sensitive lock passcode
        auditLogRepository.save(AuditLog.builder()
                .storeId(ticket.getStoreId())
                .userId(technicianId)
                .action("VIEW_SENSITIVE")
                .entityType("REPAIR_TICKET")
                .entityId(ticket.getId().toString())
                .details("Technician viewed lock passcode. Reason: " + reason)
                .ipAddress(ipAddress)
                .build());

        return encryptionService.decrypt(ticket.getPasscodeOrPatternEncrypted());
    }

    public Page<RepairTicket> searchTickets(UUID storeId, String query, Pageable pageable) {
        if (query == null || query.isBlank()) {
            return repairTicketRepository.findByStoreId(storeId, pageable);
        }
        return repairTicketRepository.searchTickets(storeId, query.trim(), pageable);
    }

    public List<RepairTicket> getKanbanTickets(UUID storeId) {
        return repairTicketRepository.findByStoreId(storeId, Pageable.unpaged()).getContent();
    }

    public RepairTicket getTicketById(UUID id) {
        return repairTicketRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Ticket not found: " + id));
    }

    @Transactional
    public RepairTicketPhoto saveTicketPhoto(UUID ticketId, String phase, String notes, UUID uploadedBy, byte[] content, String originalFilename) {
        RepairTicket ticket = repairTicketRepository.findById(ticketId)
                .orElseThrow(() -> new IllegalArgumentException("Ticket not found: " + ticketId));

        File uploadDir = new File("C:/ProgramData/PhonePro/photos/" + ticketId);
        if (!uploadDir.exists()) uploadDir.mkdirs();

        String ext = "jpg";
        if (originalFilename != null && originalFilename.contains(".")) {
            ext = originalFilename.substring(originalFilename.lastIndexOf(".") + 1);
        }
        String fileName = UUID.randomUUID() + "." + ext;
        File targetFile = new File(uploadDir, fileName);

        try {
            java.nio.file.Files.write(targetFile.toPath(), content);
        } catch (Exception e) {
            throw new RuntimeException("Failed to save photo: " + e.getMessage(), e);
        }

        UUID validUploadedBy = uploadedBy;
        if (validUploadedBy == null || validUploadedBy.equals(UUID.fromString("00000000-0000-0000-0000-000000000000"))) {
            validUploadedBy = ticket.getCreatedBy();
        }
        if (validUploadedBy == null || validUploadedBy.equals(UUID.fromString("00000000-0000-0000-0000-000000000000"))) {
            validUploadedBy = UUID.fromString("00000000-0000-0000-0000-000000000001");
        }

        RepairTicketPhoto photo = RepairTicketPhoto.builder()
                .ticketId(ticketId)
                .phase(phase != null ? phase : "BEFORE_OPEN")
                .notes(notes)
                .filePath(targetFile.getAbsolutePath())
                .uploadedBy(validUploadedBy)
                .createdAt(Instant.now())
                .build();

        return photoRepository.save(photo);
    }

    @Transactional(readOnly = true)
    public String generateIntakeReceiptHtml(UUID ticketId) {
        RepairTicket ticket = repairTicketRepository.findById(ticketId)
                .orElseThrow(() -> new IllegalArgumentException("Ticket not found: " + ticketId));

        Store store = storeRepository.findById(ticket.getStoreId()).orElse(null);
        // Every shop/customer-supplied value is escaped before interpolation
        // (Phase 0 fix 6): these fields are free text and the receipt is HTML.
        String storeName = StoreSettingsService.escapeHtml(store != null && store.getName() != null ? store.getName() : "PhonePro - مركز صيانة الهواتف الذكية");
        String storePhone = StoreSettingsService.escapeHtml(store != null && store.getPhone() != null ? store.getPhone() : "-");
        String storeAddress = StoreSettingsService.escapeHtml(store != null && store.getAddress() != null ? store.getAddress() : "الجزائر");

        java.time.format.DateTimeFormatter dtf = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                .withZone(java.time.ZoneId.of("Africa/Algiers"));
        String dateStr = ticket.getCreatedAt() != null ? dtf.format(ticket.getCreatedAt()) : "-";

        String customerName = StoreSettingsService.escapeHtml(ticket.getCustomer() != null ? ticket.getCustomer().getFullName() : "زبون");
        String customerPhone = StoreSettingsService.escapeHtml(ticket.getCustomer() != null ? ticket.getCustomer().getPhone() : "-");

        String brand = ticket.getDeviceBrand() != null ? ticket.getDeviceBrand().getName() : "";
        String model = ticket.getDeviceModel() != null ? ticket.getDeviceModel().getModelName() : "";
        String deviceFullName = (brand + " " + model).trim();
        if (deviceFullName.isEmpty()) deviceFullName = "هاتف نقال";
        deviceFullName = StoreSettingsService.escapeHtml(deviceFullName);

        String imei = StoreSettingsService.escapeHtml(ticket.getImeiOrSerial() != null && !ticket.getImeiOrSerial().isBlank() ? ticket.getImeiOrSerial() : "غير محدد");
        String color = StoreSettingsService.escapeHtml(ticket.getColor() != null && !ticket.getColor().isBlank() ? ticket.getColor() : "عادي");
        String problem = StoreSettingsService.escapeHtml(ticket.getProblemDescription() != null ? ticket.getProblemDescription() : "غير محدد");

        String simCard = StoreSettingsService.escapeHtml(Boolean.TRUE.equals(ticket.getHasSimCard()) ? "موجودة مع الجهاز" : "غير موجودة");
        String sdCard = StoreSettingsService.escapeHtml(Boolean.TRUE.equals(ticket.getHasSdCard()) ? "موجودة مع الجهاز" : "غير موجودة");

        // Document settings (settings page): every default reproduces the
        // historical template byte-for-byte when the store saved nothing.
        UUID settingsStoreId = ticket.getStoreId();
        String paper = settingsService.get(settingsStoreId, StoreSettingsService.KEY_RECEIPT_PAPER);
        String pageSize = switch (paper == null ? "" : paper) {
            case "mm58" -> "58mm auto";
            case "a4" -> "A4";
            default -> "80mm auto";
        };
        String bodyWidth = switch (paper == null ? "" : paper) {
            case "mm58" -> "56mm";
            case "a4" -> "100%";
            default -> "78mm";
        };
        String rcNifLine = "";
        if (settingsService.getBoolean(settingsStoreId, StoreSettingsService.KEY_RECEIPT_SHOW_RC_NIF) && store != null) {
            rcNifLine = "    <div class=\"store-sub\">سجل تجاري: "
                    + StoreSettingsService.escapeHtml(store.getRcNumber() != null ? store.getRcNumber() : "-")
                    + " | الرقم الجبائي: "
                    + StoreSettingsService.escapeHtml(store.getNif() != null ? store.getNif() : "-") + "</div>\n";
        }
        String receiptFooter = settingsService.get(settingsStoreId, StoreSettingsService.KEY_RECEIPT_FOOTER);
        String footerHtml = "";
        if (receiptFooter != null && !receiptFooter.isBlank()) {
            footerHtml = "  <div class=\"center\" style=\"margin-top: 10px; font-size: 11px; color: #444;\">"
                    + StoreSettingsService.escapeHtml(receiptFooter) + "</div>\n";
        }
        String autoPrintScript = settingsService.getBoolean(settingsStoreId, StoreSettingsService.KEY_RECEIPT_AUTO_PRINT)
                ? "  <script>window.addEventListener('load', function() { setTimeout(function() { window.print(); }, 80); });</script>\n"
                : "";

        String estCost = (ticket.getEstimatedCost() != null ? ticket.getEstimatedCost() : BigDecimal.ZERO) + " دج";
        String deposit = (ticket.getDepositAmount() != null ? ticket.getDepositAmount() : BigDecimal.ZERO) + " دج";
        String balance = (ticket.getBalanceDue() != null ? ticket.getBalanceDue() : BigDecimal.ZERO) + " دج";

        return "<!DOCTYPE html>\n" +
                "<html dir=\"rtl\" lang=\"ar\">\n" +
                "<head>\n" +
                "  <meta charset=\"UTF-8\">\n" +
                "  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n" +
                "  <title>وصل استلام صيانة - " + ticket.getTicketNumber() + "</title>\n" +
                "  <style>\n" +
                "    @page { margin: 0; size: " + pageSize + "; }\n" +
                "    * { box-sizing: border-box; }\n" +
                "    body {\n" +
                "      font-family: 'Almarai', Tahoma, Arial, sans-serif;\n" +
                "      font-size: 13px;\n" +
                "      margin: 0;\n" +
                "      padding: 12px 10px;\n" +
                "      direction: rtl;\n" +
                "      text-align: right;\n" +
                "      color: #000;\n" +
                "      width: " + bodyWidth + ";\n" +
                "      background: #fff;\n" +
                "    }\n" +
                "    .center { text-align: center; }\n" +
                "    .store-title { font-size: 18px; font-weight: 900; margin: 0 0 4px 0; }\n" +
                "    .store-sub { font-size: 12px; margin: 2px 0; color: #444; }\n" +
                "    .divider { border-top: 1px dashed #000; margin: 8px 0; }\n" +
                "    .ticket-badge {\n" +
                "      border: 2px solid #000;\n" +
                "      padding: 6px;\n" +
                "      font-size: 16px;\n" +
                "      font-weight: bold;\n" +
                "      text-align: center;\n" +
                "      margin: 8px 0;\n" +
                "      letter-spacing: 1px;\n" +
                "      background: #fdfdfd;\n" +
                "    }\n" +
                "    .info-table { width: 100%; border-collapse: collapse; margin-top: 5px; font-size: 13px; }\n" +
                "    .info-table td { padding: 3px 0; vertical-align: top; }\n" +
                "    .info-table td.lbl { font-weight: bold; width: 36%; color: #222; }\n" +
                "    .problem-box {\n" +
                "      background: #f5f5f5;\n" +
                "      border: 1px solid #ddd;\n" +
                "      border-radius: 4px;\n" +
                "      padding: 6px;\n" +
                "      margin: 6px 0;\n" +
                "      font-size: 12px;\n" +
                "    }\n" +
                "    .financial-box {\n" +
                "      background: #fafafa;\n" +
                "      border: 1px solid #000;\n" +
                "      border-radius: 4px;\n" +
                "      padding: 6px;\n" +
                "      margin: 8px 0;\n" +
                "    }\n" +
                "    .fin-row { display: flex; justify-content: space-between; margin: 3px 0; font-size: 13px; }\n" +
                "    .fin-row.total { font-weight: bold; font-size: 15px; border-top: 1px dashed #000; padding-top: 4px; }\n" +
                "    .terms { font-size: 10px; line-height: 1.35; color: #333; margin-top: 8px; padding-right: 14px; }\n" +
                "    .terms li { margin-bottom: 2px; }\n" +
                "    .signatures { display: flex; justify-content: space-between; margin-top: 15px; font-size: 11px; text-align: center; }\n" +
                "    .sig-col { width: 45%; border-top: 1px dotted #000; padding-top: 4px; }\n" +
                "    .barcode-display {\n" +
                "      font-family: 'Almarai', monospace;\n" +
                "      font-size: 18px;\n" +
                "      font-weight: bold;\n" +
                "      letter-spacing: 4px;\n" +
                "      text-align: center;\n" +
                "      margin: 8px 0 4px 0;\n" +
                "    }\n" +
                "    @media print {\n" +
                "      body { width: 100%; padding: 0; }\n" +
                "      .no-print { display: none; }\n" +
                "    }\n" +
                "  </style>\n" +
                "</head>\n" +
                "<body>\n" +
                "  <div class=\"center\">\n" +
                "    <div class=\"store-title\">" + storeName + "</div>\n" +
                "    <div class=\"store-sub\">" + storeAddress + "</div>\n" +
                "    <div class=\"store-sub\">الهاتف: " + storePhone + "</div>\n" +
                rcNifLine +
                "  </div>\n" +
                "  <div class=\"divider\"></div>\n" +
                "  <div class=\"ticket-badge\">وصل صيانة: " + ticket.getTicketNumber() + "</div>\n" +
                "  <div class=\"barcode-display\">*" + ticket.getTicketNumber() + "*</div>\n" +
                "  <table class=\"info-table\">\n" +
                "    <tr><td class=\"lbl\">التاريخ والوقت:</td><td>" + dateStr + "</td></tr>\n" +
                "    <tr><td class=\"lbl\">اسم الزبون:</td><td><strong>" + customerName + "</strong></td></tr>\n" +
                "    <tr><td class=\"lbl\">رقم الهاتف:</td><td>" + customerPhone + "</td></tr>\n" +
                "    <tr><td class=\"lbl\">الجهاز:</td><td><strong>" + deviceFullName + "</strong></td></tr>\n" +
                "    <tr><td class=\"lbl\">اللون:</td><td>" + color + "</td></tr>\n" +
                "    <tr><td class=\"lbl\">IMEI / التسلسل:</td><td style=\"font-family: 'Almarai'; font-size: 11px;\">" + imei + "</td></tr>\n" +
                "    <tr><td class=\"lbl\">شريحة SIM:</td><td>" + simCard + "</td></tr>\n" +
                "    <tr><td class=\"lbl\">بطاقة الذاكرة:</td><td>" + sdCard + "</td></tr>\n" +
                "  </table>\n" +
                "  <div class=\"problem-box\">\n" +
                "    <strong>العطل المصرح به:</strong><br/>\n" +
                "    " + problem + "\n" +
                "  </div>\n" +
                "  <div class=\"financial-box\">\n" +
                "    <div class=\"fin-row\"><span>التكلفة التقديرية:</span><span>" + estCost + "</span></div>\n" +
                "    <div class=\"fin-row\"><span>العربون المدفوع:</span><span>" + deposit + "</span></div>\n" +
                "    <div class=\"fin-row total\"><span>المتبقي للدفع:</span><span>" + balance + "</span></div>\n" +
                "  </div>\n" +
                "  <div class=\"divider\"></div>\n" +
                "  <strong>شروط هامة:</strong>\n" +
                "  <ul class=\"terms\">\n" +
                "    <li>ضمان الصيانة 30 يوماً على القطع المستبدلة فقط، ولا يشمل الكسر أو السوائل.</li>\n" +
                "    <li>المحل غير مسؤول عن ضياع البيانات، يرجى أخذ نسخة احتياطية مسبقاً.</li>\n" +
                "    <li>الأجهزة التي لا يستلمها أصحابها خلال 60 يوماً لا يحق المطالبة بها.</li>\n" +
                "    <li>لا يسلم الجهاز إلا بإحضار هذا الوصل الأصلي.</li>\n" +
                "  </ul>\n" +
                "  <div class=\"signatures\">\n" +
                "    <div class=\"sig-col\">توقيع الزبون</div>\n" +
                "    <div class=\"sig-col\">ختم / توقيع المحل</div>\n" +
                "  </div>\n" +
                "  <div class=\"center no-print\" style=\"margin-top: 15px;\">\n" +
                "    <button onclick=\"window.print()\" style=\"padding: 8px 16px; font-weight: bold; cursor: pointer;\">🖨️ طباعة الوصل</button>\n" +
                "  </div>\n" +
                footerHtml +
                autoPrintScript +
                "</body>\n" +
                "</html>";
    }
}


