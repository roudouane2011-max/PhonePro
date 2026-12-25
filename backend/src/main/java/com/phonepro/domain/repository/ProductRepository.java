package com.phonepro.domain.repository;

import com.phonepro.domain.model.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ProductRepository extends JpaRepository<Product, UUID> {

    @Modifying(flushAutomatically = true)
    @Query(value = "UPDATE products SET current_stock = current_stock - :qty WHERE id = :id AND store_id = :storeId AND active = 1 AND deleted_at IS NULL AND current_stock >= :qty", nativeQuery = true)
    int decrementAvailable(@Param("id") String id, @Param("storeId") String storeId, @Param("qty") int qty);

    @Modifying(flushAutomatically = true)
    @Query(value = "UPDATE products SET current_stock = current_stock + :qty WHERE id = :id AND store_id = :storeId AND deleted_at IS NULL", nativeQuery = true)
    int incrementAvailable(@Param("id") String id, @Param("storeId") String storeId, @Param("qty") int qty);

    Optional<Product> findByStore_IdAndBarcode(UUID storeId, String barcode);

    Optional<Product> findByStore_IdAndSku(UUID storeId, String sku);

    List<Product> findByStore_IdAndCategory_Code(UUID storeId, String categoryCode);

    Page<Product> findByStore_Id(UUID storeId, Pageable pageable);

    Page<Product> findByStore_IdAndProductType(UUID storeId, String productType, Pageable pageable);

    Page<Product> findByStore_IdAndCategory_Id(UUID storeId, UUID categoryId, Pageable pageable);

    @Query("SELECT p FROM Product p WHERE p.store.id = :storeId AND " +
           "(LOWER(p.name) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           " LOWER(p.barcode) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           " LOWER(p.sku) LIKE LOWER(CONCAT('%', :query, '%')))")
    Page<Product> searchProducts(@Param("storeId") UUID storeId, @Param("query") String query, Pageable pageable);

    @Query("SELECT p FROM Product p WHERE p.store.id = :storeId AND p.currentStock <= p.minStockAlert")
    List<Product> findLowStockProducts(@Param("storeId") UUID storeId);

    long countByStore_Id(UUID storeId);

    @Query("SELECT COUNT(p) FROM Product p WHERE p.store.id = :storeId AND p.currentStock <= p.minStockAlert")
    long countLowStock(@Param("storeId") UUID storeId);

    @Query("SELECT COALESCE(SUM(p.costPrice * p.currentStock), 0) FROM Product p WHERE p.store.id = :storeId")
    java.math.BigDecimal calculateInventoryCostValue(@Param("storeId") UUID storeId);

    @Query("SELECT COALESCE(SUM(p.retailPrice * p.currentStock), 0) FROM Product p WHERE p.store.id = :storeId")
    java.math.BigDecimal calculateInventoryRetailValue(@Param("storeId") UUID storeId);
}
