package com.phonepro.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LicenseStatusDto {
    private boolean registered;
    private boolean trialActive;
    private boolean expired;
    private String plan;        // "TRIAL", "PRO_365_DAYS", "PRO_LIFETIME"
    private String status;      // "ACTIVE", "EXPIRED", "UNREGISTERED"
    private long daysRemaining;
    private Instant expiresAt;
    private String storeName;
    private String ownerName;
    private String phone;
    private String email;
    private String installationId;
    private Instant serverTime;
}
