package com.neobank.neobank.application;

import com.neobank.neobank.admin.Admin;
import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.shared.money.Money;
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
@Table(name = "credit_limit_increases")
@DiscriminatorValue("CREDIT_LIMIT_INCREASE")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CreditLimitIncrease extends Application {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "credit_account_id", nullable = false, updatable = false)
    private CreditAccount creditAccount;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal requestedCreditLimit;

    @Column(precision = 19, scale = 2)
    private BigDecimal approvedCreditLimit;

    private CreditLimitIncrease(
            String applicationReference,
            CreditAccount creditAccount,
            BigDecimal requestedCreditLimit,
            Instant submittedAt,
            Duration validity
    ) {
        super(applicationReference, creditAccount.getCustomer(), submittedAt, validity);
        this.creditAccount = creditAccount;
        this.requestedCreditLimit = requestedCreditLimit;
    }

    public static CreditLimitIncrease createNew(
            String applicationReference,
            CreditAccount creditAccount,
            BigDecimal requestedCreditLimit,
            Instant submittedAt,
            Duration validity
    ) {
        if(creditAccount == null) {
            throw new IllegalArgumentException("Credit account cannot be null");
        }

        if(requestedCreditLimit == null || requestedCreditLimit.signum() <= 0) {
            throw new IllegalArgumentException("Requested credit limit must be greater than zero");
        }

        if(Money.hasFractionalCents(requestedCreditLimit)) {
            throw new IllegalArgumentException("Requested credit limit must not have more than 2 decimal places");
        }

        return new CreditLimitIncrease(
                applicationReference,
                creditAccount,
                requestedCreditLimit.setScale(2, RoundingMode.UNNECESSARY),
                submittedAt,
                validity
        );
    }

    @Override
    public ApplicationKind getKind() {
        return ApplicationKind.CREDIT_LIMIT_INCREASE;
    }

    public void approve(Admin admin, BigDecimal approvedCreditLimit, Instant now) {
        if(approvedCreditLimit == null) {
            throw new IllegalArgumentException("Approved credit limit cannot be null");
        }

        markApproved(admin, now);
        this.approvedCreditLimit = approvedCreditLimit.setScale(2, RoundingMode.UNNECESSARY);
    }
}
