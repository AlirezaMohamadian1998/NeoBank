package com.neobank.neobank.creditaccount.statement;

import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.transaction.BankTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CreditStatementRepository extends JpaRepository<CreditStatement, Long> {

    List<CreditStatement> findTop2ByCreditAccountOrderByStatementDateDesc(CreditAccount creditAccount);

    Optional<CreditStatement> findFirstByCreditAccountOrderByStatementDateDesc(CreditAccount creditAccount);

    Page<CreditStatement> findByCreditAccountOrderByStatementDateDesc(CreditAccount creditAccount, Pageable pageable);

    Optional<CreditStatement> findByInterestTransactionOrLateFeeTransaction(BankTransaction interestTransaction, BankTransaction lateFeeTransaction);

    Optional<CreditStatement> findByStatementReferenceAndCreditAccount(String statementReference, CreditAccount creditAccount);

    List<CreditStatement> findAllByCreditAccount(CreditAccount creditAccount);

    Optional<CreditStatement> findByStatementReferenceAndCreditAccount_Customer_Email(String statementReference, String email);
}
