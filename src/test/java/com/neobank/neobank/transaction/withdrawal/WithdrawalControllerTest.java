package com.neobank.neobank.transaction.withdrawal;

import com.neobank.neobank.auth.SecurityConfig;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionType;
import com.neobank.neobank.transaction.withdrawal.dto.WithdrawalRequest;
import com.neobank.neobank.transaction.withdrawal.dto.WithdrawalResponse;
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

@WebMvcTest(WithdrawalController.class)
@Import(SecurityConfig.class)
class WithdrawalControllerTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private WithdrawalService withdrawalService;

    @MockitoBean
    private PasswordVersionService passwordVersionService;


    @MockitoBean

    private SessionService sessionService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void withdrawReturnsCreatedTransactionForAuthenticatedJwt() throws Exception {
        String idempotencyKey = "11111111111111111111111111111111";
        String email = "customer@example.com";
        String accountNumber = "12345678900987";

        WithdrawalRequest request = new WithdrawalRequest(
                new BigDecimal("150.00"),
                "Test",
                CurrencyCode.TRY,
                null
        );

        WithdrawalResponse response = new WithdrawalResponse(
                "7f3c8a21d9e64b5fa2c17e9084bd6a31",
                "8f3c8a21d9e64b5fa2c17e9084bd6a32",
                TransactionType.WITHDRAWAL,
                accountNumber,
                new BigDecimal("150.00"),
                CurrencyCode.TRY,
                new BigDecimal("100.00"),
                "Test",
                Instant.parse("2026-08-15T12:00:00Z")
        );

        given(withdrawalService.withdraw(request, accountNumber, email, idempotencyKey))
                .willReturn(response);

        mockMvc.perform(post("/api/accounts/{accountNumber}/withdrawals", accountNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .header("Idempotency-Key", idempotencyKey)
                        .with(user(email)).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.transactionReference").value(response.transactionReference()))
                .andExpect(jsonPath("$.entryReference").value(response.entryReference()))
                .andExpect(jsonPath("$.transactionType").value(response.transactionType().name()))
                .andExpect((jsonPath("$.accountNumber").value(accountNumber)))
                .andExpect(jsonPath("$.amount").value(response.amount().doubleValue()))
                .andExpect(jsonPath("$.currency").value(response.currency().name()))
                .andExpect(jsonPath("$.balanceAfter").value(response.balanceAfter().doubleValue()))
                .andExpect(jsonPath("$.note").value(response.note()))
                .andExpect(jsonPath("$.createdAt").value(response.createdAt().toString()))
                .andExpect(jsonPath("$.id").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.version").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.customer").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.ledgerAccount").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.ledgerAccountId").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.ledgerAccountReference").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.account").doesNotHaveJsonPath());

        verify(withdrawalService).withdraw(request, accountNumber, email, idempotencyKey);
    }

    @Test
    void withdrawReturnsValidationProblemForInvalidRequest() throws Exception {
        String idempotencyKey = "11111111111111111111111111111111";
        String email = "customer@example.com";
        String accountNumber = "12345678900987";

        WithdrawalRequest request = new WithdrawalRequest(
                new BigDecimal("-1000.00"),
                "Test".repeat(100),
                null,
                ""
        );

        mockMvc.perform(post("/api/accounts/{accountNumber}/withdrawals", accountNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .header("Idempotency-Key", idempotencyKey)
                        .with(user(email)).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors.amount").value("Amount must be a positive number"))
                .andExpect(jsonPath("$.errors.note").value("Note must not exceed 255 characters"))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.detail").value("Validation failed for one or more fields."))
                .andExpect(jsonPath("$.instance").value("/api/accounts/12345678900987/withdrawals"))
                .andExpect(jsonPath("$.errors.lockId").value("Lock ID must be a valid UUID format"))
                .andExpect(jsonPath("$.errors.requestedCurrency").value("Currency must not be null"))
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(withdrawalService);
    }

    @Test
    void withdrawRejectsAnAmountWithMoreThanTwoDecimals() throws Exception {
        WithdrawalRequest request = new WithdrawalRequest(new BigDecimal("100.001"), "Test", CurrencyCode.TRY, null);

        mockMvc.perform(post("/api/accounts/{accountNumber}/withdrawals", "12345678900321")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .header("Idempotency-Key", "1".repeat(32))
                        .with(user("customer@example.com")).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.amount").value("Amount must be a valid decimal number"));

        verifyNoInteractions(withdrawalService);
    }

    @Test
    void withdrawReturnsUnauthorizedWithoutAuthentication() throws Exception {
        String idempotencyKey = "11111111111111111111111111111111";
        String accountNumber = "12345678900987";

        WithdrawalRequest request = new WithdrawalRequest(
                new BigDecimal("1000.00"),
                "Test",
                CurrencyCode.TRY,
                null
        );

        mockMvc.perform(post("/api/accounts/{accountNumber}/withdrawals", accountNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .header("Idempotency-Key", idempotencyKey).with(csrf()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(withdrawalService);
    }

    @Test
    void withdrawReturnsBadRequestWhenIdempotencyKeyHeaderIsMissing() throws Exception {
        String email = "customer@example.com";
        String accountNumber = "12345678900987";

        WithdrawalRequest request = new WithdrawalRequest(
                new BigDecimal("150.00"),
                "Test",
                CurrencyCode.TRY,
                null
        );

        mockMvc.perform(post("/api/accounts/{accountNumber}/withdrawals", accountNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .with(user(email)).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        verifyNoInteractions(withdrawalService);
    }
}
