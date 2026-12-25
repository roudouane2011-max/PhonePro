package com.phonepro.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Data
public class CreatePurchaseDto {
    private UUID storeId;
    private UUID supplierId;
    private String supplierInvoiceNumber;
    private List<CreatePurchaseItemDto> items;
    private BigDecimal discountAmount;
    private BigDecimal paidAmount;
    private String paymentMethod;
    private UUID userId;
    private String notes;
}
