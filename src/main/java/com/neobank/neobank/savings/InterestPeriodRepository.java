package com.neobank.neobank.savings;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.transaction.BankTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface InterestPeriodRepository extends JpaRepository<InterestPeriod, Long> {

    Optional<InterestPeriod> findFirstByAccountOrderByPeriodStartDesc(Account account);

    Optional<InterestPeriod> findByTransaction(BankTransaction transaction);

    // payment days stop at the 28th, so a period ending a month ago or earlier means the next one is due;
    // accounts not paid yet are always picked and the service checks their first payment day
    @Query("""
            select a.id from Account a
            where a.accountType = com.neobank.neobank.account.AccountType.SAVINGS
              and a.ledgerAccount.status <> com.neobank.neobank.ledger.LedgerAccountStatus.CLOSED
              and not exists (
                  select p.id from InterestPeriod p
                  where p.account = a and p.periodEnd > :aMonthAgo
              )
            """)
    List<Long> findIdsOfSavingsAccountsWithInterestDue(@Param("aMonthAgo") LocalDate aMonthAgo);
}
