package com.phonepro.controller;

import com.phonepro.domain.model.Customer;
import com.phonepro.domain.model.Store;
import com.phonepro.domain.repository.CustomerRepository;
import com.phonepro.domain.repository.StoreRepository;
import com.phonepro.security.AuthPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customers")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class CustomerController {

    private final CustomerRepository customerRepository;
    private final StoreRepository storeRepository;

    @GetMapping
    public ResponseEntity<Page<Customer>> searchCustomers(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) UUID storeId,
            @RequestParam(required = false) String query,
            Pageable pageable) {
        // Phase 0 fix 7: always scoped to the caller's store. The client-sent
        // storeId is still accepted for compatibility but never trusted; the
        // blank search used to return findAll() across every store.
        UUID callerStoreId = AuthPrincipal.requireStoreId(principal);
        if (query != null && !query.isBlank()) {
            return ResponseEntity.ok(customerRepository.searchCustomers(callerStoreId, query.trim(), pageable));
        }
        return ResponseEntity.ok(customerRepository.findByStore_Id(callerStoreId, pageable));
    }

    @PostMapping
    public ResponseEntity<Customer> createCustomer(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestBody Map<String, Object> payload) {
        UUID storeId = AuthPrincipal.requireStoreId(principal);
        Store store = storeRepository.findById(storeId)
                .orElseThrow(() -> new IllegalArgumentException("Magasin introuvable: " + storeId));

        String fullName = (String) payload.get("fullName");
        String phone = (String) payload.get("phone");
        String code = "CUST-" + String.format("%04d", (int)(Math.random() * 9000) + 1000);

        Customer c = Customer.builder()
                .store(store)
                .customerCode(code)
                .fullName(fullName)
                .phone(phone)
                .address((String) payload.get("address"))
                .notes((String) payload.get("notes"))
                .build();

        return ResponseEntity.ok(customerRepository.save(c));
    }
}
