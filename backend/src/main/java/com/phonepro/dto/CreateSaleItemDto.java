package com.phonepro.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.UUID;

@Data
public class CreateSaleItemDto {
    private UUID productId;
    private UUID stockPhoneId;
    private String imeiSnapshot;
    private Integer quantity;
    private BigDecimal unitPrice;
    private Integer warrantyMonths;
}
