package com.phonepro.service;

import com.phonepro.domain.model.*;
import com.phonepro.domain.repository.*;
import com.phonepro.dto.CreatePurchaseDto;
import com.phonepro.dto.CreatePurchaseItemDto;
import com.phonepro.dto.CreateSupplierDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.Year;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class SupplierService {

    private final SupplierRepository supplierRepository;
    private final PurchaseRepository purchaseRepository;
    private final ProductRepository productRepository;
    private final StoreRepository storeRepository;
    private final UserRepository userRepository;
    private final StockAdjustmentRepository stockAdjustmentRepository;
    private final AuditLogRepository auditLogRepository;
    private final FinancialCashService finance;

    @Transactional
    public Supplier createSupplier(CreateSupplierDto dto) {
        Store store = storeRepository.findById(dto.getStoreId())
                .orElseThrow(() -> new IllegalArgumentException("المتجر غير موجود: " + dto.getStoreId()));

        Supplier s = Supplier.builder()
                .store(store)
                .name(dto.getName())
                .companyName(dto.getCompanyName())
                .phone(dto.getPhone())
                .phoneSecondary(dto.getPhoneSecondary())
                .address(dto.getAddress())
                .city(dto.getCity())
                .rcNumber(dto.getRcNumber())
                .nif(dto.getNif())
                .notes(dto.getNotes())
                .active(true)
                .build();

        return supplierRepository.save(s);
    }

    public List<Supplier> getActiveSuppliers(UUID storeId) {
        return supplierRepository.findByStore_IdAndActiveTrueOrderByNameAsc(storeId);
    }

    public Page<Supplier> getSuppliers(UUID storeId, String query, Pageable pageable) {
        if (query != null && !query.isBlank()) {
            return supplierRepository.searchSuppliers(storeId, query.trim(), pageable);
        }
        return supplierRepository.findByStore_IdAndActiveTrue(storeId, pageable);
    }

    @Transactional
    public void deleteSupplier(UUID supplierId, UUID storeId) {
        Supplier supplier = supplierRepository.findById(supplierId)
                .orElseThrow(() -> new IllegalArgumentException("المورد غير موجود: " + supplierId));
        if (storeId != null && supplier.getStore() != null && !supplier.getStore().getId().equals(storeId)) {
            throw new IllegalArgumentException("المورد لا ينتمي لهذا المتجر");
        }
        if (purchaseRepository.existsBySupplier_Id(supplierId)) {
            supplier.setActive(false);
            supplierRepository.save(supplier);
        } else {
            supplierRepository.delete(supplier);
        }
    }

    @Transactional
    public Purchase createPurchase(CreatePurchaseDto dto, String ipAddress) {
        if (dto == null) throw new IllegalArgumentException("Missing purchase");
        finance.requireActor(dto.getStoreId(), dto.getUserId());
        if (dto.getDiscountAmount() != null) {
            FinancialCashService.validateAmount(dto.getDiscountAmount());
        }
        if (dto.getPaidAmount() != null) {
            FinancialCashService.validateAmount(dto.getPaidAmount());
        }
        if (dto.getItems() == null || dto.getItems().isEmpty()) {
            throw new IllegalArgumentException("فاتورة الشراء يجب أن تحتوي على منتج واحد على الأقل");
        }

        Store store = storeRepository.findById(dto.getStoreId())
                .orElseThrow(() -> new IllegalArgumentException("المتجر غير موجود: " + dto.getStoreId()));

        Supplier supplier = null;
        if (dto.getSupplierId() != null) {
            supplier = supplierRepository.findById(dto.getSupplierId()).orElse(null);
        }

        if (dto.getSupplierId() != null &&
                (supplier == null || supplier.getStore() == null
                || !dto.getStoreId().equals(supplier.getStore().getId())
                || !supplier.isActive())) {
            throw new IllegalArgumentException("Supplier unavailable");
        }

        User receiver = userRepository.findById(dto.getUserId())
                .orElseThrow(() -> new IllegalArgumentException("المستخدم غير موجود: " + dto.getUserId()));

        String invoiceNumber = "PUR-" + Year.now().getValue() + "-" + String.format("%05d", (int)(Math.random() * 90000) + 10000);

        BigDecimal subtotal = BigDecimal.ZERO;

        Purchase purchase = Purchase.builder()
                .store(store)
                .supplier(supplier)
                .invoiceNumber(invoiceNumber)
                .supplierInvoiceNumber(dto.getSupplierInvoiceNumber())
                .paymentMethod(dto.getPaymentMethod() != null ? dto.getPaymentMethod() : "CASH")
                .receivedBy(receiver)
                .status("COMPLETED")
                .notes(dto.getNotes())
                .build();

        for (CreatePurchaseItemDto itemDto : dto.getItems()) {
            Product product = productRepository.findById(itemDto.getProductId())
                    .orElseThrow(() -> new IllegalArgumentException("المنتج غير موجود: " + itemDto.getProductId()));

            if (!dto.getStoreId().equals(product.getStoreId())
                    || !product.isActive() || product.getDeletedAt() != null) {
                throw new IllegalArgumentException("Product unavailable");
            }
            if (itemDto.getQuantity() == null || itemDto.getQuantity() <= 0) {
                throw new IllegalArgumentException("Invalid purchase quantity");
            }
            int qty = itemDto.getQuantity();
            BigDecimal cost = itemDto.getUnitCost() != null ? itemDto.getUnitCost() : product.getCostPrice();
            FinancialCashService.validateAmount(cost);
            BigDecimal itemTotal = cost.multiply(BigDecimal.valueOf(qty));
            subtotal = subtotal.add(itemTotal);

            // Update product stock and cost price
            int prevStock = product.getCurrentStock();
            product.setCurrentStock(prevStock + qty);
            product.setCostPrice(cost);
            if (itemDto.getNewRetailPrice() != null && itemDto.getNewRetailPrice().compareTo(BigDecimal.ZERO) > 0) {
                product.setRetailPrice(itemDto.getNewRetailPrice());
            }
            product.setUpdatedAt(Instant.now());
            productRepository.save(product);

            // Record stock inward movement
            stockAdjustmentRepository.save(StockAdjustment.builder()
                    .store(store)
                    .product(product)
                    .user(receiver)
                    .previousStock(prevStock)
                    .adjustedQuantity(qty)
                    .newStock(prevStock + qty)
                    .reason("PURCHASE")
                    .notes("تموين من المورد: " + (supplier != null ? supplier.getName() : "مورد نقدي") + " (فاتورة: " + invoiceNumber + ")")
                    .build());

            PurchaseItem item = PurchaseItem.builder()
                    .product(product)
                    .productNameSnapshot(product.getName())
                    .quantity(qty)
                    .unitCost(cost)
                    .totalCost(itemTotal)
                    .newRetailPrice(itemDto.getNewRetailPrice())
                    .build();

            purchase.addItem(item);
        }

        BigDecimal discount = dto.getDiscountAmount() != null ? dto.getDiscountAmount() : BigDecimal.ZERO;
        FinancialCashService.validateAmount(subtotal);
        if (discount.compareTo(subtotal) > 0) {
            throw new IllegalArgumentException("Discount exceeds subtotal");
        }
        BigDecimal total = subtotal.subtract(discount);
        FinancialCashService.validateAmount(total);
        if (total.compareTo(BigDecimal.ZERO) < 0) total = BigDecimal.ZERO;

        BigDecimal paid = dto.getPaidAmount() != null ? dto.getPaidAmount() : total;
        FinancialCashService.validateAmount(paid);
        if (paid.compareTo(total) > 0) {
            throw new IllegalArgumentException("Payment exceeds purchase total");
        }
        String method = purchase.getPaymentMethod();
        if (!"CASH".equalsIgnoreCase(method)
                && !"CARD".equalsIgnoreCase(method)
                && !"BARIDIMOB".equalsIgnoreCase(method)
                && !"CREDIT".equalsIgnoreCase(method)) {
            throw new IllegalArgumentException("Unsupported payment method");
        }
        if ("CREDIT".equalsIgnoreCase(method) && paid.signum() > 0) {
            throw new IllegalArgumentException("Credit purchase cannot include a payment");
        }
        BigDecimal balance = total.subtract(paid);
        if (balance.compareTo(BigDecimal.ZERO) < 0) balance = BigDecimal.ZERO;

        purchase.setSubtotal(subtotal);
        purchase.setDiscountAmount(discount);
        purchase.setTotalAmount(total);
        purchase.setPaidAmount(paid);
        purchase.setBalanceDue(balance);

        Purchase savedPurchase = purchaseRepository.save(purchase);
        finance.recordPurchaseDebt(store.getId(), receiver.getId(),
                savedPurchase.getId(), total, paid);
        if (paid.signum() > 0) {
            finance.recordCash(store.getId(), receiver.getId(), "OUT", paid,
                    savedPurchase.getPaymentMethod(), "PURCHASE",
                    savedPurchase.getId(), "Purchase payment");
        }

        // Update supplier balance and debts
        if (supplier != null) {
            supplier.setTotalPurchases(supplier.getTotalPurchases().add(total));
            supplier.setTotalPaid(supplier.getTotalPaid().add(paid));
            supplier.setBalanceDue(supplier.getBalanceDue().add(balance));
            supplier.setUpdatedAt(Instant.now());
            supplierRepository.save(supplier);
        }

        // Audit log
        auditLogRepository.save(AuditLog.builder()
                .storeId(store.getId())
                .userId(receiver.getId())
                .action("PURCHASE")
                .entityType("PURCHASE")
                .entityId(savedPurchase.getId().toString())
                .details("Inward purchase " + invoiceNumber + " Total: " + total + " DZD (Supplier: " + (supplier != null ? supplier.getName() : "N/A") + ")")
                .ipAddress(ipAddress)
                .build());

        log.info("Purchase invoice created: {} Total: {} DZD", invoiceNumber, total);
        return savedPurchase;
    }

    public Page<Purchase> getPurchases(UUID storeId, Pageable pageable) {
        return purchaseRepository.findByStore_IdOrderByCreatedAtDesc(storeId, pageable);
    }
}
