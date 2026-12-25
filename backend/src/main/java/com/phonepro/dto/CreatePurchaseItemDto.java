package com.phonepro.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.UUID;

@Data
public class CreatePurchaseItemDto {
    private UUID productId;
    private Integer quantity;
    private BigDecimal unitCost;
    private BigDecimal newRetailPrice;
}
