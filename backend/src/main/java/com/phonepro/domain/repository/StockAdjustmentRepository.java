package com.phonepro.domain.repository;

import com.phonepro.domain.model.StockAdjustment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface StockAdjustmentRepository extends JpaRepository<StockAdjustment, UUID> {

    Page<StockAdjustment> findByStore_IdOrderByCreatedAtDesc(UUID storeId, Pageable pageable);

    Page<StockAdjustment> findByProduct_IdOrderByCreatedAtDesc(UUID productId, Pageable pageable);
}
