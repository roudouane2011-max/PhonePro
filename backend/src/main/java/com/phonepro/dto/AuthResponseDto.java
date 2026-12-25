package com.phonepro.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * PHASE 0 - added refreshToken / expiresInSeconds / role so the frontend can
 * keep a short-lived access token and renew it silently.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthResponseDto {
    private boolean success;
    private String message;

    /** short-lived access token (Bearer) */
    private String token;
    /** long-lived refresh token, only used against /api/v1/auth/refresh */
    private String refreshToken;
    private long expiresInSeconds;

    private UUID userId;
    private String username;
    private String fullName;
    private String role;

    private UUID storeId;
    private String storeName;
    private LicenseStatusDto license;
    private String redirectUrl;
}
