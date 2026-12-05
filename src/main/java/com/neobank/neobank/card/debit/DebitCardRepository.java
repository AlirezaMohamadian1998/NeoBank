package com.neobank.neobank.card.debit;

import com.neobank.neobank.account.Account;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DebitCardRepository extends JpaRepository<DebitCard, Long> {
    Optional<DebitCard> findByCardReference(String cardReference);

    List<DebitCard> findAllByFundingAccount(Account fundingAccount);

    @EntityGraph(attributePaths = {"fundingAccount", "fundingAccount.ledgerAccount", "fundingAccount.customer"})
    Optional<DebitCard> findByCardReferenceAndFundingAccount_Customer_Email(String cardReference, String email);

    @EntityGraph(attributePaths = "fundingAccount")
    Page<DebitCard> findAllByFundingAccount_Customer_EmailOrderByCreatedAtDescIdDesc(String email, Pageable pageable);
}
