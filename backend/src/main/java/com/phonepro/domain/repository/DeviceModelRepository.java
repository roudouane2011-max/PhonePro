package com.phonepro.domain.repository;

import com.phonepro.domain.model.DeviceModel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface DeviceModelRepository extends JpaRepository<DeviceModel, UUID> {
    List<DeviceModel> findByBrand_IdOrderByModelNameAsc(UUID brandId);
    Optional<DeviceModel> findByBrand_IdAndModelNameIgnoreCase(UUID brandId, String modelName);
}
