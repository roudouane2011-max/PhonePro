package com.phonepro.controller;

import com.phonepro.domain.model.DeviceBrand;
import com.phonepro.domain.model.DeviceModel;
import com.phonepro.domain.model.Product;
import com.phonepro.domain.model.StockPhone;
import com.phonepro.domain.repository.DeviceBrandRepository;
import com.phonepro.domain.repository.DeviceModelRepository;
import com.phonepro.domain.repository.ProductRepository;
import com.phonepro.domain.repository.StockPhoneRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/catalog")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class CatalogController {

    private final DeviceBrandRepository brandRepository;
    private final DeviceModelRepository modelRepository;
    private final ProductRepository productRepository;
    private final StockPhoneRepository stockPhoneRepository;

    @GetMapping("/brands")
    public ResponseEntity<List<DeviceBrand>> getAllBrands() {
        return ResponseEntity.ok(brandRepository.findAll());
    }

    @PostMapping("/brands")
    public ResponseEntity<DeviceBrand> createBrand(@RequestBody java.util.Map<String, String> body) {
        String name = body.get("name");
        if (name == null || name.trim().isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        String cleanName = name.trim();
        DeviceBrand brand = brandRepository.findByNameIgnoreCase(cleanName)
                .orElseGet(() -> brandRepository.save(DeviceBrand.builder().name(cleanName).build()));
        return ResponseEntity.ok(brand);
    }

    @GetMapping("/brands/{brandId}/models")
    public ResponseEntity<List<DeviceModel>> getModelsByBrand(@PathVariable UUID brandId) {
        return ResponseEntity.ok(modelRepository.findByBrand_IdOrderByModelNameAsc(brandId));
    }

    @PostMapping("/brands/{brandId}/models")
    public ResponseEntity<DeviceModel> createModel(@PathVariable UUID brandId,
                                                   @RequestBody java.util.Map<String, String> body) {
        String name = body != null ? body.get("name") : null;
        if (name == null || name.trim().isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        DeviceBrand brand = brandRepository.findById(brandId).orElse(null);
        if (brand == null) {
            return ResponseEntity.notFound().build();
        }
        String cleanName = name.trim();
        DeviceModel model = modelRepository.findByBrand_IdAndModelNameIgnoreCase(brandId, cleanName)
                .orElseGet(() -> modelRepository.save(DeviceModel.builder()
                        .brand(brand)
                        .modelName(cleanName)
                        .build()));
        return ResponseEntity.ok(model);
    }

    @GetMapping("/products")
    public ResponseEntity<Page<Product>> getProducts(
            @RequestParam UUID storeId,
            @RequestParam(required = false) String query,
            Pageable pageable) {
        if (query != null && !query.isBlank()) {
            return ResponseEntity.ok(productRepository.searchProducts(storeId, query.trim(), pageable));
        }
        return ResponseEntity.ok(productRepository.findAll(pageable));
    }

    @GetMapping("/spare-parts")
    public ResponseEntity<List<Product>> getSpareParts(@RequestParam UUID storeId) {
        return ResponseEntity.ok(productRepository.findByStore_IdAndCategory_Code(storeId, "SPARE_PARTS"));
    }

    @GetMapping("/stock-phones")
    public ResponseEntity<Page<StockPhone>> getStockPhones(
            @RequestParam UUID storeId,
            @RequestParam(required = false) String query,
            Pageable pageable) {
        if (query != null && !query.isBlank()) {
            return ResponseEntity.ok(stockPhoneRepository.searchPhones(storeId, query.trim(), pageable));
        }
        return ResponseEntity.ok(stockPhoneRepository.findByStore_IdAndStatus(storeId, "IN_STOCK", pageable));
    }
}
