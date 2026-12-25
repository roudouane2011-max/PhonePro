package com.phonepro.domain.repository;

import com.phonepro.domain.model.RepairTicket;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RepairTicketRepository extends JpaRepository<RepairTicket, UUID> {

    Optional<RepairTicket> findByTicketNumber(String ticketNumber);

    Page<RepairTicket> findByStoreId(UUID storeId, Pageable pageable);

    List<RepairTicket> findByStoreIdAndStatus(UUID storeId, String status);

    @Query("SELECT r FROM RepairTicket r WHERE r.imeiOrSerial = :imeiOrSerial")
    List<RepairTicket> findByImeiOrSerial(@Param("imeiOrSerial") String imeiOrSerial);

    List<RepairTicket> findByCustomerId(UUID customerId);

    List<RepairTicket> findByAssignedTechnicianId(UUID technicianId);

    @Query("SELECT r FROM RepairTicket r WHERE r.storeId = :storeId AND " +
           "(LOWER(r.ticketNumber) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           " LOWER(r.imeiOrSerial) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           " LOWER(r.customer.fullName) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           " r.customer.phone LIKE CONCAT('%', :query, '%'))")
    Page<RepairTicket> searchTickets(@Param("storeId") UUID storeId, @Param("query") String query, Pageable pageable);

    @Query("SELECT COUNT(r) FROM RepairTicket r WHERE r.storeId = :storeId AND r.status = :status")
    long countByStoreIdAndStatus(@Param("storeId") UUID storeId, @Param("status") String status);
}
