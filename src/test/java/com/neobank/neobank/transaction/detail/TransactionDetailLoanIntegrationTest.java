package com.neobank.neobank.transaction.detail;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.loan.LoanService;
import com.neobank.neobank.loan.collection.LoanCollectionJob;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.loan.payoff.dto.LoanPayoffRequest;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.function.Function;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class TransactionDetailLoanIntegrationTest extends TransactionApiIntegrationTestSupport {

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private LoanService loanService;

    @Autowired
    private LoanCollectionJob loanCollectionJob;

    private Account usdAccount;

    private String loanReference;

    @BeforeEach
    void applyForALoan() {
        internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.INTEREST_INCOME,
                LedgerAccount.createNew("9d3c8a21d9e64b5fa2c17e9084bd6d34", LedgerAccountType.INCOME, CurrencyCode.USD, BigDecimal.ZERO, null)
        ));
        internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.FEE_INCOME,
                LedgerAccount.createNew("5b1e7c42a8f34d0c9e6a2b8d4f7c1e93", LedgerAccountType.INCOME, CurrencyCode.USD, BigDecimal.ZERO, null)
        ));

        usdAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.USD));

        today("2026-01-15T10:00:00Z");

        // 10,000 USD over 12 months at 9.99%: installments of 879.11, the first due 2026-02-15.
        loanReference = loanService.applyForLoan(
                new LoanApplicationRequest(new BigDecimal("10000.00"), 12, usdAccount.getAccountNumber(), usdAccount.getAccountNumber()),
                customer.getEmail(),
                "9".repeat(32)
        ).loanReference();
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void disbursementShowsTheLoanReference() throws Exception {
        getTransaction(loanTransactionReference(Loan::getDisbursementTransaction))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionType").value("LOAN_DISBURSEMENT"))
                .andExpect(jsonPath("$.loanReference").value(loanReference))
                .andExpect(jsonPath("$.entries.length()").value(1))
                .andExpect(jsonPath("$.entries[0].accountNumber").value(usdAccount.getAccountNumber()))
                .andExpect(jsonPath("$.entries[0].direction").value("CREDIT"));
    }

    @Test
    void lateCollectionShowsTheInstallmentWithItsLateFeeAndPenaltyInterest() throws Exception {
        today("2026-02-25T10:00:00Z");
        creditAndSave(accountRepository.findByAccountNumber(usdAccount.getAccountNumber()).orElseThrow(), new BigDecimal("1000.00"));
        loanCollectionJob.collectDueInstallments();

        getTransaction(firstInstallmentTransactionReference(LoanInstallment::getRepaymentTransaction))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionType").value("LOAN_REPAYMENT"))
                .andExpect(jsonPath("$.requestedAmount").value(907.72))
                .andExpect(jsonPath("$.loanReference").value(loanReference))
                .andExpect(jsonPath("$.installment.installmentNumber").value(1))
                .andExpect(jsonPath("$.installment.dueDate").value("2026-02-15"))
                .andExpect(jsonPath("$.installment.principalAmount").value(795.86))
                .andExpect(jsonPath("$.installment.interestAmount").value(83.25))
                .andExpect(jsonPath("$.installment.amount").value(879.11))
                .andExpect(jsonPath("$.installment.lateFee").value(25.00))
                .andExpect(jsonPath("$.installment.penaltyInterest").value(3.61))
                .andExpect(jsonPath("$.installment.status").value("PAID"))
                .andExpect(jsonPath("$.entries.length()").value(1))
                .andExpect(jsonPath("$.entries[0].accountNumber").value(usdAccount.getAccountNumber()))
                .andExpect(jsonPath("$.entries[0].direction").value("DEBIT"));
    }

    @Test
    void lateFeeChargeInsideTheBankIsNotFound() throws Exception {
        today("2026-02-25T10:00:00Z");
        creditAndSave(accountRepository.findByAccountNumber(usdAccount.getAccountNumber()).orElseThrow(), new BigDecimal("1000.00"));
        loanCollectionJob.collectDueInstallments();

        getTransaction(firstInstallmentTransactionReference(LoanInstallment::getLateFeeTransaction))
                .andExpect(status().isNotFound());
    }

    @Test
    void payoffBreakdownAddsUpToThePayoffAmount() throws Exception {
        today("2026-02-25T10:00:00Z");
        creditAndSave(accountRepository.findByAccountNumber(usdAccount.getAccountNumber()).orElseThrow(), new BigDecimal("1000.00"));
        payOff();

        // 10000.00 principal + (83.25 + 76.62) interest + 25.00 late fee + 3.61 penalty interest = 10188.48
        getTransaction(loanTransactionReference(Loan::getPayoffTransaction))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionType").value("LOAN_PAYOFF"))
                .andExpect(jsonPath("$.requestedAmount").value(10188.48))
                .andExpect(jsonPath("$.loanReference").value(loanReference))
                .andExpect(jsonPath("$.principal").value(10000.00))
                .andExpect(jsonPath("$.interest").value(159.87))
                .andExpect(jsonPath("$.lateFee").value(25.00))
                .andExpect(jsonPath("$.penaltyInterest").value(3.61))
                .andExpect(jsonPath("$.installments.length()").value(2))
                .andExpect(jsonPath("$.installments[0].installmentNumber").value(1))
                .andExpect(jsonPath("$.installments[0].lateFee").value(25.00))
                .andExpect(jsonPath("$.installments[0].status").value("PAID"))
                .andExpect(jsonPath("$.installments[1].installmentNumber").value(2))
                .andExpect(jsonPath("$.installments[1].lateFee").value(0))
                .andExpect(jsonPath("$.entries.length()").value(1))
                .andExpect(jsonPath("$.entries[0].direction").value("DEBIT"));
    }

    @Test
    void payoffAfterAnOnTimeCollectionCountsOnlyThePrincipalStillOwed() throws Exception {
        creditAndSave(accountRepository.findByAccountNumber(usdAccount.getAccountNumber()).orElseThrow(), new BigDecimal("1000.00"));
        today("2026-02-15T10:00:00Z");
        loanCollectionJob.collectDueInstallments();

        today("2026-02-25T10:00:00Z");
        payOff();

        // 9204.14 principal + 76.62 interest = 9280.76
        getTransaction(loanTransactionReference(Loan::getPayoffTransaction))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestedAmount").value(9280.76))
                .andExpect(jsonPath("$.principal").value(9204.14))
                .andExpect(jsonPath("$.interest").value(76.62))
                .andExpect(jsonPath("$.lateFee").value(0))
                .andExpect(jsonPath("$.penaltyInterest").value(0))
                .andExpect(jsonPath("$.installments.length()").value(1))
                .andExpect(jsonPath("$.installments[0].installmentNumber").value(2));
    }

    private String loanTransactionReference(Function<Loan, BankTransaction> transaction) {
        return transactionTemplate.execute(status ->
                transaction.apply(loanRepository.findAll().getFirst()).getReference());
    }

    private String firstInstallmentTransactionReference(Function<LoanInstallment, BankTransaction> transaction) {
        return transactionTemplate.execute(status ->
                transaction.apply(loanRepository.findAll().getFirst().getInstallments().getFirst()).getReference());
    }

    private void payOff() throws Exception {
        String quote = mockMvc.perform(post("/api/loans/{loanReference}/payoff-quotes", loanReference)
                        .with(user(customer.getEmail())).with(csrf()))
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(post("/api/loans/{loanReference}/payoff", loanReference)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoanPayoffRequest(objectMapper.readTree(quote).get("quoteId").asString(), null)
                        ))
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isCreated());
    }

    private ResultActions getTransaction(String transactionReference) throws Exception {
        return mockMvc.perform(get("/api/transactions/{transactionReference}", transactionReference)
                .with(user(customer.getEmail())));
    }

    private void today(String instant) {
        mutableClock.setInstant(Instant.parse(instant));
    }
}
