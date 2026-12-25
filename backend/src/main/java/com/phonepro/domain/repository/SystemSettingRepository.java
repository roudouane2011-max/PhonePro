package com.phonepro.domain.repository;

import com.phonepro.domain.model.SystemSetting;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SystemSettingRepository extends JpaRepository<SystemSetting, UUID> {
    List<SystemSetting> findByStoreId(UUID storeId);
    Optional<SystemSetting> findByStoreIdAndSettingKey(UUID storeId, String settingKey);
    Optional<SystemSetting> findFirstBySettingKey(String settingKey);
}
