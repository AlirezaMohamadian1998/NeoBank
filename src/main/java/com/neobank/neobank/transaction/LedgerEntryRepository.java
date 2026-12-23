package com.neobank.neobank.transaction;

import com.neobank.neobank.admin.dto.InternalAccountEntryResponse;
import com.neobank.neobank.admin.dto.LedgerEntryResponse;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.internalaccount.InternalPostingTotal;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.reconciliation.UnappliedInternalEntries;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.history.TransferParty;
import jakarta.persistence.QueryHint;
import org.hibernate.jpa.HibernateHints;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long>, JpaSpecificationExecutor<LedgerEntry> {

    // Used by the projection; without a flush before it, a batch of events updates the balance once instead of once per event
    @EntityGraph(attributePaths = "ledgerAccount")
    @QueryHints(@QueryHint(name = HibernateHints.HINT_FLUSH_MODE, value = "COMMIT"))
    Optional<LedgerEntry> findByReference(String reference);

    @EntityGraph(attributePaths = "bankTransaction")
    Page<LedgerEntry> findAll(Specification<LedgerEntry> spec, Pageable pageable);

    @Query("""
            select new com.neobank.neobank.transaction.history.TransferParty(e.bankTransaction.id, e.direction, a.customer.fullName)
            from LedgerEntry e, Account a
            where a.ledgerAccount = e.ledgerAccount
              and e.bankTransaction.id in :transactionIds
            """)
    List<TransferParty> findTransferParties(@Param("transactionIds") Collection<Long> transactionIds);

    // Each leg's account is a customer's account, a customer's credit account or one of the bank's own, so at most one join matches
    @Query("""
            select new com.neobank.neobank.admin.dto.LedgerEntryResponse(
                e.reference,
                coalesce(a.accountNumber, ca.accountNumber),
                coalesce(accountOwner.customerReference, creditAccountOwner.customerReference),
                ia.purpose,
                e.direction,
                e.amount,
                e.currency,
                e.balanceAfter
            )
            from LedgerEntry e
            left join Account a on a.ledgerAccount = e.ledgerAccount
            left join a.customer accountOwner
            left join CreditAccount ca on ca.ledgerAccount = e.ledgerAccount
            left join ca.customer creditAccountOwner
            left join InternalAccount ia on ia.ledgerAccount = e.ledgerAccount
            where e.bankTransaction = :bankTransaction
            order by e.id
            """)
    List<LedgerEntryResponse> findWithOwnersByBankTransaction(@Param("bankTransaction") BankTransaction bankTransaction);

    @Query("""
            select new com.neobank.neobank.admin.dto.InternalAccountEntryResponse(
                e.reference, e.bankTransaction.reference, e.bankTransaction.transactionType, e.direction, e.amount, e.createdAt
            )
            from LedgerEntry e, InternalAccount ia
            where ia.ledgerAccount = e.ledgerAccount
              and ia.purpose = :purpose
              and ia.currency = :currency
            """)
    Page<InternalAccountEntryResponse> findInternalAccountEntries(
            @Param("purpose") InternalAccountPurpose purpose,
            @Param("currency") CurrencyCode currency,
            Pageable pageable
    );

    @Query("""
            select new com.neobank.neobank.internalaccount.InternalPostingTotal(e.currency, ia.purpose, e.direction, sum(e.amount))
            from LedgerEntry e, InternalAccount ia
            where ia.ledgerAccount = e.ledgerAccount
              and e.createdAt >= :from
              and e.createdAt < :to
            group by e.currency, ia.purpose, e.direction
            """)
    List<InternalPostingTotal> sumInternalPostings(@Param("from") Instant from, @Param("to") Instant to);

    @Query("""
            select e from LedgerEntry e
            where e.ledgerAccount = :ledgerAccount
              and e.createdAt >= :from
              and e.createdAt < :to
              and e.bankTransaction.transactionType <> com.neobank.neobank.transaction.TransactionType.CREDIT_CARD_INTEREST
            order by e.createdAt, e.id
            """)
    List<LedgerEntry> findNonInterestEntries(
            @Param("ledgerAccount") LedgerAccount ledgerAccount,
            @Param("from") Instant from,
            @Param("to") Instant to
    );

    @Query("""
            select coalesce(sum(e.amount), 0) from LedgerEntry e
            where e.ledgerAccount = :ledgerAccount
              and e.direction = com.neobank.neobank.transaction.EntryDirection.CREDIT
              and e.createdAt >= :from
              and e.createdAt < :to
            """)
    BigDecimal sumRepaymentsAndRefunds(
            @Param("ledgerAccount") LedgerAccount ledgerAccount,
            @Param("from") Instant from,
            @Param("to") Instant to
    );

    @EntityGraph(attributePaths = "bankTransaction")
    @Query("""
            select e from LedgerEntry e
            where e.ledgerAccount = :ledgerAccount
              and ((e.createdAt >= :from
                    and e.createdAt < :to
                    and e.bankTransaction.transactionType <> com.neobank.neobank.transaction.TransactionType.CREDIT_CARD_INTEREST)
                   or e.bankTransaction.id = :interestTransactionId)
            """)
    Page<LedgerEntry> findStatementLines(
            @Param("ledgerAccount") LedgerAccount ledgerAccount,
            @Param("from") Instant from,
            @Param("to") Instant to,
            @Param("interestTransactionId") Long interestTransactionId,
            Pageable pageable
    );

    Optional<LedgerEntry> findFirstByLedgerAccountAndCreatedAtBeforeOrderByCreatedAtDescIdDesc(LedgerAccount ledgerAccount, Instant before);

    @Query("""
            select e from LedgerEntry e
            where e.ledgerAccount = :ledgerAccount
              and e.createdAt >= :from
              and e.createdAt < :to
            order by e.createdAt, e.id
            """)
    List<LedgerEntry> findEntriesCreatedBetween(
            @Param("ledgerAccount") LedgerAccount ledgerAccount,
            @Param("from") Instant from,
            @Param("to") Instant to
    );

    // Only an Internal Account's entry has no balance after; it counts as applied once the projection has recorded it
    @Query("""
            select new com.neobank.neobank.reconciliation.UnappliedInternalEntries(e.ledgerAccount.ledgerReference, count(e), min(e.createdAt))
            from LedgerEntry e
            where e.balanceAfter is null
              and e.createdAt < :cutoff
              and not exists (select p from ProjectedInternalEntry p where p.ledgerEntryId = e.id)
            group by e.ledgerAccount.ledgerReference
            order by e.ledgerAccount.ledgerReference
            """)
    List<UnappliedInternalEntries> findUnappliedInternalEntriesCreatedBefore(@Param("cutoff") Instant cutoff);
}
