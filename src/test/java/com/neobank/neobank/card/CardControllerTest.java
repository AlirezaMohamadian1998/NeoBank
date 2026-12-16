package com.neobank.neobank.card;

import com.neobank.neobank.auth.SecurityConfig;
import com.neobank.neobank.card.dto.CardTransactionFilter;
import com.neobank.neobank.card.payment.CardPaymentService;
import com.neobank.neobank.card.payment.dto.CardPurchaseRequest;
import com.neobank.neobank.card.payment.CardAuthorizationStatus;
import com.neobank.neobank.card.payment.dto.CardAuthorizationResponse;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import com.neobank.neobank.auth.PasswordVersionService;
import com.neobank.neobank.auth.SessionService;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(CardController.class)
@Import(SecurityConfig.class)
class CardControllerTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CardPaymentService cardPaymentService;

    @MockitoBean
    private CardTransactionService cardTransactionService;

    @MockitoBean
    private PasswordVersionService passwordVersionService;


    @MockitoBean

    private SessionService sessionService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void authorizePaymentReturnsCreatedPurchaseForAuthenticatedJwt() throws Exception {
        String idempotencyKey = "1".repeat(32);
        String email = "customer@example.com";
        String cardReference = "2".repeat(32);

        CardPurchaseRequest request = new CardPurchaseRequest(
                "98".repeat(7),
                CurrencyCode.USD,
                new BigDecimal("100.00"),
                "Test",
                "Test merchant"
        );

        CardAuthorizationResponse response = new CardAuthorizationResponse(
                "6".repeat(32),
                CardAuthorizationStatus.AUTHORIZED,
                EntryDirection.DEBIT,
                request.amount(),
                CurrencyCode.USD,
                new BigDecimal("4000.00"),
                CurrencyCode.TRY,
                request.merchantName(),
                "1234",
                cardReference,
                "12".repeat(7),
                Instant.parse("2026-09-23T12:00:00Z"),
                Instant.parse("2026-09-30T12:00:00Z"),
                null,
                null,
                false
        );

        given(cardPaymentService.authorizePayment(cardReference, request, idempotencyKey, email))
                .willReturn(response);

        authorizePayment(cardReference, request, idempotencyKey, email)
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.authorizationReference").value(response.authorizationReference()))
                .andExpect(jsonPath("$.status").value("AUTHORIZED"))
                .andExpect(jsonPath("$.amount").value(100.00))
                .andExpect(jsonPath("$.currency").value(CurrencyCode.USD.name()))
                .andExpect(jsonPath("$.heldAmount").value(4000.00))
                .andExpect(jsonPath("$.heldCurrency").value(CurrencyCode.TRY.name()))
                .andExpect(jsonPath("$.merchantName").value(response.merchantName()))
                .andExpect(jsonPath("$.cardLastFourDigits").value(response.cardLastFourDigits()))
                .andExpect(jsonPath("$.cardReference").value(cardReference))
                .andExpect(jsonPath("$.linkedAccountNumber").value(response.linkedAccountNumber()))
                .andExpect(jsonPath("$.authorizedAt").value(response.authorizedAt().toString()))
                .andExpect(jsonPath("$.expiresAt").value(response.expiresAt().toString()))
                .andExpect(jsonPath("$.purchaseReference").isEmpty());

        verify(cardPaymentService).authorizePayment(cardReference, request, idempotencyKey, email);
    }

    @Test
    void authorizePaymentAcceptsExternalMerchantWithoutAccountNumberAndNote() throws Exception {
        String idempotencyKey = "1".repeat(32);
        String email = "customer@example.com";
        String cardReference = "2".repeat(32);

        CardPurchaseRequest request = new CardPurchaseRequest(
                null,
                CurrencyCode.TRY,
                new BigDecimal("250.00"),
                null,
                "Test merchant"
        );

        CardAuthorizationResponse response = new CardAuthorizationResponse(
                "6".repeat(32),
                CardAuthorizationStatus.CAPTURED,
                EntryDirection.DEBIT,
                request.amount(),
                CurrencyCode.TRY,
                request.amount(),
                CurrencyCode.TRY,
                request.merchantName(),
                "1234",
                cardReference,
                "12".repeat(7),
                Instant.parse("2026-09-23T12:00:00Z"),
                Instant.parse("2026-09-30T12:00:00Z"),
                request.amount(),
                "7".repeat(32),
                false
        );

        given(cardPaymentService.authorizePayment(cardReference, request, idempotencyKey, email))
                .willReturn(response);

        authorizePayment(cardReference, request, idempotencyKey, email)
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value("CAPTURED"))
                .andExpect(jsonPath("$.purchaseReference").value(response.purchaseReference()));

        verify(cardPaymentService).authorizePayment(cardReference, request, idempotencyKey, email);
    }

    @Test
    void authorizePaymentReturnsValidationProblemForInvalidRequest() throws Exception {
        String idempotencyKey = "1".repeat(32);
        String email = "customer@example.com";
        String cardReference = "2".repeat(32);

        CardPurchaseRequest request = new CardPurchaseRequest(
                "123",
                null,
                new BigDecimal("100.001"),
                " ",
                ""
        );

        authorizePayment(cardReference, request, idempotencyKey, email)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.detail").value("Validation failed for one or more fields."))
                .andExpect(jsonPath("$.instance").value("/api/cards/%s/payments".formatted(cardReference)))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors.merchantAccountNumber").value("Account number must be 14 digits"))
                .andExpect(jsonPath("$.errors.currency").value("Currency cannot be null"))
                .andExpect(jsonPath("$.errors.amount").value("Amount must be a valid decimal number"))
                .andExpect(jsonPath("$.errors.note").value("Note must not be blank"))
                .andExpect(jsonPath("$.errors.merchantName").value("Merchant name must not be null or blank"));

        verifyNoInteractions(cardPaymentService);
    }

    @Test
    void authorizePaymentRejectsInvalidCardReference() throws Exception {
        String idempotencyKey = "1".repeat(32);
        String email = "customer@example.com";
        String invalidCardReference = "Z".repeat(32);

        CardPurchaseRequest request = new CardPurchaseRequest(
                "98".repeat(7),
                CurrencyCode.TRY,
                new BigDecimal("100.00"),
                "Test",
                "Test merchant"
        );

        authorizePayment(invalidCardReference, request, idempotencyKey, email)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.instance").value("/api/cards/%s/payments".formatted(invalidCardReference)))
                .andExpect(jsonPath("$.errors.cardReference").value("Card reference must be 32 hexadecimal characters"))
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(cardPaymentService);
    }

    @Test
    void authorizePaymentReturnsUnauthorizedWithoutAuthentication() throws Exception {
        String idempotencyKey = "1".repeat(32);
        String cardReference = "2".repeat(32);

        CardPurchaseRequest request = new CardPurchaseRequest(
                "98".repeat(7),
                CurrencyCode.TRY,
                new BigDecimal("100.00"),
                "Test",
                "Test merchant"
        );

        mockMvc.perform(post("/api/cards/{cardReference}/payments", cardReference)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .header("Idempotency-Key", idempotencyKey).with(csrf()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(cardPaymentService);
    }

    @Test
    void authorizePaymentReturnsBadRequestWhenIdempotencyKeyHeaderIsMissing() throws Exception {
        String email = "customer@example.com";
        String cardReference = "2".repeat(32);

        CardPurchaseRequest request = new CardPurchaseRequest(
                "98".repeat(7),
                CurrencyCode.TRY,
                new BigDecimal("100.00"),
                "Test",
                "Test merchant"
        );

        mockMvc.perform(post("/api/cards/{cardReference}/payments", cardReference)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .with(user(email)).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        verifyNoInteractions(cardPaymentService);
    }

    @Test
    void getTransactionsPassesFilterAndNewestFirstSortByDefault() throws Exception {
        String cardReference = "2".repeat(32);
        ArgumentCaptor<CardTransactionFilter> filterCaptor = ArgumentCaptor.forClass(CardTransactionFilter.class);
        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);

        given(cardTransactionService.getTransactions(any(), any(), any(), any())).willReturn(Page.empty());

        mockMvc.perform(get("/api/cards/{cardReference}/transactions", cardReference)
                        .param("dateFrom", "2026-08-01T00:00:00Z")
                        .param("dateTo", "2026-09-01T00:00:00Z")
                        .with(user("customer@example.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));

        verify(cardTransactionService).getTransactions(
                eq(cardReference), filterCaptor.capture(), eq("customer@example.com"), pageableCaptor.capture());
        assertThat(filterCaptor.getValue())
                .isEqualTo(new CardTransactionFilter(Instant.parse("2026-08-01T00:00:00Z"), Instant.parse("2026-09-01T00:00:00Z")));
        assertThat(pageableCaptor.getValue().getSort()).containsExactly(Sort.Order.desc("createdAt"));
    }

    @Test
    void getTransactionsRejectsDateFromAfterDateTo() throws Exception {
        mockMvc.perform(get("/api/cards/{cardReference}/transactions", "2".repeat(32))
                        .param("dateFrom", "2026-09-01T00:00:00Z")
                        .param("dateTo", "2026-08-01T00:00:00Z")
                        .with(user("customer@example.com")))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(cardTransactionService);
    }

    @Test
    void getTransactionsRejectsInvalidCardReference() throws Exception {
        mockMvc.perform(get("/api/cards/{cardReference}/transactions", "Z".repeat(32))
                        .with(user("customer@example.com")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.cardReference").value("Card reference must be 32 hexadecimal characters"));

        verifyNoInteractions(cardTransactionService);
    }

    private ResultActions authorizePayment(String cardReference, CardPurchaseRequest request, String idempotencyKey, String email) throws Exception {
        return mockMvc.perform(post("/api/cards/{cardReference}/payments", cardReference)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
                .header("Idempotency-Key", idempotencyKey)
                .with(user(email)).with(csrf()));
    }
}
