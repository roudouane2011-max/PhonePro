package com.phonepro.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TrialRegistrationDto {

    @NotBlank(message = "اسم المحل أو المتجر مطلوب")
    private String storeName;

    @NotBlank(message = "اسم صاحب المحل مطلوب")
    private String ownerName;

    @NotBlank(message = "رقم الهاتف مطلوب")
    private String phone;

    @NotBlank(message = "البريد الإلكتروني مطلوب")
    @Email(message = "صيغة البريد الإلكتروني غير صحيحة")
    private String email;

    private String wilaya;
    private String address;

    @NotBlank(message = "كلمة المرور مطلوبة")
    private String password;
}
