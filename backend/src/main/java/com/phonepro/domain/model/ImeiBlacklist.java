package com.phonepro.domain.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "imei_blacklist")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ImeiBlacklist {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true, length = 20)
    private String imei;

    @Column(name = "brand_model", length = 100)
    private String brandModel;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String reason; // 'STOLEN', 'POLICE_WARRANT', 'SUSPICIOUS'

    @Column(name = "reported_by", length = 100)
    private String reportedBy;

    @Column(name = "police_report_number", length = 100)
    private String policeReportNumber;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
}
