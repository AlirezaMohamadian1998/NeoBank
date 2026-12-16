package com.neobank.neobank.loan;

import com.neobank.neobank.auth.SecurityConfig;
import com.neobank.neobank.loan.collection.LoanCollectionService;
import com.neobank.neobank.loan.collection.dto.LoanRepaymentRequest;
import com.neobank.neobank.loan.collection.dto.LoanRepaymentScope;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.loan.dto.LoanInstallmentResponse;
import com.neobank.neobank.loan.dto.LoanRepaymentAccountChangeRequest;
import com.neobank.neobank.loan.dto.LoanResponse;
import com.neobank.neobank.loan.dto.LoanSummaryResponse;
import com.neobank.neobank.loan.payoff.LoanPayoffService;
import com.neobank.neobank.loan.payoff.dto.LoanPayoffQuoteResponse;
import com.neobank.neobank.loan.payoff.dto.LoanPayoffRequest;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import com.neobank.neobank.auth.PasswordVersionService;
import com.neobank.neobank.auth.SessionService;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(LoanController.class)
@Import(SecurityConfig.class)
class LoanControllerTest {

    private static final String EMAIL = "customer@example.com";

    private static final String LOAN_REFERENCE = "a".repeat(32);

    private static final String IDEMPOTENCY_KEY = "1".repeat(32);

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LoanService loanService;

    @MockitoBean
    private LoanCollectionService loanCollectionService;

    @MockitoBean
    private LoanPayoffService loanPayoffService;

    @MockitoBean
    private PasswordVersionService passwordVersionService;


    @MockitoBean

    private SessionService sessionService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void applyForLoanReturnsTheCreatedLoan() throws Exception {
        LoanApplicationRequest request = new LoanApplicationRequest(
                new BigDecimal("10000.00"),
                12,
                "12345678900987",
                "12345678900988"
        );

        given(loanService.applyForLoan(request, EMAIL, IDEMPOTENCY_KEY)).willReturn(loanResponse());

        mockMvc.perform(post("/api/loans")
                        .with(user(EMAIL)).with(csrf())
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.loanReference").value(LOAN_REFERENCE))
                .andExpect(jsonPath("$.installments").doesNotExist());
    }

    @ParameterizedTest
    @MethodSource("invalidApplications")
    void applyForLoanRejectsAnInvalidRequest(LoanApplicationRequest request, String invalidField) throws Exception {
        mockMvc.perform(post("/api/loans")
                        .with(user(EMAIL)).with(csrf())
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors." + invalidField).exists());

        verifyNoInteractions(loanService);
    }

    static Stream<Arguments> invalidApplications() {
        return Stream.of(
                Arguments.of(new LoanApplicationRequest(null, 12, "12345678900987", "12345678900988"), "principal"),
                Arguments.of(new LoanApplicationRequest(new BigDecimal("-1.00"), 12, "12345678900987", "12345678900988"), "principal"),
                Arguments.of(new LoanApplicationRequest(new BigDecimal("100.001"), 12, "12345678900987", "12345678900988"), "principal"),
                Arguments.of(new LoanApplicationRequest(new BigDecimal("10000.00"), null, "12345678900987", "12345678900988"), "termMonths"),
                Arguments.of(new LoanApplicationRequest(new BigDecimal("10000.00"), 0, "12345678900987", "12345678900988"), "termMonths"),
                Arguments.of(new LoanApplicationRequest(new BigDecimal("10000.00"), 12, null, "12345678900988"), "disbursementAccountNumber"),
                Arguments.of(new LoanApplicationRequest(new BigDecimal("10000.00"), 12, "1234", "12345678900988"), "disbursementAccountNumber"),
                Arguments.of(new LoanApplicationRequest(new BigDecimal("10000.00"), 12, "12345678900987", null), "repaymentAccountNumber")
        );
    }

    @Test
    void previewLoanRejectsAPrincipalWithMoreThanTwoDecimals() throws Exception {
        mockMvc.perform(get("/api/loans/preview")
                        .param("currency", "USD")
                        .param("principal", "12000.001")
                        .param("termMonths", "24")
                        .with(user(EMAIL)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(loanService);
    }

    @Test
    void applyForLoanNeedsAnIdempotencyKey() throws Exception {
        mockMvc.perform(post("/api/loans")
                        .with(user(EMAIL)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoanApplicationRequest(
                                new BigDecimal("10000.00"), 12, "12345678900987", "12345678900988"))))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(loanService);
    }

    @Test
    void getLoanReturnsTheLoanWithoutItsSchedule() throws Exception {
        given(loanService.getLoan(LOAN_REFERENCE, EMAIL)).willReturn(loanResponse());

        mockMvc.perform(get("/api/loans/{loanReference}", LOAN_REFERENCE)
                        .with(user(EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loanReference").value(LOAN_REFERENCE))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.annualInterestRate").value(0.12))
                .andExpect(jsonPath("$.nextDueDate").value("2026-02-15"))
                .andExpect(jsonPath("$.disbursementAccountNumber").value("12345678900987"))
                .andExpect(jsonPath("$.repaymentAccountNumber").value("12345678900988"))
                .andExpect(jsonPath("$.installments").doesNotExist());
    }

    @Test
    void repayReturnsTheUpdatedLoan() throws Exception {
        LoanRepaymentRequest request = new LoanRepaymentRequest(LoanRepaymentScope.DUE_OVERDUE_AND_CURRENT);
        given(loanCollectionService.repay(LOAN_REFERENCE, request, EMAIL, IDEMPOTENCY_KEY)).willReturn(loanResponse());

        mockMvc.perform(post("/api/loans/{loanReference}/repayments", LOAN_REFERENCE)
                        .with(user(EMAIL)).with(csrf())
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.loanReference").value(LOAN_REFERENCE));
    }

    @Test
    void repayRejectsAMissingScopeOrIdempotencyKey() throws Exception {
        mockMvc.perform(post("/api/loans/{loanReference}/repayments", LOAN_REFERENCE)
                        .with(user(EMAIL)).with(csrf())
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoanRepaymentRequest(null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.scope").exists());

        mockMvc.perform(post("/api/loans/{loanReference}/repayments", LOAN_REFERENCE)
                        .with(user(EMAIL)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoanRepaymentRequest(LoanRepaymentScope.DUE_AND_OVERDUE))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/loans/{loanReference}/repayments", LOAN_REFERENCE)
                        .with(user(EMAIL)).with(csrf())
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"EVERYTHING\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(loanCollectionService);
    }

    @Test
    void changeRepaymentAccountReturnsTheUpdatedLoan() throws Exception {
        LoanRepaymentAccountChangeRequest request = new LoanRepaymentAccountChangeRequest("12345678900988");
        given(loanService.changeRepaymentAccount(LOAN_REFERENCE, request, EMAIL)).willReturn(loanResponse());

        mockMvc.perform(put("/api/loans/{loanReference}/repayment-account", LOAN_REFERENCE)
                        .with(user(EMAIL)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repaymentAccountNumber").value("12345678900988"));
    }

    @Test
    void changeRepaymentAccountRejectsAnInvalidAccountNumber() throws Exception {
        mockMvc.perform(put("/api/loans/{loanReference}/repayment-account", LOAN_REFERENCE)
                        .with(user(EMAIL)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoanRepaymentAccountChangeRequest("1234"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.accountNumber").exists());

        mockMvc.perform(put("/api/loans/{loanReference}/repayment-account", LOAN_REFERENCE)
                        .with(user(EMAIL)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoanRepaymentAccountChangeRequest(null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.accountNumber").exists());

        verifyNoInteractions(loanService);
    }

    @Test
    void getInstallmentsReturnsAPageOfTheSchedule() throws Exception {
        given(loanService.getInstallments(eq(LOAN_REFERENCE), eq(EMAIL), any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(new LoanInstallmentResponse(
                        1,
                        LocalDate.of(2026, 2, 15),
                        new BigDecimal("788.49"),
                        new BigDecimal("100.00"),
                        new BigDecimal("888.49"),
                        new BigDecimal("0.00"),
                        new BigDecimal("0.00"),
                        LoanInstallmentStatus.SCHEDULED,
                        null
                ))));

        mockMvc.perform(get("/api/loans/{loanReference}/installments", LOAN_REFERENCE)
                        .with(user(EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].installmentNumber").value(1))
                .andExpect(jsonPath("$.content[0].dueDate").value("2026-02-15"))
                .andExpect(jsonPath("$.content[0].principalAmount").value(788.49))
                .andExpect(jsonPath("$.content[0].interestAmount").value(100.00))
                .andExpect(jsonPath("$.content[0].amount").value(888.49))
                .andExpect(jsonPath("$.content[0].lateFee").value(0.00))
                .andExpect(jsonPath("$.content[0].penaltyInterest").value(0.00))
                .andExpect(jsonPath("$.content[0].status").value("SCHEDULED"))
                .andExpect(jsonPath("$.page.totalElements").value(1));
    }

    @Test
    void quotePayoffReturnsCreatedWithTheQuote() throws Exception {
        given(loanPayoffService.quotePayoff(LOAN_REFERENCE, EMAIL)).willReturn(new LoanPayoffQuoteResponse(
                "quote-1",
                LOAN_REFERENCE,
                CurrencyCode.USD,
                new BigDecimal("0.00"),
                new BigDecimal("0.00"),
                new BigDecimal("0.00"),
                new BigDecimal("879.11"),
                new BigDecimal("9204.14"),
                new BigDecimal("10083.25"),
                Instant.parse("2026-01-21T00:00:00Z")
        ));

        mockMvc.perform(post("/api/loans/{loanReference}/payoff-quotes", LOAN_REFERENCE)
                        .with(user(EMAIL)).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quoteId").value("quote-1"))
                .andExpect(jsonPath("$.payoffAmount").value(10083.25))
                .andExpect(jsonPath("$.expiresAt").value("2026-01-21T00:00:00Z"));
    }

    @Test
    void payOffReturnsThePaidOffLoan() throws Exception {
        LoanPayoffRequest request = new LoanPayoffRequest("quote-1", null);
        given(loanPayoffService.payOff(LOAN_REFERENCE, request, EMAIL, IDEMPOTENCY_KEY)).willReturn(loanResponse());

        mockMvc.perform(post("/api/loans/{loanReference}/payoff", LOAN_REFERENCE)
                        .with(user(EMAIL)).with(csrf())
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.loanReference").value(LOAN_REFERENCE));
    }

    @Test
    void payOffRejectsABlankQuoteAMalformedAccountOrAMissingIdempotencyKey() throws Exception {
        mockMvc.perform(post("/api/loans/{loanReference}/payoff", LOAN_REFERENCE)
                        .with(user(EMAIL)).with(csrf())
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoanPayoffRequest(" ", null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.quoteId").exists());

        mockMvc.perform(post("/api/loans/{loanReference}/payoff", LOAN_REFERENCE)
                        .with(user(EMAIL)).with(csrf())
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoanPayoffRequest("quote-1", "123"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.payoffAccountNumber").exists());

        mockMvc.perform(post("/api/loans/{loanReference}/payoff", LOAN_REFERENCE)
                        .with(user(EMAIL)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoanPayoffRequest("quote-1", null))))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(loanPayoffService);
    }

    @Test
    void quotePayoffRejectsAMalformedLoanReference() throws Exception {
        mockMvc.perform(post("/api/loans/{loanReference}/payoff-quotes", "not-a-reference")
                        .with(user(EMAIL)).with(csrf()))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(loanPayoffService);
    }

    @Test
    void getInstallmentsUsesPagesOfTwelveByDefault() throws Exception {
        given(loanService.getInstallments(eq(LOAN_REFERENCE), eq(EMAIL), any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get("/api/loans/{loanReference}/installments", LOAN_REFERENCE)
                        .with(user(EMAIL)))
                .andExpect(status().isOk());

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(loanService).getInstallments(eq(LOAN_REFERENCE), eq(EMAIL), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(12);
        assertThat(pageable.getValue().getPageNumber()).isZero();
    }

    @Test
    void getInstallmentsRejectsAnInvalidLoanReference() throws Exception {
        mockMvc.perform(get("/api/loans/{loanReference}/installments", "not-a-reference")
                        .with(user(EMAIL)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(loanService);
    }

    private static LoanResponse loanResponse() {
        return new LoanResponse(
                LOAN_REFERENCE,
                LoanStatus.ACTIVE,
                CurrencyCode.USD,
                new BigDecimal("10000.00"),
                new BigDecimal("0.1200"),
                12,
                new BigDecimal("888.49"),
                new BigDecimal("10000.00"),
                LocalDate.of(2026, 2, 15),
                new BigDecimal("888.49"),
                false,
                new BigDecimal("0.00"),
                new BigDecimal("888.49"),
                "12345678900987",
                "12345678900988"
        );
    }

    @Test
    void getLoanRejectsAnInvalidLoanReference() throws Exception {
        mockMvc.perform(get("/api/loans/{loanReference}", "not-a-reference")
                        .with(user(EMAIL)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(loanService);
    }

    @Test
    void getLoansReturnsAPageOfSummaries() throws Exception {
        given(loanService.getLoans(eq(EMAIL), any(Pageable.class))).willReturn(new PageImpl<>(List.of(new LoanSummaryResponse(
                LOAN_REFERENCE,
                LoanStatus.ACTIVE,
                CurrencyCode.USD,
                new BigDecimal("10000.00"),
                new BigDecimal("0.1200"),
                12,
                new BigDecimal("888.49"),
                new BigDecimal("10000.00"),
                LocalDate.of(2026, 2, 15),
                new BigDecimal("888.49"),
                true
        ))));

        mockMvc.perform(get("/api/loans")
                        .with(user(EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].loanReference").value(LOAN_REFERENCE))
                .andExpect(jsonPath("$.content[0].overdue").value(true))
                .andExpect(jsonPath("$.content[0].installments").doesNotExist())
                .andExpect(jsonPath("$.page.totalElements").value(1));
    }

    @Test
    void loansNeedAnAuthenticatedCustomer() throws Exception {
        mockMvc.perform(get("/api/loans"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/loans/{loanReference}", LOAN_REFERENCE))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/loans/{loanReference}/installments", LOAN_REFERENCE))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(loanService);
    }
}
