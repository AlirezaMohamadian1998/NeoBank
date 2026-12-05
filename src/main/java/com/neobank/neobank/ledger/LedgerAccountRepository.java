package com.neobank.neobank.ledger;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface LedgerAccountRepository extends JpaRepository<LedgerAccount, Long> {
    Optional<LedgerAccount> findByLedgerReference(String ledgerReference);

    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<LedgerAccount> findForShareById(Long id);
}
