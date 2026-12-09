package com.neobank.neobank.customer;

import com.neobank.neobank.auth.SecurityConfig;
import com.neobank.neobank.auth.SessionService;
import com.neobank.neobank.customer.dto.ChangePasswordRequest;
import com.neobank.neobank.customer.dto.CustomerResponse;
import com.neobank.neobank.customer.dto.RegisterCustomerRequest;
import com.neobank.neobank.mail.MailService;
import org.junit.jupiter.api.Test;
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

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(CustomerController.class)
@Import(SecurityConfig.class)
class CustomerControllerTest {

    private static final String REGISTRATION_ENDPOINT = "/api/customers";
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

    @MockitoBean
    private MailService mailService;

    @Test
    void registerReturnsCreatedCustomerForValidRequestWithoutAuthentication() throws Exception {
        RegisterCustomerRequest request = new RegisterCustomerRequest(
                "customer@example.com",
                "raw-password-123",
                "Ada Lovelace"
        );
        CustomerResponse response = new CustomerResponse(
                "customer@example.com",
                "Ada Lovelace",
                Instant.parse("2026-08-09T12:00:00Z")
        );

        given(customerService.register(request)).willReturn(response);

        mockMvc.perform(post(REGISTRATION_ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.email").value(response.email()))
                .andExpect(jsonPath("$.fullName").value(response.fullName()))
                .andExpect(jsonPath("$.createdAt").value(response.createdAt().toString()))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        verify(customerService).register(request);
    }

    @Test
    void registerReturnsProblemDetailForInvalidRequestWithoutExposingPassword() throws Exception {
        String rawPassword = "too-short";
        RegisterCustomerRequest request = new RegisterCustomerRequest(
                "not-an-email",
                rawPassword,
                " "
        );

        mockMvc.perform(post(REGISTRATION_ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Validation failed for one or more fields."))
                .andExpect(jsonPath("$.instance").value(REGISTRATION_ENDPOINT))
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.password").exists())
                .andExpect(jsonPath("$.errors.fullName").exists())
                .andExpect(content().string(not(containsString(rawPassword))));

        verifyNoInteractions(customerService);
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

        verifyNoInteractions(customerService, sessionService);
    }

}
