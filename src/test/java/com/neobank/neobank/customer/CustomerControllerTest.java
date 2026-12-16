package com.neobank.neobank.customer;

import com.neobank.neobank.auth.SecurityConfig;
import com.neobank.neobank.auth.SessionService;
import com.neobank.neobank.customer.dto.ChangePasswordRequest;
import com.neobank.neobank.customer.dto.CompleteSignupRequest;
import com.neobank.neobank.customer.dto.CustomerResponse;
import com.neobank.neobank.customer.dto.StartSignupRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import com.neobank.neobank.auth.PasswordVersionService;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(CustomerController.class)
@Import(SecurityConfig.class)
class CustomerControllerTest {

    private static final String SIGNUP_ENDPOINT = "/api/customers";
    private static final String SIGNUP_COMPLETION_ENDPOINT = "/api/customers/signup-completion";
    private static final String CURRENT_CUSTOMER_ENDPOINT = "/api/customers/me";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private CustomerService customerService;

    @MockitoBean
    private SessionService sessionService;

    @MockitoBean
    private PasswordVersionService passwordVersionService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void startingSignupAcceptsAValidEmailWithoutAuthentication() throws Exception {
        mockMvc.perform(post(SIGNUP_ENDPOINT).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new StartSignupRequest("customer@example.com"))))
                .andExpect(status().isAccepted())
                .andExpect(content().string(""));

        verify(customerService).startSignup("customer@example.com");
    }

    @Test
    void startingSignupRejectsAnInvalidEmail() throws Exception {
        mockMvc.perform(post(SIGNUP_ENDPOINT).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new StartSignupRequest("not-an-email"))))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.instance").value(SIGNUP_ENDPOINT))
                .andExpect(jsonPath("$.errors.email").exists());

        verifyNoInteractions(customerService);
    }

    @Test
    void completingSignupReturnsTheCreatedCustomerWithoutAuthentication() throws Exception {
        CompleteSignupRequest request = new CompleteSignupRequest("link-token", "raw-password-123", "Ada Lovelace");
        CustomerResponse response = new CustomerResponse(
                "customer@example.com",
                "Ada Lovelace",
                Instant.parse("2026-08-09T12:00:00Z")
        );

        given(customerService.completeSignup(request)).willReturn(response);

        mockMvc.perform(post(SIGNUP_COMPLETION_ENDPOINT).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.email").value(response.email()))
                .andExpect(jsonPath("$.fullName").value(response.fullName()))
                .andExpect(jsonPath("$.createdAt").value(response.createdAt().toString()))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void completingSignupReturnsProblemDetailForInvalidRequestWithoutExposingPassword() throws Exception {
        String rawPassword = "too-short";
        CompleteSignupRequest request = new CompleteSignupRequest(" ", rawPassword, " ");

        mockMvc.perform(post(SIGNUP_COMPLETION_ENDPOINT).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors.token").exists())
                .andExpect(jsonPath("$.errors.password").exists())
                .andExpect(jsonPath("$.errors.fullName").exists())
                .andExpect(content().string(not(containsString(rawPassword))));

        verifyNoInteractions(customerService);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Ada\nLovelace",
            "Ada Lovelace. Verify your account at http://example.com",
            "<b>Ada</b>",
            "Ada Lovelace 2",
            "Ada\tLovelace",
            "neobank.com",
            "Support. neobank-help.com",
            "J.R.Smith"
    })
    void completingSignupRejectsAFullNameThatCouldInjectTextIntoEmails(String fullName) throws Exception {
        CompleteSignupRequest request = new CompleteSignupRequest("link-token", "raw-password-123", fullName);

        mockMvc.perform(post(SIGNUP_COMPLETION_ENDPOINT).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.fullName").value("Full name may only contain letters, spaces, apostrophes, hyphens and dots, and a dot must be followed by a space"));

        verifyNoInteractions(customerService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"José Ñúñez", "Mary-Jane O'Neil", "Zoë D’Arcy", "Dr. Ada Lovelace", "J. R. Smith", "Martin Luther King Jr.", "محمد رضا", "李小龙"})
    void completingSignupAcceptsNamesInAnyScriptWithCommonPunctuation(String fullName) throws Exception {
        CompleteSignupRequest request = new CompleteSignupRequest("link-token", "raw-password-123", fullName);
        given(customerService.completeSignup(request))
                .willReturn(new CustomerResponse("customer@example.com", fullName, Instant.parse("2026-08-09T12:00:00Z")));

        mockMvc.perform(post(SIGNUP_COMPLETION_ENDPOINT).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());
    }

    @Test
    void getCurrentCustomerReturnsUnauthorizedWithoutAuthentication() throws Exception {
        mockMvc.perform(get(CURRENT_CUSTOMER_ENDPOINT))
                .andExpect(status().is(401));

        verifyNoInteractions(customerService);
    }

    @Test
    void getCurrentCustomerReturnsProfileForAuthenticatedJwt() throws Exception {
        String email = "customer@example.com";

        CustomerResponse response = new CustomerResponse(
                "customer@example.com",
                "Ada Lovelace",
                Instant.parse("2026-08-09T12:00:00Z")
        );

        given(customerService.getCurrentCustomer(email))
                .willReturn(response);

        mockMvc.perform(get(CURRENT_CUSTOMER_ENDPOINT)
                        .with(user(email))
        )
                .andExpect(status().is(200))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.fullName").value("Ada Lovelace"))
                .andExpect(jsonPath("$.createdAt").value(response.createdAt().toString()))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        verify(customerService).getCurrentCustomer(email);
    }

    @Test
    void changePasswordReturnsProblemDetailForInvalidRequestWithoutExposingPasswords() throws Exception {
        ChangePasswordRequest request = new ChangePasswordRequest(" ", "too-short");

        mockMvc.perform(put("/api/customers/me/password")
                        .with(user("customer@example.com")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.currentPassword").exists())
                .andExpect(jsonPath("$.errors.newPassword").exists())
                .andExpect(content().string(not(containsString("too-short"))));

        verifyNoInteractions(customerService);
        verify(sessionService, never()).revokeOtherSessions(any(), any());
    }

}
