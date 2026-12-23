package com.neobank.neobank.transaction.deposit;

import com.neobank.neobank.auth.SecurityConfig;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionType;
import com.neobank.neobank.transaction.deposit.dto.DepositRequest;
import com.neobank.neobank.transaction.deposit.dto.DepositResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import com.neobank.neobank.auth.PasswordVersionService;
import com.neobank.neobank.auth.SessionService;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(DepositController.class)
@Import(SecurityConfig.class)
class DepositControllerTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DepositService depositService;

    @MockitoBean
    private PasswordVersionService passwordVersionService;


    @MockitoBean

    private SessionService sessionService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void depositReturnsCreatedTransactionForAuthenticatedJwt() throws Exception {
        String idempotencyKey = "11111111111111111111111111111111";
        String email = "customer@example.com";
        DepositRequest request = new DepositRequest(
                new BigDecimal("1000.00"),
                "Test",
                CurrencyCode.TRY,
                null
        );

        DepositResponse response = new DepositResponse(
                "7f3c8a21d9e64b5fa2c17e9084bd6a31",
                "8f3c8a21d9e64b5fa2c17e9084bd6a32",
                TransactionType.DEPOSIT,
                "12345678900321",
                new BigDecimal("1000.00"),
                CurrencyCode.TRY,
                new BigDecimal("1000.00"),
                "Test",
                Instant.parse("2026-08-14T12:00:00Z")
        );

        given(depositService.deposit(request, response.accountNumber(), email, idempotencyKey))
                .willReturn(response);

        mockMvc.perform(post("/api/accounts/{accountNumber}/deposits", response.accountNumber())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .header("Idempotency-Key", idempotencyKey)
                        .with(user(email)).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json(objectMapper.writeValueAsString(response)))
                .andExpect(jsonPath("$.id").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.version").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.customer").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.ledgerAccount").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.ledgerAccountId").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.ledgerAccountReference").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.account").doesNotHaveJsonPath());

        verify(depositService).deposit(request, response.accountNumber(), email, idempotencyKey);
    }

    @Test
    void depositReturnsValidationProblemForInvalidRequest() throws Exception {
        String idempotencyKey = "11111111111111111111111111111111";
        String accountNumber = "12345678900321";
        String email = "customer@example.com";

        DepositRequest request = new DepositRequest(
                new BigDecimal("-1000.00"),
                "Test".repeat(100),
                null,
                ""
        );

        mockMvc.perform(post("/api/accounts/{accountNumber}/deposits", accountNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .header("Idempotency-Key", idempotencyKey)
                        .with(user(email)).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors.amount").value("Amount must be a positive number"))
                .andExpect(jsonPath("$.errors.note").value("Note must not exceed 255 characters"))
                .andExpect(jsonPath("$.errors.lockId").value("Lock ID must be a valid UUID format"))
                .andExpect(jsonPath("$.errors.requestedCurrency").value("Currency cannot be null"))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.detail").value("Validation failed for one or more fields."))
                .andExpect(jsonPath("$.instance").value("/api/accounts/12345678900321/deposits"))
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(depositService);
    }

    @Test
    void depositRejectsAnAmountWithMoreThanTwoDecimals() throws Exception {
        DepositRequest request = new DepositRequest(new BigDecimal("100.001"), "Test", CurrencyCode.TRY, null);

        mockMvc.perform(post("/api/accounts/{accountNumber}/deposits", "12345678900321")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .header("Idempotency-Key", "1".repeat(32))
                        .with(user("customer@example.com")).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.amount").value("Amount must be a valid decimal number"));

        verifyNoInteractions(depositService);
    }

    @Test
    void depositRejectsAnAmountOverTheMaximumAndAcceptsTheMaximum() throws Exception {
        DepositRequest overTheMaximum = new DepositRequest(new BigDecimal("10000000.01"), "Test", CurrencyCode.TRY, null);
        DepositRequest theMaximum = new DepositRequest(new BigDecimal("10000000.00"), "Test", CurrencyCode.TRY, null);

        mockMvc.perform(post("/api/accounts/{accountNumber}/deposits", "12345678900321")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(overTheMaximum))
                        .header("Idempotency-Key", "1".repeat(32))
                        .with(user("customer@example.com")).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.amount").value("Amount must not exceed 10,000,000.00"));

        verifyNoInteractions(depositService);

        mockMvc.perform(post("/api/accounts/{accountNumber}/deposits", "12345678900321")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(theMaximum))
                        .header("Idempotency-Key", "1".repeat(32))
                        .with(user("customer@example.com")).with(csrf()))
                .andExpect(status().isCreated());
    }

    @Test
    void depositReturnsUnauthorizedWithoutAuthentication() throws Exception {
        String idempotencyKey = "11111111111111111111111111111111";
        String accountNumber = "12345678900321";

        DepositRequest request = new DepositRequest(
                new BigDecimal("1000.00"),
                "Test",
                CurrencyCode.TRY,
                null
        );

        mockMvc.perform(post("/api/accounts/{accountNumber}/deposits", accountNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .header("Idempotency-Key", idempotencyKey).with(csrf()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(depositService);
    }

    @Test
    void depositReturnsBadRequestWhenIdempotencyKeyHeaderIsMissing() throws Exception {
        String email = "customer@example.com";
        String accountNumber = "12345678900987";

        DepositRequest request = new DepositRequest(
                new BigDecimal("1000.00"),
                "Test",
                CurrencyCode.TRY,
                null
        );

        mockMvc.perform(post("/api/accounts/{accountNumber}/deposits", accountNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .with(user(email)).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        verifyNoInteractions(depositService);
    }
}
