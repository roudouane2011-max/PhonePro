package com.phonepro.domain.repository;

import com.phonepro.domain.model.FlexyOperator;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface FlexyOperatorRepository extends JpaRepository<FlexyOperator, UUID> {
    List<FlexyOperator> findByStoreId(UUID storeId);
    Optional<FlexyOperator> findByStoreIdAndOperatorCode(UUID storeId, String operatorCode);
}
