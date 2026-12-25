package com.phonepro.domain.repository;

import com.phonepro.domain.model.Sale;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface SaleRepository extends JpaRepository<Sale, UUID> {
    Optional<Sale> findByInvoiceNumber(String invoiceNumber);
    Page<Sale> findByStoreIdOrderByCreatedAtDesc(UUID storeId, Pageable pageable);
}
