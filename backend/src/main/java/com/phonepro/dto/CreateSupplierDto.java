package com.phonepro.dto;

import lombok.Data;

import java.util.UUID;

@Data
public class CreateSupplierDto {
    private UUID storeId;
    private String name;
    private String companyName;
    private String phone;
    private String phoneSecondary;
    private String address;
    private String city;
    private String rcNumber;
    private String nif;
    private String notes;
}
