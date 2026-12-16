package com.neobank.neobank.internalaccount;

import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface InternalAccountRepository extends JpaRepository<InternalAccount, Long> {

    @EntityGraph(attributePaths = "ledgerAccount")
    Optional<InternalAccount> findByPurposeAndCurrency(InternalAccountPurpose purpose, CurrencyCode currency);

    Optional<InternalAccount> findByLedgerAccount(LedgerAccount ledgerAccount);

    @EntityGraph(attributePaths = "ledgerAccount")
    List<InternalAccount> findAllByOrderByPurposeAscCurrencyAsc();
}
