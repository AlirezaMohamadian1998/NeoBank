package com.neobank.neobank.loan;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.loan.dto.LoanPreviewResponse;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import com.neobank.neobank.transaction.TransactionType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class LoanApplicationIntegrationTest extends TransactionApiIntegrationTestSupport {

    @Autowired
    private MutableClock mutableClock;

    @BeforeEach
    void fixToday() {
        mutableClock.setInstant(Instant.parse("2026-04-15T10:00:00Z"));
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void applicationPaysThePrincipalOutAndCreatesTheSchedule() throws Exception {
        apply(request("20000.00", 12, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.currency").value("TRY"))
                .andExpect(jsonPath("$.principal").value(20000.00))
                .andExpect(jsonPath("$.annualInterestRate").value(0.4499))
                .andExpect(jsonPath("$.termMonths").value(12))
                .andExpect(jsonPath("$.outstandingPrincipal").value(20000.00))
                .andExpect(jsonPath("$.nextDueDate").value("2026-05-15"))
                .andExpect(jsonPath("$.overdue").value(false));

        assertThat(balanceOf(account)).isEqualByComparingTo("20000.00");

        transactionTemplate.executeWithoutResult(status -> {
            Loan loan = loanRepository.findAll().getFirst();
            BankTransaction disbursement = loan.getDisbursementTransaction();

            assertThat(loan.getInstallments()).hasSize(12);
            assertThat(loan.getLedgerAccount().getBalance()).isEqualByComparingTo("20000.00");
            assertThat(disbursement.getTransactionType()).isEqualTo(TransactionType.LOAN_DISBURSEMENT);
            assertThat(disbursement.getEntries())
                    .extracting(LedgerEntry::getDirection, entry -> entry.getLedgerAccount().getId())
                    .containsExactlyInAnyOrder(
                            tuple(EntryDirection.DEBIT, loan.getLedgerAccount().getId()),
                            tuple(EntryDirection.CREDIT, account.getLedgerAccount().getId())
                    );
        });
    }

    @ParameterizedTest
    @CsvSource({
            "6, 0.4499",
            "13, 0.4999",
            "60, 0.5499"
    })
    void rateComesFromTheTermBand(int termMonths, double expectedRate) throws Exception {
        apply(request("20000.00", termMonths, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.annualInterestRate").value(expectedRate))
                .andExpect(jsonPath("$.termMonths").value(termMonths));
    }

    @Test
    void previewShowsExactlyWhatTheLoanThenCharges() throws Exception {
        String body = preview("TRY", "23456.78", "24")
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        LoanPreviewResponse preview = objectMapper.readValue(body, LoanPreviewResponse.class);

        assertThat(loanRepository.count()).isZero();

        apply(request("23456.78", 24, account, account), IDEMPOTENCY_KEY)
                .andExpect(status().isOk());

        transactionTemplate.executeWithoutResult(status -> {
            Loan loan = loanRepository.findAll().getFirst();
            List<LoanInstallment> installments = loan.getInstallments();
            BigDecimal totalInterest = installments.stream()
                    .map(LoanInstallment::getInterestAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            assertThat(preview.currency()).isEqualTo(CurrencyCode.TRY);
            assertThat(preview.principal()).isEqualByComparingTo(loan.getPrincipal());
            assertThat(preview.termMonths()).isEqualTo(24);
            assertThat(preview.annualInterestRate()).isEqualByComparingTo(loan.getAnnualInterestRate());
            assertThat(preview.installmentAmount()).isEqualByComparingTo(loan.getInstallmentAmount());
            assertThat(preview.lastInstallmentAmount()).isEqualByComparingTo(installments.getLast().getAmount());
            assertThat(preview.totalInterest()).isEqualByComparingTo(totalInterest);
            assertThat(preview.totalRepayment()).isEqualByComparingTo(loan.getPrincipal().add(totalInterest));
        });
    }

    @Test
    void previewAndApplicationRejectTheSameOutOfRangeValues() throws Exception {
        preview("TRY", "14999.99", "12")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Principal must be between 15000.00 and 1500000.00 TRY"));

        preview("TRY", "20000.00", "61")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Term must be between 6 and 60 months"));

        submit(request("20000.00", 61, account, account), "2".repeat(32))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Term must be between 6 and 60 months"));
    }

    @ParameterizedTest
    @CsvSource({
            "XYZ, 20000.00, 12",
            "TRY, 20000.001, 12",
            "TRY, -20000.00, 12",
            "TRY, 20000.00, 0",
            "TRY, 20000.00, twelve"
    })
    void previewRejectsInvalidValues(String currency, String principal, String termMonths) throws Exception {
        preview(currency, principal, termMonths)
                .andExpect(status().isBadRequest());
    }

    @Test
    void previewNeedsEveryValue() throws Exception {
        mockMvc.perform(get("/api/loans/preview")
                        .param("currency", "TRY")
                        .param("principal", "20000.00")
                        .with(user(customer.getEmail())))
                .andExpect(status().isBadRequest());
    }

    @Test
    void installmentsCanBeCollectedFromAnotherCurrentAccount() throws Exception {
        Account repaymentAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.TRY));

        apply(request("20000.00", 12, account, repaymentAccount), IDEMPOTENCY_KEY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.disbursementAccountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.repaymentAccountNumber").value(repaymentAccount.getAccountNumber()));

        assertThat(balanceOf(account)).isEqualByComparingTo("20000.00");
        assertThat(balanceOf(repaymentAccount)).isEqualByComparingTo("0.00");
    }

    private ResultActions preview(String currency, String principal, String termMonths) throws Exception {
        return mockMvc.perform(get("/api/loans/preview")
                .param("currency", currency)
                .param("principal", principal)
                .param("termMonths", termMonths)
                .with(user(customer.getEmail())));
    }

    private ResultActions submit(LoanApplicationRequest request, String idempotencyKey) throws Exception {
        return mockMvc.perform(post("/api/loan-applications")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
                .header("Idempotency-Key", idempotencyKey)
                .with(user(customer.getEmail())).with(csrf()));
    }

    private ResultActions apply(LoanApplicationRequest request, String idempotencyKey) throws Exception {
        return mockMvc.perform(get("/api/loans/{loanReference}", takeLoan(request, idempotencyKey)).with(user(customer.getEmail())));
    }

    private static LoanApplicationRequest request(String principal, int termMonths, Account disbursementAccount, Account repaymentAccount) {
        return new LoanApplicationRequest(
                new BigDecimal(principal),
                termMonths,
                disbursementAccount.getAccountNumber(),
                repaymentAccount.getAccountNumber()
        );
    }

    private BigDecimal balanceOf(Account account) {
        return accountRepository.findByAccountNumber(account.getAccountNumber()).orElseThrow().getBalance();
    }

}
