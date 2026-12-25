package com.phonepro.domain.repository;

import com.phonepro.domain.model.StockPhone;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import java.time.Instant;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface StockPhoneRepository extends JpaRepository<StockPhone, UUID> {

    @Modifying(flushAutomatically = true)
    @Query("UPDATE StockPhone s SET s.status = 'SOLD', s.soldAt = :soldAt WHERE s.id = :id AND s.store.id = :storeId AND s.product.id = :productId AND s.status = 'IN_STOCK' AND s.deletedAt IS NULL")
    int claimForSale(@Param("id") UUID id, @Param("storeId") UUID storeId, @Param("productId") UUID productId, @Param("soldAt") Instant soldAt);

    Optional<StockPhone> findByImei1(String imei1);

    boolean existsByImei1AndStatusAndDeletedAtIsNull(String imei1, String status);

    @Query("SELECT s FROM StockPhone s WHERE s.imei1 = :imei OR s.imei2 = :imei")
    Optional<StockPhone> findByImei(@Param("imei") String imei);

    Page<StockPhone> findByStore_IdAndStatus(UUID storeId, String status, Pageable pageable);

    @Query("SELECT s FROM StockPhone s WHERE s.store.id = :storeId AND " +
           "(LOWER(s.imei1) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           " LOWER(s.imei2) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           " LOWER(s.product.name) LIKE LOWER(CONCAT('%', :query, '%')))")
    Page<StockPhone> searchPhones(@Param("storeId") UUID storeId, @Param("query") String query, Pageable pageable);
}
