package com.phonepro.domain.repository;

import com.phonepro.domain.model.DeviceBrand;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface DeviceBrandRepository extends JpaRepository<DeviceBrand, UUID> {
    Optional<DeviceBrand> findByNameIgnoreCase(String name);
}
