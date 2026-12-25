package com.phonepro.controller;

import com.phonepro.domain.model.Product;
import com.phonepro.domain.model.StockAdjustment;
import com.phonepro.dto.CreateProductDto;
import com.phonepro.dto.StockAdjustmentDto;
import com.phonepro.dto.UpdateProductDto;
import com.phonepro.security.AuthPrincipal;
import com.phonepro.service.ProductService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/products")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class ProductController {

    private final ProductService productService;

    // Phase 0 fix 7: store and actor come from the authenticated principal;
    // client-sent values are accepted for compatibility and overwritten.
    @PostMapping
    public ResponseEntity<Product> createProduct(
            @RequestBody CreateProductDto dto,
            @AuthenticationPrincipal AuthPrincipal principal,
            HttpServletRequest request) {
        dto.setStoreId(AuthPrincipal.requireStoreId(principal));
        dto.setUserId(AuthPrincipal.requireUserId(principal));
        return ResponseEntity.ok(productService.createProduct(dto, request.getRemoteAddr()));
    }

    @GetMapping
    public ResponseEntity<Page<Product>> getProducts(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) UUID storeId,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String productType,
            @RequestParam(required = false) UUID categoryId,
            Pageable pageable) {
        return ResponseEntity.ok(productService.getProducts(AuthPrincipal.requireStoreId(principal), query, productType, categoryId, pageable));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Product> getProductById(@PathVariable UUID id) {
        return ResponseEntity.ok(productService.getProductById(id));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Product> updateProduct(
            @PathVariable UUID id,
            @RequestBody UpdateProductDto dto,
            @AuthenticationPrincipal AuthPrincipal principal,
            HttpServletRequest request) {
        dto.setUserId(AuthPrincipal.requireUserId(principal));
        return ResponseEntity.ok(productService.updateProduct(id, dto, request.getRemoteAddr()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteProduct(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID userId,
            @AuthenticationPrincipal AuthPrincipal principal,
            HttpServletRequest request) {
        productService.deleteProduct(id, AuthPrincipal.requireUserId(principal), request.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/adjust-stock")
    public ResponseEntity<StockAdjustment> adjustStock(
            @RequestBody StockAdjustmentDto dto,
            @AuthenticationPrincipal AuthPrincipal principal,
            HttpServletRequest request) {
        dto.setStoreId(AuthPrincipal.requireStoreId(principal));
        dto.setUserId(AuthPrincipal.requireUserId(principal));
        return ResponseEntity.ok(productService.adjustStock(dto, request.getRemoteAddr()));
    }

    @GetMapping("/low-stock")
    public ResponseEntity<List<Product>> getLowStockProducts(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) UUID storeId) {
        return ResponseEntity.ok(productService.getLowStockProducts(AuthPrincipal.requireStoreId(principal)));
    }

    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getInventoryStats(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) UUID storeId) {
        return ResponseEntity.ok(productService.getInventoryStats(AuthPrincipal.requireStoreId(principal)));
    }

    @GetMapping("/barcode/{barcode}")
    public ResponseEntity<Product> getByBarcode(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) UUID storeId,
            @PathVariable String barcode) {
        return productService.findByBarcode(AuthPrincipal.requireStoreId(principal), barcode)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }
}
