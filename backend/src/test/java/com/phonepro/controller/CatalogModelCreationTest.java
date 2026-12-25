package com.phonepro.controller;

import com.phonepro.domain.model.DeviceBrand;
import com.phonepro.domain.model.DeviceModel;
import com.phonepro.domain.repository.DeviceBrandRepository;
import com.phonepro.domain.repository.DeviceModelRepository;
import com.phonepro.domain.repository.ProductRepository;
import com.phonepro.domain.repository.StockPhoneRepository;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CatalogModelCreationTest {

    private final DeviceBrandRepository brands = mock(DeviceBrandRepository.class);
    private final DeviceModelRepository models = mock(DeviceModelRepository.class);
    private final CatalogController controller = new CatalogController(
            brands, models, mock(ProductRepository.class), mock(StockPhoneRepository.class));

    private final UUID brandId = UUID.randomUUID();
    private final DeviceBrand samsung = DeviceBrand.builder().name("Samsung").build();

    @Test
    void createsANewModelForAKnownBrand() {
        when(brands.findById(brandId)).thenReturn(Optional.of(samsung));
        when(models.findByBrand_IdAndModelNameIgnoreCase(brandId, "Galaxy A54")).thenReturn(Optional.empty());
        when(models.save(any(DeviceModel.class))).thenAnswer(inv -> inv.getArgument(0));

        var res = controller.createModel(brandId, Map.of("name", "  Galaxy A54  "));

        assertEquals(200, res.getStatusCode().value());
        assertNotNull(res.getBody());
        assertEquals("Galaxy A54", res.getBody().getModelName());
        assertEquals(samsung, res.getBody().getBrand());
        verify(models).save(any(DeviceModel.class));
    }

    @Test
    void duplicateModelNameReturnsTheExistingOneWithoutSaving() {
        DeviceModel existing = DeviceModel.builder().brand(samsung).modelName("Galaxy A54").build();
        when(brands.findById(brandId)).thenReturn(Optional.of(samsung));
        when(models.findByBrand_IdAndModelNameIgnoreCase(brandId, "galaxy a54")).thenReturn(Optional.of(existing));

        var res = controller.createModel(brandId, Map.of("name", "galaxy a54"));

        assertEquals(200, res.getStatusCode().value());
        assertSame(existing, res.getBody());
        verify(models, never()).save(any(DeviceModel.class));
    }

    @Test
    void blankNameIsRejected() {
        var res = controller.createModel(brandId, Map.of("name", "   "));
        assertEquals(400, res.getStatusCode().value());
        verify(models, never()).save(any(DeviceModel.class));
    }

    @Test
    void unknownBrandIsNotFound() {
        when(brands.findById(brandId)).thenReturn(Optional.empty());
        var res = controller.createModel(brandId, Map.of("name", "Galaxy A54"));
        assertEquals(404, res.getStatusCode().value());
        verify(models, never()).save(any(DeviceModel.class));
    }
}
