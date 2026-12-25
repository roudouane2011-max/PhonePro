package com.phonepro.controller;

import com.phonepro.domain.model.Purchase;
import com.phonepro.domain.model.Supplier;
import com.phonepro.dto.CreatePurchaseDto;
import com.phonepro.dto.CreateSupplierDto;
import com.phonepro.service.SupplierService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/suppliers")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class SupplierController {

    private final SupplierService supplierService;

    @PostMapping
    public ResponseEntity<Supplier> createSupplier(@RequestBody CreateSupplierDto dto) {
        return ResponseEntity.ok(supplierService.createSupplier(dto));
    }

    @GetMapping
    public ResponseEntity<Page<Supplier>> getSuppliers(
            @RequestParam UUID storeId,
            @RequestParam(required = false) String query,
            Pageable pageable) {
        return ResponseEntity.ok(supplierService.getSuppliers(storeId, query, pageable));
    }

    @GetMapping("/active")
    public ResponseEntity<List<Supplier>> getActiveSuppliers(@RequestParam UUID storeId) {
        return ResponseEntity.ok(supplierService.getActiveSuppliers(storeId));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteSupplier(
            @PathVariable UUID id,
            @RequestParam UUID storeId) {
        supplierService.deleteSupplier(id, storeId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/purchases")
    public ResponseEntity<Purchase> createPurchase(
            @RequestBody CreatePurchaseDto dto,
            HttpServletRequest request) {
        return ResponseEntity.ok(supplierService.createPurchase(dto, request.getRemoteAddr()));
    }

    @GetMapping("/purchases")
    public ResponseEntity<Page<Purchase>> getPurchases(
            @RequestParam UUID storeId,
            Pageable pageable) {
        return ResponseEntity.ok(supplierService.getPurchases(storeId, pageable));
    }
}
