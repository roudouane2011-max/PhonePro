package com.phonepro.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.UUID;

@Data
public class CreateProductDto {
    private UUID storeId;
    private UUID categoryId;
    private String name;
    private String sku;
    private String barcode;
    private String productType; // 'PHONE', 'SPARE_PART', 'ACCESSORY', 'SERVICE'
    private String partType;    // 'SCREEN', 'BATTERY', 'CHARGING_PORT', 'CAMERA', etc.
    private String unit;
    private BigDecimal costPrice;
    private BigDecimal retailPrice;
    private BigDecimal wholesalePrice;
    private Integer initialStock;
    private Integer minStockAlert;
    private UUID userId;
}
