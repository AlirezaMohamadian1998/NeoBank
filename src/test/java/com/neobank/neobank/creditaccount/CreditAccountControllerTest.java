package com.neobank.neobank.creditaccount;

import com.neobank.neobank.auth.PasswordVersionService;
import com.neobank.neobank.auth.SecurityConfig;
import com.neobank.neobank.auth.SessionService;
import com.neobank.neobank.creditaccount.dto.CreditAccountClosingRequest;
import com.neobank.neobank.creditaccount.dto.CreditAccountClosingResponse;
import com.neobank.neobank.creditaccount.dto.CreditAccountPayoutRequest;
import com.neobank.neobank.creditaccount.dto.CreditAccountPayoutResponse;
import com.neobank.neobank.creditaccount.dto.CreditAccountRepaymentRequest;
import com.neobank.neobank.creditaccount.dto.CreditAccountRepaymentResponse;
import com.neobank.neobank.creditaccount.dto.CreditAccountResponse;
import com.neobank.neobank.creditaccount.dto.CreditLimitReductionRequest;
import com.neobank.neobank.creditaccount.dto.PayoffQuoteResponse;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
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
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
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

    private ResultActions authenticatedPost(String body, String path, Object... uriVars) throws Exception {
        return mockMvc.perform(post(path, uriVars)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .header("Idempotency-Key", IDEMPOTENCY_KEY)
                .with(user(EMAIL)).with(csrf()));
    }
}
