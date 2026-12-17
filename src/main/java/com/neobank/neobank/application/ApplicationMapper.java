package com.neobank.neobank.application;

import com.neobank.neobank.application.dto.AdminApplicationResponse;
import com.neobank.neobank.application.dto.ApplicationResponse;
import com.neobank.neobank.application.dto.CreditCardApplicationDetails;
import com.neobank.neobank.application.dto.CreditLimitIncreaseDetails;
import com.neobank.neobank.application.dto.LoanApplicationDetails;
import lombok.experimental.UtilityClass;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;

@UtilityClass
public class ApplicationMapper {

    public static ApplicationResponse toResponse(Application application, Instant now) {
        LoanApplicationDetails loan = application instanceof LoanApplication loanApplication
                ? new LoanApplicationDetails(
                        loanApplication.getDisbursementAccount().getCurrency(),
                        loanApplication.getPrincipal(),
                        loanApplication.getTermMonths(),
                        loanApplication.getAnnualInterestRate(),
                        loanApplication.getDisbursementAccount().getAccountNumber(),
                        loanApplication.getRepaymentAccount().getAccountNumber(),
                        loanApplication.getLoan() == null ? null : loanApplication.getLoan().getLoanReference()
                )
                : null;

        CreditCardApplicationDetails creditCard = application instanceof CreditCardApplication creditCardApplication
                ? new CreditCardApplicationDetails(
                        creditCardApplication.getCurrency(),
                        creditCardApplication.getAnnualInterestRate(),
                        creditCardApplication.getCreditCard() == null ? null : creditCardApplication.getCreditCard().getCardReference()
                )
                : null;

        CreditLimitIncreaseDetails creditLimitIncrease = application instanceof CreditLimitIncrease increase
                ? new CreditLimitIncreaseDetails(
                        increase.getCreditAccount().getAccountNumber(),
                        increase.getCreditAccount().getCurrency(),
                        increase.getRequestedCreditLimit(),
                        increase.getApprovedCreditLimit()
                )
                : null;

        return new ApplicationResponse(
                application.getApplicationReference(),
                application.getKind(),
                application.getStatus(now),
                application.getSubmittedAt(),
                application.getExpiresAt(),
                application.getDecidedAt(),
                application.getDeclineReason(),
                loan,
                creditCard,
                creditLimitIncrease
        );
    }

    public static AdminApplicationResponse toAdminResponse(Application application, Instant now, @Nullable BigDecimal suggestedCreditLimit) {
        return new AdminApplicationResponse(
                toResponse(application, now),
                application.getCustomer().getCustomerReference(),
                application.getDecidedBy() == null ? null : application.getDecidedBy().getEmail(),
                application.getStatus(now) == ApplicationStatus.DECLINED ? application.isDeclinedAutomatically() : null,
                suggestedCreditLimit
        );
    }
}
