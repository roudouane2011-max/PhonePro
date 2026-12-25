package com.phonepro.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.UUID;

@Data
public class PurchaseUsedPhoneDto {
    private UUID storeId;
    private String sellerFullName;
    private String sellerPhone;
    private String sellerIdType; // CIN, PERMIS, PASSPORT
    private String sellerIdNumber; // Plaintext, will be encrypted with AES-256-GCM
    private String sellerAddress;
    
    private UUID brandId;
    private String modelName;
    private UUID deviceModelId;
    private String storageCapacity;
    private String imei1;
    private String imei2;
    private Integer batteryHealthPct;
    private String conditionGrade; // GRADE_A_PLUS, GRADE_A, GRADE_B, GRADE_C
    private BigDecimal purchasePrice;
    private BigDecimal intendedSellingPrice;
    private BigDecimal targetSellingPrice;

    public BigDecimal getEffectiveSellingPrice() {
        if (intendedSellingPrice != null) return intendedSellingPrice;
        if (targetSellingPrice != null) return targetSellingPrice;
        return purchasePrice != null ? purchasePrice.multiply(new BigDecimal("1.20")) : BigDecimal.ZERO;
    }
    
    private String sellerSignatureData; // Base64 or path
    private Boolean legalDeclarationSigned;
    private String notes;
    private UUID userId;
}
