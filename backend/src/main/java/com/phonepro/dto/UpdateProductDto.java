package com.phonepro.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.UUID;

@Data
public class UpdateProductDto {
    private UUID categoryId;
    private String name;
    private String sku;
    private String barcode;
    private String productType;
    private String partType;
    private String unit;
    private BigDecimal costPrice;
    private BigDecimal retailPrice;
    private BigDecimal wholesalePrice;
    private Integer currentStock;
    private Integer minStockAlert;
    private Boolean active;
    private UUID userId;
}
