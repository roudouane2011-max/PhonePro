package com.phonepro.service;

import com.phonepro.domain.model.SystemSetting;
import com.phonepro.domain.repository.SystemSettingRepository;
import com.phonepro.domain.repository.StoreRepository;
import com.phonepro.security.LicenseTokenVerifier;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LocalTrialExpiryTest {
    @Test void rejectsMissingMalformedAndExpiredDates() {
        for (String expiry : new String[]{null, "not-a-date", Instant.now().minusSeconds(120).toString()}) {
            var repo = mock(SystemSettingRepository.class);
            when(repo.findByStoreIdAndSettingKey(any(), anyString())).thenAnswer(inv -> {
                String key = inv.getArgument(1);
                String value = key.equals(LicensingService.K_LOCAL_TRIAL) ? "true" : key.equals(LicensingService.K_EXPIRES) ? expiry : null;
                return value == null ? Optional.empty() : Optional.of(SystemSetting.builder().settingValue(value).build());
            });
            var service = new LicensingService(repo, mock(StoreRepository.class), mock(DeveloperCenterClient.class), mock(LicenseTokenVerifier.class));
            var status = service.getLicenseStatus(UUID.randomUUID());
            assertTrue(status.isExpired());
            assertFalse(status.isTrialActive());
        }
    }
    @Test void futureDateIsActiveInLegacyLocalTrialMode() {
        var repo = mock(SystemSettingRepository.class);
        when(repo.findByStoreIdAndSettingKey(any(), anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(1);
            String value = key.equals(LicensingService.K_LOCAL_TRIAL) ? "true" : key.equals(LicensingService.K_EXPIRES) ? Instant.now().plusSeconds(3600).toString() : null;
            return value == null ? Optional.empty() : Optional.of(SystemSetting.builder().settingValue(value).build());
        });
        var service = new LicensingService(repo, mock(StoreRepository.class), mock(DeveloperCenterClient.class), mock(LicenseTokenVerifier.class));
        var status = service.getLicenseStatus(UUID.randomUUID());
        assertFalse(status.isExpired());
        assertTrue(status.isTrialActive());
    }
}
