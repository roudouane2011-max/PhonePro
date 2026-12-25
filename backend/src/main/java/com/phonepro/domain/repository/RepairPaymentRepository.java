package com.phonepro.domain.repository;

import com.phonepro.domain.model.RepairPayment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RepairPaymentRepository extends JpaRepository<RepairPayment, UUID> {
    List<RepairPayment> findByTicketId(UUID ticketId);
    Optional<RepairPayment> findByReceiptNumber(String receiptNumber);
}
