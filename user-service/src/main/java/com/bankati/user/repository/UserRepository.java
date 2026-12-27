package com.bankati.user.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.bankati.user.domain.Role;
import com.bankati.user.domain.User;

import jakarta.persistence.LockModeType;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByPhoneNumber(String phoneNumber);

    /** Verrouille la ligne : deux connexions en même temps sur le même compte passent l'une après l'autre. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<User> findWithLockByPhoneNumber(String phoneNumber);

    boolean existsByPhoneNumber(String phoneNumber);

    boolean existsByNationalId(String nationalId);

    boolean existsByRole(Role role);
}
