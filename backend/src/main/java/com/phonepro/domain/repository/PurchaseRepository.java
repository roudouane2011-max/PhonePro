package com.phonepro.domain.repository;

import com.phonepro.domain.model.Purchase;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface PurchaseRepository extends JpaRepository<Purchase, UUID> {

    Optional<Purchase> findByInvoiceNumber(String invoiceNumber);

    Page<Purchase> findByStore_IdOrderByCreatedAtDesc(UUID storeId, Pageable pageable);

    Page<Purchase> findBySupplier_IdOrderByCreatedAtDesc(UUID supplierId, Pageable pageable);

    boolean existsBySupplier_Id(UUID supplierId);
}
