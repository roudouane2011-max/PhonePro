package com.phonepro.domain.repository;

import com.phonepro.domain.model.UsedPhonePurchase;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface UsedPhonePurchaseRepository extends JpaRepository<UsedPhonePurchase, UUID> {
    Optional<UsedPhonePurchase> findByPurchaseNumber(String purchaseNumber);
    Optional<UsedPhonePurchase> findByImei1(String imei1);
    Page<UsedPhonePurchase> findByStore_Id(UUID storeId, Pageable pageable);
}
