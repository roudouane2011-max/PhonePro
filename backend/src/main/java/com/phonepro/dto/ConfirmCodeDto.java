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
public class ConfirmCodeDto {

    @NotBlank(message = "البريد الإلكتروني مطلوب")
    private String email;

    @NotBlank(message = "رمز التأكيد مطلوب")
    private String code;
}
