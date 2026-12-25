package com.phonepro.domain.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLRestriction;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "products")
@SQLRestriction("deleted_at IS NULL")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler", "deletedBy", "store"})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "store_id", nullable = false)
    private Store store;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    private ProductCategory category;

    @Column(length = 50)
    private String sku;

    @Column(length = 50)
    private String barcode;

    @Column(nullable = false, length = 200)
    private String name;

    @Builder.Default
    @Column(name = "product_type", nullable = false, length = 30)
    private String productType = "PHONE"; // 'PHONE', 'SPARE_PART', 'ACCESSORY', 'SERVICE'

    @Column(name = "part_type", length = 50)
    private String partType;    // 'SCREEN', 'BATTERY', 'CHARGING_PORT', 'CAMERA', 'BACK_COVER'

    @Builder.Default
    @Column(length = 20)
    private String unit = "PIECE";

    @Builder.Default
    @Column(name = "cost_price", nullable = false)
    private BigDecimal costPrice = BigDecimal.ZERO;

    @Builder.Default
    @Column(name = "retail_price", nullable = false)
    private BigDecimal retailPrice = BigDecimal.ZERO;

    @Builder.Default
    @Column(name = "wholesale_price")
    private BigDecimal wholesalePrice = BigDecimal.ZERO;

    @Builder.Default
    @Column(name = "current_stock", nullable = false)
    private int currentStock = 0;

    @Builder.Default
    @Column(name = "min_stock_alert")
    private int minStockAlert = 2;

    @Builder.Default
    @Column(nullable = false)
    private boolean active = true;

    @Builder.Default
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Builder.Default
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "deleted_by")
    private User deletedBy;

    public int getStockQuantity() {
        return currentStock;
    }

    public void setStockQuantity(int quantity) {
        this.currentStock = quantity;
    }

    public BigDecimal getSellingPrice() {
        return retailPrice;
    }

    public void setSellingPrice(BigDecimal price) {
        this.retailPrice = price;
    }

    public UUID getStoreId() {
        return store != null ? store.getId() : null;
    }
}
