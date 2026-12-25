package com.phonepro.domain.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "stock_phones")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler", "deletedBy", "store"})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StockPhone {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "store_id", nullable = false)
    private Store store;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "model_id")
    private DeviceModel model;

    @Column(name = "imei_1", nullable = false, length = 20)
    private String imei1;

    @Column(name = "imei_2", length = 20)
    private String imei2;

    @Column(name = "serial_number", length = 50)
    private String serialNumber;

    @Builder.Default
    @Column(name = "condition_type", nullable = false, length = 20)
    private String conditionType = "NEW"; // 'NEW', 'USED', 'REFURBISHED'

    @Column(name = "condition_grade", length = 20)
    private String conditionGrade;

    @Column(name = "battery_health_pct")
    private Integer batteryHealthPct;

    @Column(length = 50)
    private String color;

    @Column(name = "storage_capacity_gb")
    private Integer storageCapacityGb;

    @Column(name = "ram_gb")
    private Integer ramGb;

    @Builder.Default
    @Column(name = "purchase_price", nullable = false)
    private BigDecimal purchasePrice = BigDecimal.ZERO;

    @Builder.Default
    @Column(name = "sale_price", nullable = false)
    private BigDecimal salePrice = BigDecimal.ZERO;

    @Builder.Default
    @Column(name = "warranty_months")
    private Integer warrantyMonths = 12;

    @Builder.Default
    @Column(nullable = false, length = 20)
    private String status = "IN_STOCK"; // 'IN_STOCK', 'SOLD', 'RESERVED', 'RETURNED'

    @Column(name = "sold_at")
    private Instant soldAt;

    @Column(columnDefinition = "TEXT")
    private String notes;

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

    public UUID getStoreId() {
        return store != null ? store.getId() : null;
    }
}
