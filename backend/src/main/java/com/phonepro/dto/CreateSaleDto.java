package com.phonepro.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Data
public class CreateSaleDto {
    private UUID storeId;
    private UUID customerId;
    private String customerNameSnapshot;
    private List<CreateSaleItemDto> items;
    private BigDecimal discountAmount;
    private BigDecimal taxAmount;
    private BigDecimal paidAmount;
    private String paymentMethod;
    private UUID cashierId;
    private String notes;
}
