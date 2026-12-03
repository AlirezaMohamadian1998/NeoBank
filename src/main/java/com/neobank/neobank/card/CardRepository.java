package com.neobank.neobank.card;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CardRepository extends JpaRepository<Card, Long> {
    Optional<Card> findByCardReference(String cardReference);

    @Query("""
            select d.id from DebitCard d where d.fundingAccount.customer.email = :email
            union
            select c.id from CreditCard c where c.creditAccount.customer.email = :email
            """)
    List<Long> findIdsOwnedBy(@Param("email") String customerEmail);

    @Query("""
            select d.id from DebitCard d
            where d.fundingAccount.customer.email = :email
              and d.fundingAccount.accountNumber = :accountNumber
            union
            select c.id from CreditCard c
            where c.creditAccount.customer.email = :email
              and c.creditAccount.accountNumber = :accountNumber
            """)
    List<Long> findIdsOwnedByAccount(
            @Param("email") String customerEmail,
            @Param("accountNumber") String accountNumber
    );
}
