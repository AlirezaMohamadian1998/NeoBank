package com.neobank.neobank.customer;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CustomerRepository extends JpaRepository<Customer, Long> {

    boolean existsByEmail(String email);

    Optional<Customer> findByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Customer> findAndLockByEmail(String email);

    // Not mapped on Customer, so saving a Customer can never write back a version read before this bump
    @Query(value = "SELECT password_version FROM customers WHERE email = :email", nativeQuery = true)
    Optional<Long> findPasswordVersionByEmail(@Param("email") String email);

    // One atomic UPDATE, so two changes at once both count
    @Modifying
    @Query(value = "UPDATE customers SET password_version = password_version + 1 WHERE email = :email", nativeQuery = true)
    void incrementPasswordVersion(@Param("email") String email);
}
