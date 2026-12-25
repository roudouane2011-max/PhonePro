package com.phonepro.domain.repository;

import com.phonepro.domain.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByStore_IdAndUsername(UUID storeId, String username);
    Optional<User> findByUsername(String username);
    Optional<User> findByPhone(String phone);
    Optional<User> findByEmail(String email);
    Optional<User> findByEmailIgnoreCase(String email);
    List<User> findByStore_IdAndTechnicianTrue(UUID storeId);
    List<User> findByStore_Id(UUID storeId);
}
