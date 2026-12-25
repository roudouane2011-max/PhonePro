package com.phonepro.domain.repository;

import com.phonepro.domain.model.Supplier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface SupplierRepository extends JpaRepository<Supplier, UUID> {

    List<Supplier> findByStore_IdAndActiveTrueOrderByNameAsc(UUID storeId);

    Page<Supplier> findByStore_Id(UUID storeId, Pageable pageable);

    Page<Supplier> findByStore_IdAndActiveTrue(UUID storeId, Pageable pageable);

    @Query("SELECT s FROM Supplier s WHERE s.store.id = :storeId AND s.active = true AND " +
           "(LOWER(s.name) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           " LOWER(s.companyName) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           " s.phone LIKE CONCAT('%', :query, '%'))")
    Page<Supplier> searchSuppliers(@Param("storeId") UUID storeId, @Param("query") String query, Pageable pageable);

    @Query("SELECT COALESCE(SUM(s.balanceDue), 0) FROM Supplier s WHERE s.store.id = :storeId")
    java.math.BigDecimal totalSupplierDebts(@Param("storeId") UUID storeId);
}
