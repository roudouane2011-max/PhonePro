package com.phonepro.service;

import com.phonepro.domain.model.SystemSetting;
import com.phonepro.domain.repository.SystemSettingRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Settings-resolution tests: the defaults ARE the pre-feature behaviour, so
 * a store with no saved rows must resolve exactly the documented defaults,
 * and invalid values must be rejected before anything is persisted.
 */
class StoreSettingsServiceTest {

    private final SystemSettingRepository repository = mock(SystemSettingRepository.class);
    private final StoreSettingsService service = new StoreSettingsService(repository);
    private final UUID storeId = UUID.randomUUID();

    @Test
    void defaultsAreTheHistoricalBehaviourWhenNothingIsSaved() {
        when(repository.findByStoreId(storeId)).thenReturn(List.of());

        Map<String, String> resolved = service.resolveAll(storeId);

        assertEquals(7, resolved.size());
        // Receipt template facts from RepairService (1.3.2): @page size 80mm
        // auto, body width 78mm, no auto-print onload, no footer element,
        // and no RC/NIF line anywhere on the receipt.
        assertEquals("mm80", resolved.get(StoreSettingsService.KEY_RECEIPT_PAPER));
        assertEquals("1", resolved.get(StoreSettingsService.KEY_RECEIPT_COPIES));
        assertEquals("false", resolved.get(StoreSettingsService.KEY_RECEIPT_AUTO_PRINT));
        assertEquals("", resolved.get(StoreSettingsService.KEY_RECEIPT_FOOTER));
        assertEquals("false", resolved.get(StoreSettingsService.KEY_RECEIPT_SHOW_RC_NIF));
        assertEquals("", resolved.get(StoreSettingsService.KEY_CONTRACT_FOOTER));
        // The default clauses are the contract's legal declaration verbatim.
        assertEquals(StoreSettingsService.DEFAULT_CONTRACT_CLAUSES,
                resolved.get(StoreSettingsService.KEY_CONTRACT_CLAUSES));
        assertTrue(StoreSettingsService.DEFAULT_CONTRACT_CLAUSES
                .startsWith("<strong>تصريح وإقرار بالملكية الكاملة:</strong><br>"));
        assertTrue(StoreSettingsService.DEFAULT_CONTRACT_CLAUSES
                .endsWith("في حال ثبت خلاف ذلك."));
        assertTrue(StoreSettingsService.DEFAULT_CONTRACT_CLAUSES
                .contains("المسؤولية الجزائية والمدنية الكاملة"));
    }

    @Test
    void savedRowsOverrideDefaults() {
        when(repository.findByStoreId(storeId)).thenReturn(List.of(
                SystemSetting.builder().storeId(storeId)
                        .settingKey(StoreSettingsService.KEY_RECEIPT_PAPER).settingValue("mm58").build(),
                SystemSetting.builder().storeId(storeId)
                        .settingKey(StoreSettingsService.KEY_RECEIPT_FOOTER).settingValue("شكراً").build()));

        Map<String, String> resolved = service.resolveAll(storeId);

        assertEquals("mm58", resolved.get(StoreSettingsService.KEY_RECEIPT_PAPER));
        assertEquals("شكراً", resolved.get(StoreSettingsService.KEY_RECEIPT_FOOTER));
        assertEquals("1", resolved.get(StoreSettingsService.KEY_RECEIPT_COPIES));
    }

    @Test
    void singleGetFallsBackToDefault() {
        when(repository.findByStoreIdAndSettingKey(storeId, StoreSettingsService.KEY_RECEIPT_PAPER))
                .thenReturn(Optional.empty());
        assertEquals("mm80", service.get(storeId, StoreSettingsService.KEY_RECEIPT_PAPER));
    }

    @Test
    void unknownKeyIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> service.saveAll(storeId, Map.of("print.unknown", "x")));
        verify(repository, never()).save(any());
    }

    @Test
    void invalidValuesAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> service.validate(StoreSettingsService.KEY_RECEIPT_PAPER, "a5"));
        assertThrows(IllegalArgumentException.class,
                () -> service.validate(StoreSettingsService.KEY_RECEIPT_COPIES, "0"));
        assertThrows(IllegalArgumentException.class,
                () -> service.validate(StoreSettingsService.KEY_RECEIPT_COPIES, "4"));
        assertThrows(IllegalArgumentException.class,
                () -> service.validate(StoreSettingsService.KEY_RECEIPT_COPIES, "abc"));
        assertThrows(IllegalArgumentException.class,
                () -> service.validate(StoreSettingsService.KEY_RECEIPT_AUTO_PRINT, "yes"));
        assertThrows(IllegalArgumentException.class,
                () -> service.validate(StoreSettingsService.KEY_RECEIPT_SHOW_RC_NIF, "1"));
        assertThrows(IllegalArgumentException.class,
                () -> service.validate(StoreSettingsService.KEY_CONTRACT_CLAUSES, "   "));
        verify(repository, never()).save(any());
    }

    @Test
    void copiesValueIsNormalized() {
        assertEquals("2", service.validate(StoreSettingsService.KEY_RECEIPT_COPIES, " 2 "));
    }

    @Test
    void saveAllPersistsValidatedRows() {
        java.util.List<SystemSetting> saved = new java.util.ArrayList<>();
        when(repository.findByStoreIdAndSettingKey(any(), any())).thenReturn(Optional.empty());
        when(repository.save(any(SystemSetting.class))).thenAnswer(inv -> {
            SystemSetting s = inv.getArgument(0);
            saved.add(s);
            return s;
        });
        when(repository.findByStoreId(storeId)).thenAnswer(inv -> saved);

        Map<String, String> resolved = service.saveAll(storeId, Map.of(
                StoreSettingsService.KEY_RECEIPT_PAPER, "a4",
                StoreSettingsService.KEY_RECEIPT_AUTO_PRINT, "true"));

        assertEquals("a4", resolved.get(StoreSettingsService.KEY_RECEIPT_PAPER));
        verify(repository, org.mockito.Mockito.times(2)).save(any(SystemSetting.class));
    }
}
