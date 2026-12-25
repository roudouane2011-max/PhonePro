package com.phonepro.domain.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "used_phone_purchases")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler", "deletedBy", "store", "createdBy", "stockPhone"})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UsedPhonePurchase {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "store_id", nullable = false)
    private Store store;

    @Column(name = "purchase_number", nullable = false, unique = true, length = 50)
    private String purchaseNumber; // UPP-2026-0001

    @Column(name = "seller_full_name", nullable = false, length = 150)
    private String sellerFullName;

    @Column(name = "seller_phone", nullable = false, length = 50)
    private String sellerPhone;

    @Builder.Default
    @Column(name = "seller_id_type", nullable = false, length = 30)
    private String sellerIdType = "CIN"; // 'CIN', 'PERMIS', 'PASSPORT'

    @JsonIgnore
    @Column(name = "seller_id_encrypted", nullable = false, columnDefinition = "TEXT")
    private String sellerIdEncrypted;

    @Column(name = "seller_address", columnDefinition = "TEXT")
    private String sellerAddress;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "device_model_id", nullable = false)
    private DeviceModel deviceModel;

    @Column(name = "imei_1", nullable = false, length = 20)
    private String imei1;

    @Column(name = "imei_2", length = 20)
    private String imei2;

    @Column(name = "battery_health_pct")
    private Integer batteryHealthPct;

    @Builder.Default
    @Column(name = "condition_grade", nullable = false, length = 20)
    private String conditionGrade = "GRADE_B"; // 'GRADE_A_PLUS', 'GRADE_A', 'GRADE_B', 'GRADE_C'

    @Builder.Default
    @Column(name = "purchase_price", nullable = false)
    private BigDecimal purchasePrice = BigDecimal.ZERO;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "stock_phone_id")
    private StockPhone stockPhone;

    @Column(name = "seller_signature_data", columnDefinition = "TEXT")
    private String sellerSignatureData;

    @Builder.Default
    @Column(name = "legal_declaration_signed", nullable = false)
    private boolean legalDeclarationSigned = true;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", nullable = false)
    private User createdBy;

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

    public String getModelName() {
        return deviceModel != null ? deviceModel.getModelName() : null;
    }

    public String getCreatedByName() {
        return createdBy != null ? createdBy.getFullName() : null;
    }
}
