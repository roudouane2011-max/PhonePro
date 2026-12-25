package com.phonepro.service;

import com.phonepro.domain.model.*;
import com.phonepro.domain.repository.*;
import com.phonepro.dto.CreateProductDto;
import com.phonepro.dto.StockAdjustmentDto;
import com.phonepro.dto.UpdateProductDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class ProductService {

    private final ProductRepository productRepository;
    private final ProductCategoryRepository categoryRepository;
    private final StoreRepository storeRepository;
    private final UserRepository userRepository;
    private final StockAdjustmentRepository stockAdjustmentRepository;
    private final AuditLogRepository auditLogRepository;

    @Transactional
    public Product createProduct(CreateProductDto dto, String ipAddress) {
        if (dto.getName() == null || dto.getName().isBlank()) {
            throw new IllegalArgumentException("اسم المنتج إجباري");
        }

        Store store = storeRepository.findById(dto.getStoreId())
                .orElseThrow(() -> new IllegalArgumentException("المتجر غير موجود: " + dto.getStoreId()));

        ProductCategory category = null;
        if (dto.getCategoryId() != null) {
            category = categoryRepository.findById(dto.getCategoryId()).orElse(null);
        }

        // Use compact UUID-derived internal codes, readable by CODE128 scanners.
        // Database unique indexes protect both supplied and generated identifiers.
        String barcode = dto.getBarcode() != null && !dto.getBarcode().isBlank()
                ? dto.getBarcode().trim()
                : "PP" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
        String sku = dto.getSku() != null && !dto.getSku().isBlank()
                ? dto.getSku().trim().toUpperCase(Locale.ROOT)
                : "SKU-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase(Locale.ROOT);

        int initialStock = dto.getInitialStock() != null ? dto.getInitialStock() : 0;
        int minStock = dto.getMinStockAlert() != null ? dto.getMinStockAlert() : 2;

        Product product = Product.builder()
                .store(store)
                .category(category)
                .name(dto.getName().trim())
                .sku(sku)
                .barcode(barcode)
                .productType(dto.getProductType() != null ? dto.getProductType() : "ACCESSORY")
                .partType(dto.getPartType())
                .unit(dto.getUnit() != null ? dto.getUnit() : "PIECE")
                .costPrice(dto.getCostPrice() != null ? dto.getCostPrice() : BigDecimal.ZERO)
                .retailPrice(dto.getRetailPrice() != null ? dto.getRetailPrice() : BigDecimal.ZERO)
                .wholesalePrice(dto.getWholesalePrice() != null ? dto.getWholesalePrice() : BigDecimal.ZERO)
                .currentStock(initialStock)
                .minStockAlert(minStock)
                .active(true)
                .build();

        Product saved = productRepository.save(product);

        // Record initial stock movement if > 0
        if (initialStock > 0 && dto.getUserId() != null) {
            User user = userRepository.findById(dto.getUserId()).orElse(null);
            if (user != null) {
                stockAdjustmentRepository.save(StockAdjustment.builder()
                        .store(store)
                        .product(saved)
                        .user(user)
                        .previousStock(0)
                        .adjustedQuantity(initialStock)
                        .newStock(initialStock)
                        .reason("INITIAL_STOCK")
                        .notes("الرصيد الأولي عند إنشاء المنتج")
                        .build());
            }
        }

        // Audit log
        auditLogRepository.save(AuditLog.builder()
                .storeId(dto.getStoreId())
                .userId(dto.getUserId())
                .action("CREATE")
                .entityType("PRODUCT")
                .entityId(saved.getId().toString())
                .details("Created product: " + saved.getName() + " Barcode: " + saved.getBarcode() + " Stock: " + saved.getCurrentStock())
                .ipAddress(ipAddress)
                .build());

        log.info("Product created: {} (Barcode: {}, Stock: {})", saved.getName(), saved.getBarcode(), saved.getCurrentStock());
        return saved;
    }

    @Transactional
    public Product updateProduct(UUID id, UpdateProductDto dto, String ipAddress) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("المنتج غير موجود: " + id));

        if (dto.getName() != null && !dto.getName().isBlank()) {
            product.setName(dto.getName().trim());
        }
        if (dto.getCategoryId() != null) {
            ProductCategory cat = categoryRepository.findById(dto.getCategoryId()).orElse(null);
            product.setCategory(cat);
        }
        if (dto.getBarcode() != null) product.setBarcode(dto.getBarcode().trim());
        if (dto.getSku() != null) product.setSku(dto.getSku().trim().toUpperCase(Locale.ROOT));
        if (dto.getProductType() != null) product.setProductType(dto.getProductType());
        if (dto.getPartType() != null) product.setPartType(dto.getPartType());
        if (dto.getUnit() != null) product.setUnit(dto.getUnit());
        if (dto.getCostPrice() != null) product.setCostPrice(dto.getCostPrice());
        if (dto.getRetailPrice() != null) product.setRetailPrice(dto.getRetailPrice());
        if (dto.getWholesalePrice() != null) product.setWholesalePrice(dto.getWholesalePrice());
        if (dto.getCurrentStock() != null) product.setCurrentStock(dto.getCurrentStock());
        if (dto.getMinStockAlert() != null) product.setMinStockAlert(dto.getMinStockAlert());
        if (dto.getActive() != null) product.setActive(dto.getActive());

        product.setUpdatedAt(Instant.now());
        Product updated = productRepository.save(product);

        auditLogRepository.save(AuditLog.builder()
                .storeId(product.getStore().getId())
                .userId(dto.getUserId())
                .action("UPDATE")
                .entityType("PRODUCT")
                .entityId(updated.getId().toString())
                .details("Updated product: " + updated.getName() + " Price: " + updated.getRetailPrice() + " Stock: " + updated.getCurrentStock())
                .ipAddress(ipAddress)
                .build());

        return updated;
    }

    @Transactional
    public void deleteProduct(UUID id, UUID userId, String ipAddress) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("المنتج غير موجود: " + id));

        User user = userId != null ? userRepository.findById(userId).orElse(null) : null;
        product.setDeletedAt(Instant.now());
        product.setDeletedBy(user);
        product.setActive(false);
        productRepository.save(product);

        auditLogRepository.save(AuditLog.builder()
                .storeId(product.getStore().getId())
                .userId(userId)
                .action("DELETE")
                .entityType("PRODUCT")
                .entityId(product.getId().toString())
                .details("Soft-deleted product: " + product.getName())
                .ipAddress(ipAddress)
                .build());

        log.info("Soft-deleted product: {}", product.getName());
    }

    @Transactional
    public StockAdjustment adjustStock(StockAdjustmentDto dto, String ipAddress) {
        Product product = productRepository.findById(dto.getProductId())
                .orElseThrow(() -> new IllegalArgumentException("المنتج غير موجود: " + dto.getProductId()));

        User user = userRepository.findById(dto.getUserId())
                .orElseThrow(() -> new IllegalArgumentException("المستخدم غير موجود: " + dto.getUserId()));

        int prevStock = product.getCurrentStock();
        int newStock;
        int delta;

        if (Boolean.TRUE.equals(dto.getIsAbsoluteNewStock())) {
            newStock = Math.max(0, dto.getAdjustedQuantity());
            delta = newStock - prevStock;
        } else {
            delta = dto.getAdjustedQuantity();
            newStock = Math.max(0, prevStock + delta);
        }

        product.setCurrentStock(newStock);
        product.setUpdatedAt(Instant.now());
        productRepository.save(product);

        StockAdjustment adjustment = StockAdjustment.builder()
                .store(product.getStore())
                .product(product)
                .user(user)
                .previousStock(prevStock)
                .adjustedQuantity(delta)
                .newStock(newStock)
                .reason(dto.getReason() != null ? dto.getReason() : "CORRECTION")
                .notes(dto.getNotes())
                .build();

        StockAdjustment saved = stockAdjustmentRepository.save(adjustment);

        auditLogRepository.save(AuditLog.builder()
                .storeId(product.getStore().getId())
                .userId(user.getId())
                .action("STOCK_ADJUST")
                .entityType("PRODUCT")
                .entityId(product.getId().toString())
                .details("Stock adjusted for " + product.getName() + " from " + prevStock + " to " + newStock + " (delta: " + delta + ", reason: " + adjustment.getReason() + ")")
                .ipAddress(ipAddress)
                .build());

        return saved;
    }

    public Page<Product> getProducts(UUID storeId, String query, String productType, UUID categoryId, Pageable pageable) {
        if (query != null && !query.isBlank()) {
            return productRepository.searchProducts(storeId, query.trim(), pageable);
        }
        if (productType != null && !productType.isBlank() && !"ALL".equalsIgnoreCase(productType)) {
            return productRepository.findByStore_IdAndProductType(storeId, productType.toUpperCase(), pageable);
        }
        if (categoryId != null) {
            return productRepository.findByStore_IdAndCategory_Id(storeId, categoryId, pageable);
        }
        return productRepository.findByStore_Id(storeId, pageable);
    }

    public Product getProductById(UUID id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("المنتج غير موجود: " + id));
    }

    public Optional<Product> findByBarcode(UUID storeId, String barcode) {
        if (barcode == null || barcode.isBlank()) return Optional.empty();
        return productRepository.findByStore_IdAndBarcode(storeId, barcode.trim());
    }

    public List<Product> getLowStockProducts(UUID storeId) {
        return productRepository.findLowStockProducts(storeId);
    }

    public Map<String, Object> getInventoryStats(UUID storeId) {
        long totalProducts = productRepository.countByStore_Id(storeId);
        long lowStockCount = productRepository.countLowStock(storeId);
        BigDecimal costValue = productRepository.calculateInventoryCostValue(storeId);
        BigDecimal retailValue = productRepository.calculateInventoryRetailValue(storeId);
        BigDecimal potentialMargin = retailValue.subtract(costValue);

        Map<String, Object> stats = new HashMap<>();
        stats.put("totalProducts", totalProducts);
        stats.put("lowStockCount", lowStockCount);
        stats.put("inventoryCostValue", costValue);
        stats.put("inventoryRetailValue", retailValue);
        stats.put("potentialMargin", potentialMargin);
        return stats;
    }
}
