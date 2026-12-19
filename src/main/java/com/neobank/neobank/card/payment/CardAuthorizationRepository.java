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
            left join a.purchaseTransaction p
            where (:status is null or a.status = :status)
              and (
                    :purchaseRefunded is null
                 or (:purchaseRefunded = true and p.status = com.neobank.neobank.transaction.TransactionStatus.REFUNDED)
                 or (:purchaseRefunded = false and (p is null or p.status <> com.neobank.neobank.transaction.TransactionStatus.REFUNDED))
              )
              and (
                    (:outgoing = true and a.card.id in :cardIds)
                 or (:incoming = true and a.merchantLedgerAccount.id in :ledgerIds)
              )
            """)
    Page<CardAuthorization> findVisibleTo(
            @Param("cardIds") Collection<Long> cardIds,
            @Param("ledgerIds") Collection<Long> ledgerIds,
            @Param("outgoing") boolean outgoing,
            @Param("incoming") boolean incoming,
            @Param("status") CardAuthorizationStatus status,
            @Param("purchaseRefunded") Boolean purchaseRefunded,
            Pageable pageable
    );

    @EntityGraph(attributePaths = {"card", "fxInfo", "purchaseTransaction"})
    @Query("""
            select a
            from CardAuthorization a
            where a.reference = :reference
              and (
                    exists (select 1 from DebitCard d where d.id = a.card.id and d.fundingAccount.customer.email = :email)
                 or exists (select 1 from CreditCard c where c.id = a.card.id and c.creditAccount.customer.email = :email)
                 or exists (select 1 from Account acc where acc.ledgerAccount = a.merchantLedgerAccount and acc.customer.email = :email)
              )
            """)
    Optional<CardAuthorization> findVisibleByReference(
            @Param("reference") String reference,
            @Param("email") String customerEmail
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
