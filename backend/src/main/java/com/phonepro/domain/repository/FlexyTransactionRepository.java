package com.phonepro.domain.repository;

import com.phonepro.domain.model.FlexyTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface FlexyTransactionRepository extends JpaRepository<FlexyTransaction, UUID> {
    Page<FlexyTransaction> findByStoreIdOrderByCreatedAtDesc(UUID storeId, Pageable pageable);
}
