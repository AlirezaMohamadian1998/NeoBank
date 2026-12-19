package com.neobank.neobank.account;

import com.neobank.neobank.account.dto.AccountResponse;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.account.dto.CreateAccountRequest;
import com.neobank.neobank.auth.SecurityConfig;
import com.neobank.neobank.shared.money.CurrencyCode;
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
import java.util.List;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AccountController.class)
@Import(SecurityConfig.class)
class AccountControllerTest {
    private static final String ACCOUNT_ENDPOINT = "/api/accounts";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private AccountService accountService;

    @MockitoBean
    private AccountClosingService accountClosingService;

    @MockitoBean
    private PasswordVersionService passwordVersionService;


    @MockitoBean

    private SessionService sessionService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void createAccountReturnsCreatedAccountForAuthenticatedJwt() throws Exception {
        CreateAccountRequest request = new CreateAccountRequest(
                "  Private Account  ",
                AccountType.CURRENT,
                CurrencyCode.TRY
        );

        AccountResponse response = new AccountResponse(
                "12345678900987",
                request.name().trim(),
                request.accountType(),
                LedgerAccountStatus.ACTIVE,
                request.currency(),
                BigDecimal.ZERO.setScale(2),
                BigDecimal.ZERO.setScale(2),
                Instant.parse("2026-08-12T12:00:00Z"),
                null,
                null,
                null
        );

        String email = "customer@example.com";

        given(accountService.createAccount(request, email))
                .willReturn(response);

        mockMvc.perform(post(ACCOUNT_ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .with(user(email)).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.name").value("Private Account"))
                .andExpect(jsonPath("$.accountNumber").value("12345678900987"))
                .andExpect(jsonPath("$.accountType").value(AccountType.CURRENT.name()))
                .andExpect(jsonPath("$.currency").value(CurrencyCode.TRY.name()))
                .andExpect(jsonPath("$.balance").value(0.00))
                .andExpect(jsonPath("$.createdAt").value("2026-08-12T12:00:00Z"))
                .andExpect(jsonPath("$.closedAt").doesNotExist())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.customer").doesNotExist())
                .andExpect(jsonPath("$.version").doesNotExist());

        verify(accountService).createAccount(request, email);
    }

    @Test
    void createAccountReturnsUnauthorizedWithoutAuthentication() throws Exception {
        CreateAccountRequest request = new CreateAccountRequest(
                "Private Account",
                AccountType.CURRENT,
                CurrencyCode.TRY
        );

        mockMvc.perform(post(ACCOUNT_ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)).with(csrf()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(accountService);
    }

    @Test
    void createAccountReturnsProblemDetailForInvalidRequest() throws Exception {
        CreateAccountRequest request = new CreateAccountRequest(
                "Private Account".repeat(10),
                null,
                null
        );

        mockMvc.perform(post(ACCOUNT_ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .with(user("customer@example.com")).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.detail").value("Validation failed for one or more fields."))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.instance").value(ACCOUNT_ENDPOINT))
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.accountType").exists())
                .andExpect(jsonPath("$.errors.currency").exists());

        verifyNoInteractions(accountService);
    }

    @Test
    void getCurrentCustomerAccountsReturnsAccountsForAuthenticatedJwt() throws Exception {
        String email = "customer@example.com";

        AccountResponse response1 = new AccountResponse(
                "12345678900987",
                "Private Account",
                AccountType.CURRENT,
                LedgerAccountStatus.ACTIVE,
                CurrencyCode.TRY,
                BigDecimal.ZERO.setScale(2),
                BigDecimal.ZERO.setScale(2),
                Instant.parse("2026-08-12T12:00:00Z"),
                null,
                null,
                null
        );

        AccountResponse response2 = new AccountResponse(
                "98765432101234",
                "Saving Account",
                AccountType.SAVINGS,
                LedgerAccountStatus.ACTIVE,
                CurrencyCode.USD,
                BigDecimal.ZERO.setScale(2),
                BigDecimal.ZERO.setScale(2),
                Instant.parse("2026-08-12T12:00:00Z"),
                null,
                null,
                null
        );

        given(accountService.getCurrentCustomerAccounts(email))
                .willReturn(List.of(response1, response2));

        mockMvc.perform(get(ACCOUNT_ENDPOINT)
                        .with(user(email)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.size()").value(2))
                .andExpect(jsonPath("$").isArray())
                .andExpect(content().json(objectMapper.writeValueAsString(List.of(response1, response2))))
                .andExpect(jsonPath("$[*].version").doesNotHaveJsonPath())
                .andExpect(jsonPath("$[*].customer").doesNotHaveJsonPath())
                .andExpect(jsonPath("$[*].id").doesNotHaveJsonPath());

        verify(accountService).getCurrentCustomerAccounts(email);
    }

    @Test
    void getCurrentCustomerAccountReturnsOwnedAccountForAuthenticatedJwt() throws Exception {
        String email = "customer@example.com";

        AccountResponse response = new AccountResponse(
                "12345678900987",
                "Private Account",
                AccountType.CURRENT,
                LedgerAccountStatus.ACTIVE,
                CurrencyCode.TRY,
                BigDecimal.ZERO.setScale(2),
                BigDecimal.ZERO.setScale(2),
                Instant.parse("2026-08-12T12:00:00Z"),
                null,
                null,
                null
        );

        given(accountService.getCurrentCustomerAccount(response.accountNumber(), email))
                .willReturn(response);

        mockMvc.perform(get(ACCOUNT_ENDPOINT + "/{accountNumber}", response.accountNumber())
                        .with(user(email)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json(objectMapper.writeValueAsString(response)))
                .andExpect(jsonPath("$.version").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.id").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.customer").doesNotHaveJsonPath());

        verify(accountService).getCurrentCustomerAccount(response.accountNumber(), email);
    }
}
