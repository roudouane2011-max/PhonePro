package com.phonepro.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.UUID;

@Data
public class CreateRepairTicketDto {
    private UUID storeId;
    private UUID customerId;
    // Or new customer info if customerId is null:
    private String customerName;
    private String customerPhone;
    
    private UUID brandId;
    private String brandName;
    private UUID modelId;
    private String modelName;
    
    private String imeiOrSerial;
    private String color;
    private String passcodeOrPattern; // Plaintext from user input, will be encrypted
    private String problemDescription;
    private String technicianDiagnosis;
    private String conditionNotes;
    private String inspectionChecklistJson;
    private Boolean hasSimCard;
    private Boolean hasSdCard;
    
    private BigDecimal estimatedCost;
    private BigDecimal laborCost;
    private BigDecimal depositAmount;
    private String paymentMethod; // CASH, BARIDIMOB
    
    private UUID assignedTechnicianId;
    private Integer warrantyDays;
    private Boolean isSoftwareService;
    private String proofOfOwnershipPath;
    
    private UUID userId; // Current logged-in user
}
