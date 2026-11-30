package com.neobank.neobank.loan;

import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.time.Instant;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class LoanHistoryIntegrationTest extends TransactionApiIntegrationTestSupport {

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private LoanService loanService;

    @Autowired
    private LoanCollectionJob loanCollectionJob;

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void accountHistoryShowsWhichLoanAndInstallmentEachLineBelongsTo() throws Exception {
        internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.INTEREST_INCOME,
                LedgerAccount.createNew("9d3c8a21d9e64b5fa2c17e9084bd6d34", LedgerAccountType.INCOME, CurrencyCode.TRY)
        ));

        mutableClock.setInstant(Instant.parse("2026-01-15T10:00:00Z"));
        String loanReference = loanService.applyForLoan(
                new LoanApplicationRequest(new BigDecimal("20000.00"), 6, account.getAccountNumber(), account.getAccountNumber()),
                customer.getEmail(),
                IDEMPOTENCY_KEY
        ).loanReference();

        mutableClock.setInstant(Instant.parse("2026-02-15T00:30:00Z"));
        loanCollectionJob.collectDueInstallments();

        mockMvc.perform(get("/api/transactions")
                        .param("accountNumber", account.getAccountNumber())
                        .with(jwt().jwt(jwt -> jwt.subject(customer.getEmail()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].transactionType").value("LOAN_REPAYMENT"))
                .andExpect(jsonPath("$.content[0].direction").value("DEBIT"))
                .andExpect(jsonPath("$.content[0].loanReference").value(loanReference))
                .andExpect(jsonPath("$.content[0].installmentNumber").value(1))
                .andExpect(jsonPath("$.content[1].transactionType").value("LOAN_DISBURSEMENT"))
                .andExpect(jsonPath("$.content[1].direction").value("CREDIT"))
                .andExpect(jsonPath("$.content[1].appliedAmount").value(20000.00))
                .andExpect(jsonPath("$.content[1].loanReference").value(loanReference))
                .andExpect(jsonPath("$.content[1].installmentNumber").doesNotExist());
    }
}
