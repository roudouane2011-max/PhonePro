package com.phonepro.domain.repository;

import com.phonepro.domain.model.InstallmentContract;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InstallmentContractRepository extends JpaRepository<InstallmentContract, UUID> {
    List<InstallmentContract> findByStoreIdOrderByCreatedAtDesc(UUID storeId);
    List<InstallmentContract> findByStoreIdAndStatusOrderByCreatedAtDesc(UUID storeId, String status);
    List<InstallmentContract> findByCustomerIdOrderByCreatedAtDesc(UUID customerId);
    Optional<InstallmentContract> findByContractNumber(String contractNumber);
}
