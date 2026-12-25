package com.phonepro.service;

import com.phonepro.domain.model.*;
import com.phonepro.domain.repository.*;
import com.phonepro.dto.CreateSaleDto;
import com.phonepro.dto.CreateSaleItemDto;
import com.phonepro.security.AuthPrincipal;
import com.phonepro.security.JwtService;
import org.springframework.security.access.AccessDeniedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class SaleService {

    private final SaleRepository saleRepository;
    private final ProductRepository productRepository;
    private final StockPhoneRepository stockPhoneRepository;
    private final CustomerRepository customerRepository;
    private final AuditLogRepository auditLogRepository;
    private final UserRepository userRepository;
    private final JdbcTemplate jdbc;

    @Transactional
    public Sale createSale(CreateSaleDto dto, AuthPrincipal principal, String ipAddress) {
        UUID storeId = verifiedStore(principal);
        if (dto == null) throw new IllegalArgumentException("Missing sale");
        if (dto.getStoreId() != null && !storeId.equals(dto.getStoreId())) throw new AccessDeniedException("Store mismatch");
        if (dto.getCashierId() != null && !principal.userId().equals(dto.getCashierId())) throw new AccessDeniedException("Cashier mismatch");
        money(dto.getDiscountAmount()); money(dto.getTaxAmount()); money(dto.getPaidAmount());
        // Only an authenticated, currently active owner may enter adjustments.
        // The principal role is checked against the current database user by verifiedStore.
        if (!principal.isOwner() && (positive(dto.getDiscountAmount()) || positive(dto.getTaxAmount()))) {
            throw new AccessDeniedException("Only the owner may apply sale adjustments");
        }
        if (dto.getItems() == null || dto.getItems().isEmpty()) {
            throw new IllegalArgumentException("La vente doit contenir au moins un article");
        }

        Customer customer = null;
        if (dto.getCustomerId() != null) {
            customer = customerRepository.findById(dto.getCustomerId()).orElseThrow(() -> new IllegalArgumentException("Customer not found"));
            if (!storeId.equals(customer.getStoreId()) || !customer.isActive() || customer.getDeletedAt() != null) throw new IllegalArgumentException("Customer unavailable");
        }

        // This update is part of the same SQLite transaction as the sale.
        // Its write lock serializes successful allocations; a rollback restores the counter.
        int changed = jdbc.update("UPDATE sale_invoice_counter SET last_value = last_value + 1 WHERE id = 1 AND last_value < 9223372036854775807");
        if (changed != 1) throw new IllegalStateException("Sale invoice counter is unavailable or exhausted");
        Long number = jdbc.queryForObject("SELECT last_value FROM sale_invoice_counter WHERE id = 1", Long.class);
        if (number == null || number < 1) throw new IllegalStateException("Invalid sale invoice counter");
        String invoiceNumber = Long.toString(number);

        BigDecimal subtotal = BigDecimal.ZERO;

        Sale sale = Sale.builder()
                .storeId(storeId)
                .invoiceNumber(invoiceNumber)
                .customer(customer)
                .customerNameSnapshot(customer != null ? customer.getFullName() : dto.getCustomerNameSnapshot())
                .paymentMethod(dto.getPaymentMethod() != null ? dto.getPaymentMethod() : "CASH")
                .cashierId(principal.userId())
                .notes(dto.getNotes())
                .status("COMPLETED")
                .build();

        for (CreateSaleItemDto itemDto : dto.getItems()) {
            if (itemDto == null || itemDto.getProductId() == null || itemDto.getQuantity() == null || itemDto.getQuantity() <= 0) throw new IllegalArgumentException("Invalid product or quantity");
            Product product = productRepository.findById(itemDto.getProductId())
                    .orElseThrow(() -> new IllegalArgumentException("Produit introuvable: " + itemDto.getProductId()));

            if (!storeId.equals(product.getStoreId()) || !product.isActive()) throw new IllegalArgumentException("Product unavailable");
            int qty = itemDto.getQuantity();
            BigDecimal price = product.getRetailPrice();
            money(price);
            if (price == null) throw new IllegalArgumentException("Missing product price");
            if (itemDto.getUnitPrice() != null && itemDto.getUnitPrice().compareTo(price) != 0) throw new IllegalArgumentException("Price differs from current product price");
            BigDecimal itemTotal = price.multiply(BigDecimal.valueOf(qty));
            subtotal = subtotal.add(itemTotal);

            StockPhone stockPhone = null;
            String imei = itemDto.getImeiSnapshot();

            if (itemDto.getStockPhoneId() != null) {
                if (qty != 1) throw new IllegalArgumentException("A stock phone requires quantity one");
                int claimed = stockPhoneRepository.claimForSale(itemDto.getStockPhoneId(), storeId, product.getId(), Instant.now());
                if (claimed != 1) throw new IllegalStateException("Phone unavailable or does not match product");
                stockPhone = stockPhoneRepository.findById(itemDto.getStockPhoneId()).orElseThrow(() -> new IllegalStateException("Phone unavailable"));
                imei = stockPhone.getImei1();
            } else if (imei != null && !imei.isBlank()) {
                throw new IllegalArgumentException("IMEI requires a stock phone");
            }
            if (productRepository.decrementAvailable(product.getId().toString(), storeId.toString(), qty) != 1) throw new IllegalStateException("Insufficient stock or product unavailable");

            SaleItem item = SaleItem.builder()
                    .product(product)
                    .stockPhone(stockPhone)
                    .imeiSnapshot(imei)
                    .productNameSnapshot(product.getName())
                    .quantity(qty)
                    .unitPrice(price)
                    .unitCost(product.getCostPrice())
                    .totalPrice(itemTotal)
                    .warrantyMonths(itemDto.getWarrantyMonths() != null ? itemDto.getWarrantyMonths() : (stockPhone != null && stockPhone.getWarrantyMonths() != null ? stockPhone.getWarrantyMonths() : 0))
                    .build();

            sale.addItem(item);
        }

        BigDecimal discount = dto.getDiscountAmount() != null ? dto.getDiscountAmount() : BigDecimal.ZERO;
        BigDecimal tax = dto.getTaxAmount() != null ? dto.getTaxAmount() : BigDecimal.ZERO;
        if (discount.compareTo(subtotal) > 0) throw new IllegalArgumentException("Discount exceeds subtotal");
        BigDecimal total = subtotal.subtract(discount).add(tax);
        if (total.compareTo(BigDecimal.ZERO) < 0) throw new IllegalArgumentException("Discount exceeds sale amount");
        money(subtotal); money(total);

        BigDecimal paid = dto.getPaidAmount() != null ? dto.getPaidAmount() : total;
        BigDecimal change = paid.subtract(total);
        if (change.compareTo(BigDecimal.ZERO) < 0) change = BigDecimal.ZERO;

        sale.setSubtotal(subtotal);
        sale.setDiscountAmount(discount);
        sale.setTaxAmount(tax);
        sale.setTotalAmount(total);
        sale.setPaidAmount(paid);
        sale.setChangeAmount(change);

        Sale savedSale = saleRepository.save(sale);
        FinancialDebtRecorder.record(jdbc, storeId, principal.userId(),
                "SALE", savedSale.getId(), total, paid);

        // Only cash actually retained belongs in the physical cash drawer.
        // This insert is in the same transaction as the sale and stock update.
        if ("CASH".equalsIgnoreCase(savedSale.getPaymentMethod())) {
            BigDecimal cashReceived = paid.subtract(change);
            if (cashReceived.signum() > 0) {
                long amountMinor = cashReceived.movePointRight(2).longValueExact();
                jdbc.update(
                    "INSERT INTO financial_cash_movements " +
                    "(id, store_id, direction, amount_minor, source_type, " +
                    "source_id, description, created_by) VALUES (?,?,?,?,?,?,?,?)",
                    UUID.randomUUID().toString(),
                    storeId.toString(),
                    "IN",
                    amountMinor,
                    "SALE",
                    savedSale.getId().toString(),
                    "Sale " + savedSale.getInvoiceNumber(),
                    principal.userId().toString()
                );
            }
        }

        // Update customer spending
        if (customer != null) {
            customer.setTotalSpent(customer.getTotalSpent().add(total));
            customerRepository.save(customer);
        }

        // Audit log
        auditLogRepository.save(AuditLog.builder()
                .storeId(storeId)
                .userId(principal.userId())
                .action("SALE")
                .entityType("SALE")
                .entityId(savedSale.getId().toString())
                .details("Invoice: " + invoiceNumber + " Total: " + total + " DZD Method: " + sale.getPaymentMethod())
                .ipAddress(ipAddress)
                .build());

        log.info("Sale completed: {} Total: {} DZD", invoiceNumber, total);
        return savedSale;
    }

    @Transactional(readOnly = true)
    public Page<Sale> getSales(UUID storeId, AuthPrincipal principal, Pageable pageable) {
        if (!verifiedStore(principal).equals(storeId)) throw new AccessDeniedException("Store mismatch");
        return saleRepository.findByStoreIdOrderByCreatedAtDesc(storeId, pageable);
    }

    @Transactional(readOnly = true)
    public Sale getSaleById(UUID id, AuthPrincipal principal) {
        UUID store = verifiedStore(principal);
        Sale sale = saleRepository.findById(id).orElseThrow(() -> new IllegalArgumentException("Facture introuvable"));
        if (!store.equals(sale.getStoreId())) throw new AccessDeniedException("Store mismatch");
        return sale;
    }

    private UUID verifiedStore(AuthPrincipal principal) {
        if (principal == null || principal.userId() == null || principal.storeId() == null) throw new AccessDeniedException("Authentication required");
        User user = userRepository.findById(principal.userId()).orElseThrow(() -> new AccessDeniedException("User unavailable"));
        if (!user.isActive() || user.getDeletedAt() != null || !principal.storeId().equals(user.getStoreId())
                || !JwtService.roleOf(user).equals(principal.role())) throw new AccessDeniedException("User unavailable or role changed");
        return principal.storeId();
    }

    private static boolean positive(BigDecimal amount) {
        return amount != null && amount.signum() > 0;
    }

    private static void money(BigDecimal amount) {
        if (amount != null && (amount.signum() < 0 || amount.scale() > 2 || amount.precision() - amount.scale() > 12)) throw new IllegalArgumentException("Invalid monetary amount");
    }
}
