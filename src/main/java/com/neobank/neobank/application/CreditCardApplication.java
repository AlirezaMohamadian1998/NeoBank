package com.neobank.neobank.application;

import com.neobank.neobank.admin.Admin;
import com.neobank.neobank.card.credit.CreditCard;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.shared.money.CurrencyCode;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;

@Entity
@Getter
@Table(name = "credit_card_applications")
@DiscriminatorValue("CREDIT_CARD")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CreditCardApplication extends Application {

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    // The rate when applying, which the Credit Account gets on Approval
    @Column(nullable = false, updatable = false, precision = 6, scale = 4)
    private BigDecimal annualInterestRate;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "credit_card_id", unique = true)
    private CreditCard creditCard;

    private CreditCardApplication(
            String applicationReference,
            Customer customer,
            CurrencyCode currency,
            BigDecimal annualInterestRate,
            Instant submittedAt,
            Duration validity
    ) {
        super(applicationReference, customer, submittedAt, validity);
        this.currency = currency;
        this.annualInterestRate = annualInterestRate;
    }

    public static CreditCardApplication createNew(
            String applicationReference,
            Customer customer,
            CurrencyCode currency,
            BigDecimal annualInterestRate,
            Instant submittedAt,
            Duration validity
    ) {
        if(currency == null) {
            throw new IllegalArgumentException("Currency cannot be null");
        }

        if(annualInterestRate == null
                || annualInterestRate.signum() < 0
                || annualInterestRate.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("Annual interest rate must be at least 0 and less than 1");
        }

        return new CreditCardApplication(
                applicationReference,
                customer,
                currency,
                annualInterestRate.setScale(4, RoundingMode.UNNECESSARY),
                submittedAt,
                validity
        );
    }

    @Override
    public ApplicationKind getKind() {
        return ApplicationKind.CREDIT_CARD;
    }

    public void approve(Admin admin, CreditCard creditCard, Instant now) {
        if(creditCard == null) {
            throw new IllegalArgumentException("Credit card cannot be null");
        }

        markApproved(admin, now);
        this.creditCard = creditCard;
    }
}
