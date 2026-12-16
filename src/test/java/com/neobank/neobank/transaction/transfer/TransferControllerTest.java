package com.neobank.neobank.transaction.transfer;

import com.neobank.neobank.auth.SecurityConfig;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionType;
import com.neobank.neobank.transaction.transfer.dto.TransferRequest;
import com.neobank.neobank.transaction.transfer.dto.TransferResponse;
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

@WebMvcTest(TransferController.class)
@Import(SecurityConfig.class)
class TransferControllerTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TransferService transferService;

    @MockitoBean
    private PasswordVersionService passwordVersionService;


    @MockitoBean

    private SessionService sessionService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void transferReturnsCreatedTransactionForAuthenticatedJwt() throws Exception {
        String idempotencyKey = "11111111111111111111111111111111";
        String email = "source@example.com";
        String sourceAccountNumber = "98765432100123";
        String targetAccountNumber = "12345678900987";

        TransferRequest request = new TransferRequest(
                new BigDecimal("1000.00"),
                targetAccountNumber,
                "Test",
                CurrencyCode.TRY,
                null
        );

        TransferResponse response = new TransferResponse(
                "7f3c8a21d9e64b5fa2c17e9084bd6a31",
                "8f3c8a21d9e64b5fa2c17e9084bd6a32",
                TransactionType.TRANSFER,
                sourceAccountNumber,
                targetAccountNumber,
                request.amount(),
                new BigDecimal("1000.00"),
                CurrencyCode.TRY,
                request.note(),
                Instant.parse("2026-08-15T12:00:00Z")
        );

        given(transferService.transfer(request, sourceAccountNumber, email, idempotencyKey))
                .willReturn(response);

        mockMvc.perform(post("/api/accounts/{source}/transfers", sourceAccountNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .header("Idempotency-Key", idempotencyKey)
                        .with(user(email)).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.transactionReference").value(response.transactionReference()))
                .andExpect(jsonPath("$.sourceEntryReference").value(response.sourceEntryReference()))
                .andExpect(jsonPath("$.transactionType").value(response.transactionType().name()))
                .andExpect(jsonPath("$.sourceAccountNumber").value(response.sourceAccountNumber()))
                .andExpect(jsonPath("$.destinationAccountNumber").value(response.destinationAccountNumber()))
                .andExpect(jsonPath("$.amount").value(response.amount().doubleValue()))
                .andExpect(jsonPath("$.sourceBalanceAfter").value(response.sourceBalanceAfter().doubleValue()))
                .andExpect(jsonPath("$.currency").value(response.currency().name()))
                .andExpect(jsonPath("$.note").value(response.note()))
                .andExpect(jsonPath("$.createdAt").value(response.createdAt().toString()))
                .andExpect(jsonPath("$.id").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.version").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.account").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.customer").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.ledgerAccount").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.ledgerAccountId").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.ledgerAccountReference").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.entries").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.destinationEntryReference").doesNotHaveJsonPath());

        verify(transferService).transfer(request, sourceAccountNumber, email, idempotencyKey);
    }

    @Test
    void transferReturnsValidationProblemForInvalidRequest() throws Exception {
        String idempotencyKey = "11111111111111111111111111111111";
        String email = "source@example.com";
        String sourceAccountNumber = "98765432100123";
        String targetAccountNumber = "12345678900987";

        TransferRequest request = new TransferRequest(
                new BigDecimal("1000.000"),
                targetAccountNumber.repeat(2),
                "Test".repeat(100),
                null,
                ""
        );

        mockMvc.perform(post("/api/accounts/{source}/transfers", sourceAccountNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .header("Idempotency-Key", idempotencyKey)
                        .with(user(email)).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.detail").value("Validation failed for one or more fields."))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.instance").value("/api/accounts/98765432100123/transfers"))
                .andExpect(jsonPath("$.errors.amount").value("Amount must be a valid decimal number"))
                .andExpect(jsonPath("$.errors.destinationAccountNumber").value("Account number must be exactly 14 digits"))
                .andExpect(jsonPath("$.errors.note").value("Note must not exceed 255 characters"))
                .andExpect(jsonPath("$.errors.currency").value("Currency cannot be null"))
                .andExpect(jsonPath("$.errors.lockId").value("Lock ID must be a valid UUID format"));

        verifyNoInteractions(transferService);
    }

    @Test
    void transferReturnsUnauthorizedWithoutAuthentication() throws Exception {
        String idempotencyKey = "11111111111111111111111111111111";
        String sourceAccountNumber = "98765432100123";
        String targetAccountNumber = "12345678900987";

        TransferRequest request = new TransferRequest(
                new BigDecimal("1000.00"),
                targetAccountNumber,
                "Test",
                CurrencyCode.TRY,
                null
        );

        mockMvc.perform(post("/api/accounts/{source}/transfers", sourceAccountNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", idempotencyKey)
                        .content(objectMapper.writeValueAsString(request)).with(csrf()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(transferService);
    }

    @Test
    void transferReturnsBadRequestWhenIdempotencyKeyHeaderIsMissing() throws Exception {
        String email = "source@example.com";
        String sourceAccountNumber = "98765432100123";
        String targetAccountNumber = "12345678900987";

        TransferRequest request = new TransferRequest(
                new BigDecimal("1000.00"),
                targetAccountNumber,
                "Test",
                CurrencyCode.TRY,
                null
        );

        mockMvc.perform(post("/api/accounts/{accountNumber}/transfers", sourceAccountNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .with(user(email)).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        verifyNoInteractions(transferService);
    }
}
