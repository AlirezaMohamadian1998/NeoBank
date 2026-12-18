package com.neobank.neobank.creditaccount;

import com.neobank.neobank.auth.PasswordVersionService;
import com.neobank.neobank.auth.SecurityConfig;
import com.neobank.neobank.auth.SessionService;
import com.neobank.neobank.creditaccount.dto.CreditAccountPayoutRequest;
import com.neobank.neobank.creditaccount.dto.CreditAccountPayoutResponse;
import com.neobank.neobank.creditaccount.dto.CreditAccountRepaymentRequest;
import com.neobank.neobank.creditaccount.dto.CreditAccountRepaymentResponse;
import com.neobank.neobank.creditaccount.dto.CreditAccountResponse;
import com.neobank.neobank.creditaccount.dto.CreditAccountTransactionFilter;
import com.neobank.neobank.creditaccount.dto.CreditLimitReductionRequest;
import com.neobank.neobank.creditaccount.payoff.CreditAccountClosingService;
import com.neobank.neobank.creditaccount.payoff.dto.CreditAccountClosingRequest;
import com.neobank.neobank.creditaccount.payoff.dto.CreditAccountClosingResponse;
import com.neobank.neobank.creditaccount.payoff.dto.PayoffQuoteResponse;
import com.neobank.neobank.creditaccount.statement.StatementPaymentOutcome;
import com.neobank.neobank.creditaccount.statement.dto.CreditStatementResponse;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.TransactionType;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryResponse;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CreditAccountController.class)
@Import(SecurityConfig.class)
class CreditAccountControllerTest {

    private static final String EMAIL = "customer@example.com";

    private static final String ACCOUNT_NUMBER = "55".repeat(7);

    private static final String IDEMPOTENCY_KEY = "1".repeat(32);

    private static final String STATEMENT_REFERENCE = "3".repeat(32);

    private static final String QUOTE_ID = "3f2b8c1e-7a4d-4e9b-9c2f-1d5e6a7b8c9d";

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CreditAccountService creditAccountService;

    @MockitoBean
    private CreditAccountPaymentService creditAccountPaymentService;

    @MockitoBean
    private CreditAccountClosingService creditAccountClosingService;

    @MockitoBean
    private PasswordVersionService passwordVersionService;

    @MockitoBean
    private SessionService sessionService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void lowerCreditLimitReturnsUpdatedCreditAccount() throws Exception {
        CreditLimitReductionRequest request = new CreditLimitReductionRequest(new BigDecimal("5000.00"));

        given(creditAccountService.lowerCreditLimit(ACCOUNT_NUMBER, EMAIL, new BigDecimal("5000.00")))
                .willReturn(new CreditAccountResponse(
                        ACCOUNT_NUMBER,
                        new BigDecimal("5000.00"),
                        new BigDecimal("1000.00"),
                        new BigDecimal("4000.00"),
                        new BigDecimal("0.2499"),
                        LocalDate.of(2026, 10, 15),
                        CurrencyCode.USD,
                        null,
                        List.of()
                ));

        mockMvc.perform(put("/api/credit-accounts/{accountNumber}/credit-limit", ACCOUNT_NUMBER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .with(user(EMAIL)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountNumber").value(ACCOUNT_NUMBER))
                .andExpect(jsonPath("$.creditLimit").value(5000.00))
                .andExpect(jsonPath("$.availableCredit").value(4000.00));
    }

    @Test
    void lowerCreditLimitRejectsAnInvalidAccountNumber() throws Exception {
        mockMvc.perform(put("/api/credit-accounts/{accountNumber}/credit-limit", "not-14-digits")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditLimit\":5000.00}")
                        .with(user(EMAIL)).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        verifyNoInteractions(creditAccountService);
    }

    @Test
    void repayReturnsCreatedRepayment() throws Exception {
        CreditAccountRepaymentRequest request = new CreditAccountRepaymentRequest("12345678900987", new BigDecimal("250.00"), null);

        given(creditAccountPaymentService.repay(ACCOUNT_NUMBER, request, IDEMPOTENCY_KEY, EMAIL))
                .willReturn(new CreditAccountRepaymentResponse(
                        "a".repeat(32),
                        ACCOUNT_NUMBER,
                        "12345678900987",
                        new BigDecimal("250.00"),
                        CurrencyCode.USD,
                        new BigDecimal("250.00"),
                        CurrencyCode.USD,
                        new BigDecimal("750.00"),
                        new BigDecimal("150.00"),
                        Instant.parse("2026-09-23T12:00:00Z")
                ));

        authenticatedPost(objectMapper.writeValueAsString(request), "/api/credit-accounts/{accountNumber}/repayments", ACCOUNT_NUMBER)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transactionReference").value("a".repeat(32)))
                .andExpect(jsonPath("$.creditAccountNumber").value(ACCOUNT_NUMBER))
                .andExpect(jsonPath("$.sourceAccountBalanceAfter").value(750.00))
                .andExpect(jsonPath("$.creditAccountBalanceAfter").value(150.00));
    }

    @Test
    void repayReturnsValidationProblemWhenAmountIsMissing() throws Exception {
        authenticatedPost("{\"sourceAccountNumber\":\"12345678900987\"}", "/api/credit-accounts/{accountNumber}/repayments", ACCOUNT_NUMBER)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        verifyNoInteractions(creditAccountPaymentService);
    }

    @Test
    void repayRejectsAnAmountWithMoreThanTwoDecimals() throws Exception {
        authenticatedPost("{\"sourceAccountNumber\":\"12345678900987\",\"amount\":250.001}", "/api/credit-accounts/{accountNumber}/repayments", ACCOUNT_NUMBER)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.amount").value("Amount must be a valid decimal number"));

        verifyNoInteractions(creditAccountPaymentService);
    }

    @Test
    void payOutReturnsCreatedPayout() throws Exception {
        CreditAccountPayoutRequest request = new CreditAccountPayoutRequest("12345678900987", null);

        given(creditAccountPaymentService.payOut(ACCOUNT_NUMBER, request, IDEMPOTENCY_KEY, EMAIL))
                .willReturn(new CreditAccountPayoutResponse(
                        "a".repeat(32),
                        ACCOUNT_NUMBER,
                        "12345678900987",
                        new BigDecimal("150.00"),
                        CurrencyCode.USD,
                        new BigDecimal("150.00"),
                        CurrencyCode.USD,
                        new BigDecimal("1150.00"),
                        new BigDecimal("0.00"),
                        Instant.parse("2026-09-23T12:00:00Z")
                ));

        authenticatedPost(objectMapper.writeValueAsString(request), "/api/credit-accounts/{accountNumber}/payouts", ACCOUNT_NUMBER)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transactionReference").value("a".repeat(32)))
                .andExpect(jsonPath("$.creditAccountNumber").value(ACCOUNT_NUMBER))
                .andExpect(jsonPath("$.debitedAmount").value(150.00))
                .andExpect(jsonPath("$.destinationAccountBalanceAfter").value(1150.00))
                .andExpect(jsonPath("$.creditAccountBalanceAfter").value(0.00));
    }

    @Test
    void payOutReturnsValidationProblemWhenDestinationAccountIsMissing() throws Exception {
        authenticatedPost("{}", "/api/credit-accounts/{accountNumber}/payouts", ACCOUNT_NUMBER)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        verifyNoInteractions(creditAccountPaymentService);
    }

    @Test
    void quotePayoffReturnsCreatedQuote() throws Exception {
        given(creditAccountClosingService.quotePayoff(ACCOUNT_NUMBER, EMAIL))
                .willReturn(new PayoffQuoteResponse(
                        QUOTE_ID,
                        ACCOUNT_NUMBER,
                        CurrencyCode.TRY,
                        new BigDecimal("600.00"),
                        new BigDecimal("12.34"),
                        new BigDecimal("612.34"),
                        Instant.parse("2026-09-24T00:00:00Z")
                ));

        mockMvc.perform(post("/api/credit-accounts/{accountNumber}/payoff-quotes", ACCOUNT_NUMBER)
                        .with(user(EMAIL)).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quoteId").value(QUOTE_ID))
                .andExpect(jsonPath("$.creditAccountNumber").value(ACCOUNT_NUMBER))
                .andExpect(jsonPath("$.accruedInterest").value(12.34))
                .andExpect(jsonPath("$.payoffAmount").value(612.34))
                .andExpect(jsonPath("$.expiresAt").value("2026-09-24T00:00:00Z"));
    }

    @Test
    void closeReturnsTheClosing() throws Exception {
        CreditAccountClosingRequest request = new CreditAccountClosingRequest(QUOTE_ID, "12345678900987", null);

        given(creditAccountClosingService.close(ACCOUNT_NUMBER, request, IDEMPOTENCY_KEY, EMAIL))
                .willReturn(new CreditAccountClosingResponse(
                        ACCOUNT_NUMBER,
                        "12345678900987",
                        STATEMENT_REFERENCE,
                        new BigDecimal("12.34"),
                        CurrencyCode.TRY,
                        Instant.parse("2026-09-23T12:00:00Z")
                ));

        authenticatedPost(objectMapper.writeValueAsString(request), "/api/credit-accounts/{accountNumber}/close", ACCOUNT_NUMBER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.creditAccountNumber").value(ACCOUNT_NUMBER))
                .andExpect(jsonPath("$.closingStatementReference").value(STATEMENT_REFERENCE))
                .andExpect(jsonPath("$.payoffAccountNumber").value("12345678900987"))
                .andExpect(jsonPath("$.interestCharged").value(12.34));
    }

    @Test
    void closeReturnsValidationProblemWhenQuoteIdIsMissing() throws Exception {
        authenticatedPost("{\"payoffAccountNumber\":\"12345678900987\"}", "/api/credit-accounts/{accountNumber}/close", ACCOUNT_NUMBER)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        verifyNoInteractions(creditAccountClosingService);
    }

    @Test
    void getStatementsReturnsPagedStatements() throws Exception {
        given(creditAccountService.getStatements(any(String.class), any(String.class), any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(statementResponse())));

        mockMvc.perform(get("/api/credit-accounts/{accountNumber}/statements", ACCOUNT_NUMBER)
                        .with(user(EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].statementReference").value(STATEMENT_REFERENCE))
                .andExpect(jsonPath("$.page.totalElements").value(1));
    }

    @Test
    void getStatementReturnsStatement() throws Exception {
        given(creditAccountService.getStatement(STATEMENT_REFERENCE, EMAIL)).willReturn(statementResponse());

        mockMvc.perform(get("/api/credit-statements/{statementReference}", STATEMENT_REFERENCE)
                        .with(user(EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statementReference").value(STATEMENT_REFERENCE))
                .andExpect(jsonPath("$.periodStart").value("2026-08-15"))
                .andExpect(jsonPath("$.statementDate").value("2026-09-15"))
                .andExpect(jsonPath("$.dueDate").value("2026-10-10"))
                .andExpect(jsonPath("$.openingBalance").value(600.00))
                .andExpect(jsonPath("$.closingBalance").value(510.27))
                .andExpect(jsonPath("$.averageDailyBalance").value(535.71))
                .andExpect(jsonPath("$.interestCharged").value(10.27))
                .andExpect(jsonPath("$.minimumPayment").value(25.00))
                .andExpect(jsonPath("$.lateFeeCharged").value(25.00))
                .andExpect(jsonPath("$.currency").value("USD"));
    }

    @Test
    void getStatementRejectsInvalidStatementReference() throws Exception {
        mockMvc.perform(get("/api/credit-statements/{statementReference}", "not-a-reference")
                        .with(user(EMAIL)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(creditAccountService);
    }

    @Test
    void getTransactionsPassesFilterAndNewestFirstSortByDefault() throws Exception {
        given(creditAccountService.getTransactions(any(String.class), any(CreditAccountTransactionFilter.class), any(String.class), any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(statementLine())));

        mockMvc.perform(get("/api/credit-accounts/{accountNumber}/transactions", ACCOUNT_NUMBER)
                        .param("type", "CREDIT_CARD_REPAYMENT")
                        .param("dateFrom", "2026-08-01T00:00:00Z")
                        .param("dateTo", "2026-09-01T00:00:00Z")
                        .with(user(EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].transactionType").value("CREDIT_CARD_REPAYMENT"))
                .andExpect(jsonPath("$.page.totalElements").value(1));

        ArgumentCaptor<CreditAccountTransactionFilter> filterCaptor = ArgumentCaptor.forClass(CreditAccountTransactionFilter.class);
        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(creditAccountService).getTransactions(eq(ACCOUNT_NUMBER), filterCaptor.capture(), eq(EMAIL), pageableCaptor.capture());
        assertThat(filterCaptor.getValue()).isEqualTo(new CreditAccountTransactionFilter(
                TransactionType.CREDIT_CARD_REPAYMENT,
                Instant.parse("2026-08-01T00:00:00Z"),
                Instant.parse("2026-09-01T00:00:00Z")
        ));
        assertThat(pageableCaptor.getValue().getSort()).containsExactly(Sort.Order.desc("createdAt"));
    }

    @Test
    void getTransactionsRejectsDateFromAfterDateTo() throws Exception {
        mockMvc.perform(get("/api/credit-accounts/{accountNumber}/transactions", ACCOUNT_NUMBER)
                        .param("dateFrom", "2026-09-01T00:00:00Z")
                        .param("dateTo", "2026-08-01T00:00:00Z")
                        .with(user(EMAIL)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(creditAccountService);
    }

    @Test
    void getTransactionsRejectsUnknownType() throws Exception {
        mockMvc.perform(get("/api/credit-accounts/{accountNumber}/transactions", ACCOUNT_NUMBER)
                        .param("type", "NOT_A_TYPE")
                        .with(user(EMAIL)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(creditAccountService);
    }

    @Test
    void getStatementLinesReturnsPagedLinesOldestFirstByDefault() throws Exception {
        given(creditAccountService.getStatementLines(any(String.class), any(String.class), any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(statementLine())));

        mockMvc.perform(get("/api/credit-statements/{statementReference}/lines", STATEMENT_REFERENCE)
                        .with(user(EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].transactionType").value("CREDIT_CARD_REPAYMENT"))
                .andExpect(jsonPath("$.content[0].direction").value("CREDIT"))
                .andExpect(jsonPath("$.content[0].appliedAmount").value(400.00))
                .andExpect(jsonPath("$.page.totalElements").value(1));

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(creditAccountService).getStatementLines(eq(STATEMENT_REFERENCE), eq(EMAIL), pageableCaptor.capture());
        assertThat(pageableCaptor.getValue().getSort()).containsExactly(Sort.Order.asc("createdAt"));
    }

    @Test
    void getStatementLinesRejectsInvalidStatementReference() throws Exception {
        mockMvc.perform(get("/api/credit-statements/{statementReference}/lines", "not-a-reference")
                        .with(user(EMAIL)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(creditAccountService);
    }

    private ResultActions authenticatedPost(String body, String path, Object... uriVars) throws Exception {
        return mockMvc.perform(post(path, uriVars)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .header("Idempotency-Key", IDEMPOTENCY_KEY)
                .with(user(EMAIL)).with(csrf()));
    }

    private static TransactionHistoryResponse statementLine() {
        return new TransactionHistoryResponse(
                ACCOUNT_NUMBER,
                "6".repeat(32),
                "7".repeat(32),
                TransactionType.CREDIT_CARD_REPAYMENT,
                EntryDirection.CREDIT,
                new BigDecimal("400.00"),
                CurrencyCode.USD,
                new BigDecimal("400.00"),
                CurrencyCode.USD,
                new BigDecimal("600.00"),
                Instant.parse("2026-09-01T10:00:00Z")
        );
    }

    private static CreditStatementResponse statementResponse() {
        return new CreditStatementResponse(
                STATEMENT_REFERENCE,
                LocalDate.of(2026, 8, 15),
                LocalDate.of(2026, 9, 15),
                LocalDate.of(2026, 10, 10),
                new BigDecimal("600.00"),
                new BigDecimal("510.27"),
                new BigDecimal("535.71"),
                new BigDecimal("10.27"),
                new BigDecimal("25.00"),
                new BigDecimal("25.00"),
                CurrencyCode.USD,
                new BigDecimal("0.00"),
                StatementPaymentOutcome.OPEN
        );
    }
}
