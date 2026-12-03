package com.neobank.neobank.card.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

public interface CardAuthorizationRepository extends JpaRepository<CardAuthorization, Long> {

    Optional<CardAuthorization> findByReference(String reference);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<CardAuthorization> findAndLockByReference(String reference);
}
