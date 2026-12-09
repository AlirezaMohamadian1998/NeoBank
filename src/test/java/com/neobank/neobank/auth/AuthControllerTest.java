package com.neobank.neobank.auth;

import com.neobank.neobank.auth.dto.ForgotPasswordRequest;
import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.auth.dto.LoginResponse;
import com.neobank.neobank.auth.dto.ResetPasswordRequest;
import com.neobank.neobank.customer.CustomerService;
import com.neobank.neobank.mail.MailService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AuthController.class)
@Import(SecurityConfig.class)
class AuthControllerTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ObjectMapper objectMapper;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private SessionService sessionService;

    @MockitoBean
    private PasswordVersionService passwordVersionService;

    @MockitoBean
    private CustomerService customerService;

    @MockitoBean
    private LoginLockoutService loginLockoutService;

    @MockitoBean
    private MailService mailService;

    @MockitoBean
    JwtDecoder jwtDecoder;

    private static final String TOKEN_ENDPOINT = "/api/auth/token";

    @Test
    void tokenEndpointReturnsBearerTokenForValidRequestWithoutAuthenticationOrCsrf() throws Exception {
        LoginRequest request = new LoginRequest("customer@example.com", "  raw-password  ");
        LoginResponse response = new LoginResponse("signed-jwt","Bearer", 900);

        given(authService.issueToken(request))
                .willReturn(response);

        mockMvc.perform(post(TOKEN_ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
        )
                .andExpect(status().is(200))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.accessToken").value("signed-jwt"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        verify(authService).issueToken(request);
    }

    @Test
    void tokenEndpointReturnsValidationProblemDetailForInvalidRequestWithoutExposingPassword() throws Exception {
        LoginRequest request = new LoginRequest("not-an-email", "too-long".repeat(20));

        mockMvc.perform(post(TOKEN_ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
        )
                .andExpect(status().is(400))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Validation failed for one or more fields."))
                .andExpect(jsonPath("$.instance").value(TOKEN_ENDPOINT))
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.password").exists())
                .andExpect(content().string(not(containsString(request.password()))));

        verifyNoInteractions(authService);
    }

    @Test
    void passwordResetRequestRejectsAnInvalidEmail() throws Exception {
        mockMvc.perform(post("/api/auth/password-reset-requests").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest("not-an-email"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").exists());

        verifyNoInteractions(customerService);
    }

    @Test
    void passwordResetReturnsProblemDetailForInvalidRequestWithoutExposingPassword() throws Exception {
        mockMvc.perform(post("/api/auth/password-reset").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ResetPasswordRequest(" ", "too-short"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.token").exists())
                .andExpect(jsonPath("$.errors.newPassword").exists())
                .andExpect(content().string(not(containsString("too-short"))));

        verifyNoInteractions(customerService);
    }
}
