package com.phonepro.domain.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "repair_tickets")
@SQLRestriction("deleted_at IS NULL")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RepairTicket {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "store_id", nullable = false)
    private UUID storeId;

    @Column(name = "ticket_number", nullable = false, unique = true, length = 50)
    private String ticketNumber;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "device_brand_id", nullable = false)
    private DeviceBrand deviceBrand;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "device_model_id", nullable = false)
    private DeviceModel deviceModel;

    @Column(name = "imei_or_serial", length = 50)
    private String imeiOrSerial;

    @Column(length = 50)
    private String color;

    @JsonIgnore
    @Column(name = "passcode_or_pattern_encrypted", columnDefinition = "TEXT")
    private String passcodeOrPatternEncrypted;

    @Column(name = "passcode_wiped_at")
    private Instant passcodeWipedAt;

    @Column(name = "problem_description", nullable = false, columnDefinition = "TEXT")
    private String problemDescription;

    @Column(name = "technician_diagnosis", columnDefinition = "TEXT")
    private String technicianDiagnosis;

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name = "inspection_checklist_json", columnDefinition = "jsonb")
    private String inspectionChecklistJson;

    @Column(name = "condition_notes", columnDefinition = "TEXT")
    private String conditionNotes;

    @Builder.Default
    @Column(name = "has_sim_card", nullable = false)
    private Boolean hasSimCard = false;

    @Builder.Default
    @Column(name = "has_sd_card", nullable = false)
    private Boolean hasSdCard = false;

    @Builder.Default
    @Column(name = "estimated_cost", precision = 12, scale = 2)
    private BigDecimal estimatedCost = BigDecimal.ZERO;

    @Builder.Default
    @Column(name = "parts_cost", nullable = false, precision = 12, scale = 2)
    private BigDecimal partsCost = BigDecimal.ZERO;

    @Builder.Default
    @Column(name = "labor_cost", nullable = false, precision = 12, scale = 2)
    private BigDecimal laborCost = BigDecimal.ZERO;

    @Builder.Default
    @Column(name = "diagnostic_fee", nullable = false, precision = 12, scale = 2)
    private BigDecimal diagnosticFee = BigDecimal.ZERO;

    @Builder.Default
    @Column(name = "total_cost", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalCost = BigDecimal.ZERO;

    @Builder.Default
    @Column(name = "deposit_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal depositAmount = BigDecimal.ZERO;

    @Builder.Default
    @Column(name = "balance_due", nullable = false, precision = 12, scale = 2)
    private BigDecimal balanceDue = BigDecimal.ZERO;

    @Column(name = "assigned_technician_id")
    private UUID assignedTechnicianId;

    @Column(name = "technician_commission_pct", precision = 5, scale = 2)
    private BigDecimal technicianCommissionPct;

    @Builder.Default
    @Column(name = "technician_commission_amount", precision = 12, scale = 2)
    private BigDecimal technicianCommissionAmount = BigDecimal.ZERO;

    @Builder.Default
    @Column(nullable = false, length = 30)
    private String status = "RECEIVED";

    @Builder.Default
    @Column(name = "warranty_days", nullable = false)
    private Integer warrantyDays = 30;

    @Column(name = "warranty_expires_at")
    private Instant warrantyExpiresAt;

    @Builder.Default
    @Column(name = "is_warranty_claim", nullable = false)
    private Boolean isWarrantyClaim = false;

    @Column(name = "original_ticket_id")
    private UUID originalTicketId;

    @Builder.Default
    @Column(name = "is_software_service", nullable = false)
    private Boolean isSoftwareService = false;

    @Column(name = "proof_of_ownership_path", columnDefinition = "TEXT")
    private String proofOfOwnershipPath;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Builder.Default
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "deleted_by")
    private UUID deletedBy;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
        if (updatedAt == null) updatedAt = Instant.now();
        recalculateTotals();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
        recalculateTotals();
    }

    public void recalculateTotals() {
        if (partsCost == null) partsCost = BigDecimal.ZERO;
        if (laborCost == null) laborCost = BigDecimal.ZERO;
        if (depositAmount == null) depositAmount = BigDecimal.ZERO;
        
        // Total cost is parts + labor (or diagnostic fee if refused)
        if ("DEVIS_REFUSED".equals(status) && diagnosticFee != null && diagnosticFee.compareTo(BigDecimal.ZERO) > 0) {
            totalCost = diagnosticFee;
        } else {
            totalCost = partsCost.add(laborCost);
        }
        balanceDue = totalCost.subtract(depositAmount);
        if (balanceDue.compareTo(BigDecimal.ZERO) < 0) {
            balanceDue = BigDecimal.ZERO;
        }
    }
}
