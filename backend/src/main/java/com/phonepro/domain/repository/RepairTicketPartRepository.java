package com.phonepro.domain.repository;

import com.phonepro.domain.model.RepairTicketPart;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface RepairTicketPartRepository extends JpaRepository<RepairTicketPart, UUID> {
    List<RepairTicketPart> findByTicketId(UUID ticketId);
}
