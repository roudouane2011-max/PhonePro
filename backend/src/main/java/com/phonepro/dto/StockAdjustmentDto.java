package com.phonepro.dto;

import lombok.Data;

import java.util.UUID;

@Data
public class StockAdjustmentDto {
    private UUID storeId;
    private UUID productId;
    private Integer adjustedQuantity; // +5 or -2 or absolute target
    private Boolean isAbsoluteNewStock; // if true, adjustedQuantity is the new stock count
    private String reason; // 'INVENTORY_COUNT', 'DAMAGED', 'LOST', 'CORRECTION', 'INITIAL_STOCK'
    private String notes;
    private UUID userId;
}
