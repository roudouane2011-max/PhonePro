package com.phonepro.domain.repository;

import com.phonepro.domain.model.ImeiBlacklist;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface ImeiBlacklistRepository extends JpaRepository<ImeiBlacklist, UUID> {
    Optional<ImeiBlacklist> findByImeiAndActiveTrue(String imei);
    boolean existsByImeiAndActiveTrue(String imei);
}
