package com.phonepro.domain.repository;

import com.phonepro.domain.model.Customer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface CustomerRepository extends JpaRepository<Customer, UUID> {

    Page<Customer> findByStore_Id(UUID storeId, Pageable pageable);

    Optional<Customer> findByStore_IdAndCustomerCode(UUID storeId, String customerCode);

    Optional<Customer> findByStore_IdAndPhone(UUID storeId, String phone);

    @Query("SELECT c FROM Customer c WHERE c.store.id = :storeId AND " +
           "(LOWER(c.fullName) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           " c.phone LIKE CONCAT('%', :query, '%') OR " +
           " LOWER(c.customerCode) LIKE LOWER(CONCAT('%', :query, '%')))")
    Page<Customer> searchCustomers(@Param("storeId") UUID storeId, @Param("query") String query, Pageable pageable);
}
