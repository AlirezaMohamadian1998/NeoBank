package com.neobank.neobank.card.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CardAuthorizationRepository extends JpaRepository<CardAuthorization, Long> {

    Optional<CardAuthorization> findByReference(String reference);

    @Query("""
            select a.reference
            from CardAuthorization a
            where a.status = com.neobank.neobank.card.payment.CardAuthorizationStatus.AUTHORIZED
              and a.expiresAt <= :now
            """)
    List<String> findReferencesDueForExpiry(@Param("now") Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<CardAuthorization> findAndLockByReference(String reference);
}
