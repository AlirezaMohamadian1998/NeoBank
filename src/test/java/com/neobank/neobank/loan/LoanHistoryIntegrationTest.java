package com.neobank.neobank.loan;

import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.loan.collection.LoanCollectionJob;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.loan.payoff.LoanPayoffService;
import com.neobank.neobank.loan.payoff.dto.LoanPayoffQuoteResponse;
import com.neobank.neobank.loan.payoff.dto.LoanPayoffRequest;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.math.RoundingMode;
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

    @Autowired
    private LoanPayoffService loanPayoffService;

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void payoffShowsAsOneLineWithItsLoanAndNoInstallment() throws Exception {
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
        creditAndSave(accountRepository.findByAccountNumber(account.getAccountNumber()).orElseThrow(), new BigDecimal("1000.00"));

        mutableClock.setInstant(Instant.parse("2026-01-20T10:00:00Z"));
        LoanPayoffQuoteResponse quote = loanPayoffService.quotePayoff(loanReference, customer.getEmail());
        loanPayoffService.payOff(loanReference, new LoanPayoffRequest(quote.quoteId(), null), customer.getEmail(), "2".repeat(32));

        mockMvc.perform(get("/api/transactions")
                        .param("accountNumber", account.getAccountNumber())
                        .with(jwt().jwt(jwt -> jwt.subject(customer.getEmail()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].transactionType").value("LOAN_PAYOFF"))
                .andExpect(jsonPath("$.content[0].direction").value("DEBIT"))
                .andExpect(jsonPath("$.content[0].appliedAmount").value(quote.payoffAmount().doubleValue()))
                .andExpect(jsonPath("$.content[0].loanReference").value(loanReference))
                .andExpect(jsonPath("$.content[0].installmentNumber").doesNotExist());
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

    @Test
    void lateFeeAndPenaltyInterestAreInsideTheSingleRepaymentLine() throws Exception {
        internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.INTEREST_INCOME,
                LedgerAccount.createNew("9d3c8a21d9e64b5fa2c17e9084bd6d34", LedgerAccountType.INCOME, CurrencyCode.TRY)
        ));
        internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.FEE_INCOME,
                LedgerAccount.createNew("5b1e7c42a8f34d0c9e6a2b8d4f7c1e93", LedgerAccountType.INCOME, CurrencyCode.TRY)
        ));

        mutableClock.setInstant(Instant.parse("2026-01-15T10:00:00Z"));
        String loanReference = loanService.applyForLoan(
                new LoanApplicationRequest(new BigDecimal("20000.00"), 6, account.getAccountNumber(), account.getAccountNumber()),
                customer.getEmail(),
                IDEMPOTENCY_KEY
        ).loanReference();

        BigDecimal installmentAmount = transactionTemplate.execute(status ->
                loanRepository.findAll().getFirst().getInstallments().getFirst().getAmount());
        // 6 days late: the 750.00 late fee + 6 days of penalty interest at 44.99% + 5 points.
        BigDecimal penaltyInterest = installmentAmount.multiply(new BigDecimal("0.4999"))
                .multiply(BigDecimal.valueOf(6))
                .divide(BigDecimal.valueOf(365), 2, RoundingMode.HALF_UP);

        mutableClock.setInstant(Instant.parse("2026-02-21T00:30:00Z"));
        loanCollectionJob.collectDueInstallments();

        mockMvc.perform(get("/api/transactions")
                        .param("accountNumber", account.getAccountNumber())
                        .with(jwt().jwt(jwt -> jwt.subject(customer.getEmail()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].transactionType").value("LOAN_REPAYMENT"))
                .andExpect(jsonPath("$.content[0].appliedAmount")
                        .value(installmentAmount.add(new BigDecimal("750.00")).add(penaltyInterest).doubleValue()))
                .andExpect(jsonPath("$.content[0].loanReference").value(loanReference))
                .andExpect(jsonPath("$.content[0].installmentNumber").value(1))
                .andExpect(jsonPath("$.content[1].transactionType").value("LOAN_DISBURSEMENT"));
    }
}
