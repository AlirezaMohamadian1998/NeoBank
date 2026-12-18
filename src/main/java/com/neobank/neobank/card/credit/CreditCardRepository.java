package com.neobank.neobank.card.credit;

import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.creditaccount.CreditAccount;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface CreditCardRepository extends JpaRepository<CreditCard, Long> {
    @EntityGraph(attributePaths = {"creditAccount", "creditAccount.ledgerAccount"})
    Optional<CreditCard> findByCardReference(String cardReference);

    @EntityGraph(attributePaths = {"creditAccount", "creditAccount.ledgerAccount", "creditAccount.customer"})
    Optional<CreditCard> findByCardReferenceAndCreditAccount_Customer_Email(String cardReference, String email);

    @EntityGraph(attributePaths = {"creditAccount", "creditAccount.ledgerAccount"})
    Page<CreditCard> findAllByCreditAccount_Customer_EmailAndStatusInOrderByCreatedAtDescIdDesc(
            String email,
            Collection<CardStatus> statuses,
            Pageable pageable
    );

    boolean existsByCreditAccountAndStatusNotIn(CreditAccount creditAccount, Collection<CardStatus> statuses);

    List<CreditCard> findAllByCreditAccountOrderByCreatedAtDescIdDesc(CreditAccount creditAccount);

    List<CreditCard> findAllByCreditAccountInOrderByCreatedAtDescIdDesc(Collection<CreditAccount> creditAccounts);
}
