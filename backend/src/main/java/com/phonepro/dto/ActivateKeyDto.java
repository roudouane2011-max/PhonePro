package com.phonepro.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ActivateKeyDto {
    @NotBlank(message = "مفتاح الترخيص مطلوب")
    private String licenseKey;
}
