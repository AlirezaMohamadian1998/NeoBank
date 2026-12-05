package com.neobank.neobank.card.payment;

import com.neobank.neobank.ledger.LedgerAccount;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CardAuthorizationRepository extends JpaRepository<CardAuthorization, Long> {

    Optional<CardAuthorization> findByReference(String reference);

    boolean existsByMerchantLedgerAccountAndStatusAndExpiresAtAfter(
            LedgerAccount merchantLedgerAccount,
            CardAuthorizationStatus status,
            Instant now
    );

    Optional<CardAuthorization> findByPurchaseTransaction_Id(Long purchaseTransactionId);

    List<CardAuthorization> findAllByPurchaseTransaction_IdIn(Collection<Long> purchaseTransactionIds);

    @EntityGraph(attributePaths = {"card", "fxInfo", "purchaseTransaction"})
    @Query("""
            select a
            from CardAuthorization a
            where (:status is null or a.status = :status)
              and (
                    (:outgoing = true and a.card.id in :cardIds)
                 or (:incoming = true
                        and a.merchantLedgerAccount.id in :ledgerIds
                        and a.card.id not in :cardIds)
              )
            """)
    Page<CardAuthorization> findVisibleTo(
            @Param("cardIds") Collection<Long> cardIds,
            @Param("ledgerIds") Collection<Long> ledgerIds,
            @Param("outgoing") boolean outgoing,
            @Param("incoming") boolean incoming,
            @Param("status") CardAuthorizationStatus status,
            Pageable pageable
    );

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
