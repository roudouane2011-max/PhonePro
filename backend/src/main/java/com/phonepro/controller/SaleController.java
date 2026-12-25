package com.phonepro.controller;

import com.phonepro.domain.model.Sale;
import com.phonepro.dto.CreateSaleDto;
import com.phonepro.service.SaleService;
import jakarta.servlet.http.HttpServletRequest;
import com.phonepro.security.AuthPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/sales")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class SaleController {

    private final SaleService saleService;

    @PostMapping
    public ResponseEntity<Sale> createSale(
            @RequestBody CreateSaleDto dto,
            @AuthenticationPrincipal AuthPrincipal principal, HttpServletRequest request) {
        return ResponseEntity.ok(saleService.createSale(dto, principal, request.getRemoteAddr()));
    }

    @GetMapping
    public ResponseEntity<Page<Sale>> getSales(
            @RequestParam UUID storeId, @AuthenticationPrincipal AuthPrincipal principal,
            Pageable pageable) {
        return ResponseEntity.ok(saleService.getSales(storeId, principal, pageable));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Sale> getSaleById(@PathVariable UUID id, @AuthenticationPrincipal AuthPrincipal principal) {
        return ResponseEntity.ok(saleService.getSaleById(id, principal));
    }
}
