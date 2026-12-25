package com.phonepro.domain.repository;

import com.phonepro.domain.model.InstallmentSchedule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface InstallmentScheduleRepository extends JpaRepository<InstallmentSchedule, UUID> {
    List<InstallmentSchedule> findByContractIdOrderByInstallmentNoAsc(UUID contractId);
}
