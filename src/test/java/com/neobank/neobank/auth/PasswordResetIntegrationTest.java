package com.neobank.neobank.auth;

import com.neobank.neobank.auth.dto.ForgotPasswordRequest;
import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.auth.dto.LoginResponse;
import com.neobank.neobank.auth.dto.ResetPasswordRequest;
import com.neobank.neobank.customer.dto.ChangePasswordRequest;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.shared.KafkaTestContainerConfiguration;
import com.neobank.neobank.shared.MailpitClient;
import com.neobank.neobank.shared.NotificationDelivery;
import com.neobank.neobank.shared.PostgresTestContainerConfiguration;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static com.neobank.neobank.support.TestFixtures.clearMailCooldowns;
import static com.neobank.neobank.support.TestFixtures.csrf;
import static com.neobank.neobank.support.TestFixtures.signUp;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// A real server port, because without one Boot ignores server.servlet.session.cookie.* for the session cookie
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import({PostgresTestContainerConfiguration.class, KafkaTestContainerConfiguration.class})
class PasswordResetIntegrationTest {

    private static final String SESSION_COOKIE = "NEOBANK_SESSION";
    private static final String PASSWORD = "raw-password-123";
    private static final String NEW_PASSWORD = "new-password-456";
    private static final String RESET_LINK_SUBJECT = "Reset your NeoBank password";
    private static final String PASSWORD_CHANGED_SUBJECT = "Your password was changed";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MailpitClient mailpit;

    @Autowired
    private NotificationDelivery notificationDelivery;

    @Autowired
    private StringRedisTemplate redisTemplate;

    private String email;

    @BeforeEach
    void setUp() throws Exception {
        email = "reset-" + UUID.randomUUID() + "@example.com";
        signUp(mockMvc, objectMapper, mailpit, notificationDelivery, email, PASSWORD);
    }

    @Test
    void anUnknownEmailGetsTheSameAnswerAndNoMail() throws Exception {
        String unknownEmail = "unknown-" + UUID.randomUUID() + "@example.com";

        requestReset(unknownEmail)
                .andExpect(status().isAccepted())
                .andExpect(content().string(""));

        assertThat(mailpit.subjectsSentTo(unknownEmail)).isEmpty();
    }

    @Test
    void aCustomerAskingInADifferentCaseGetsAResetLink() throws Exception {
        requestReset(email.toUpperCase())
                .andExpect(status().isAccepted())
                .andExpect(content().string(""));

        assertThat(mailpit.subjectsSentTo(email)).first().isEqualTo(RESET_LINK_SUBJECT);
    }

    @Test
    void afterAResetOnlyTheNewPasswordLogsInAndTheCustomerIsTold() throws Exception {
        resetPassword(resetToken(), NEW_PASSWORD).andExpect(status().isNoContent());

        loginRequest(PASSWORD).andExpect(status().isUnauthorized());
        loginRequest(NEW_PASSWORD).andExpect(status().isNoContent());
        assertThat(mailpit.subjectsSentTo(email)).first().isEqualTo(PASSWORD_CHANGED_SUBJECT);
    }

    @Test
    void aResetEndsEverySessionAndBearerToken() throws Exception {
        Cookie session = login(PASSWORD);
        String token = issueToken(PASSWORD);

        resetPassword(resetToken(), NEW_PASSWORD).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/customers/me").cookie(session))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/customers/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aResetEndsTheLoginLockout() throws Exception {
        for (int i = 0; i < 5; i++) {
            loginRequest("wrong-password").andExpect(status().isUnauthorized());
        }
        loginRequest(PASSWORD).andExpect(status().isUnauthorized());

        resetPassword(resetToken(), NEW_PASSWORD).andExpect(status().isNoContent());

        loginRequest(NEW_PASSWORD).andExpect(status().isNoContent());
    }

    @Test
    void aResetLinkWorksOnlyOnce() throws Exception {
        String token = resetToken();

        resetPassword(token, NEW_PASSWORD).andExpect(status().isNoContent());

        resetPassword(token, "another-password-789")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid reset link"))
                .andExpect(jsonPath("$.detail").value("Reset link is invalid or expired"));
    }

    @Test
    void aResetLinkStopsWorkingAfterAPasswordChange() throws Exception {
        String token = resetToken();

        mockMvc.perform(put("/api/customers/me/password").with(csrf())
                        .cookie(login(PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChangePasswordRequest(PASSWORD, NEW_PASSWORD))))
                .andExpect(status().isNoContent());

        resetPassword(token, "another-password-789")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid reset link"));
        loginRequest(NEW_PASSWORD).andExpect(status().isNoContent());
    }

    @Test
    void aResetEndsTheOtherResetLinks() throws Exception {
        String firstToken = resetToken();
        clearMailCooldowns(redisTemplate, email);
        String secondToken = resetToken();

        resetPassword(secondToken, NEW_PASSWORD).andExpect(status().isNoContent());

        resetPassword(firstToken, "another-password-789")
                .andExpect(status().isBadRequest());
    }

    @Test
    void aSecondResetRequestWithinTheCooldownSendsNothingButGetsTheSameAnswer() throws Exception {
        requestReset(email).andExpect(status().isAccepted());

        requestReset(email)
                .andExpect(status().isAccepted())
                .andExpect(content().string(""));

        assertThat(mailpit.subjectsSentTo(email)).filteredOn(RESET_LINK_SUBJECT::equals).hasSize(1);
    }

    @Test
    void anInvalidResetKeepsTheLinkUsable() throws Exception {
        String token = resetToken();

        resetPassword(token, "too-short").andExpect(status().isBadRequest());

        resetPassword(token, NEW_PASSWORD).andExpect(status().isNoContent());
    }

    @Test
    void resettingWithoutACsrfTokenIsForbidden() throws Exception {
        mockMvc.perform(post("/api/auth/password-reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ResetPasswordRequest(resetToken(), NEW_PASSWORD))))
                .andExpect(status().isForbidden());

        loginRequest(PASSWORD).andExpect(status().isNoContent());
    }

    private String resetToken() throws Exception {
        requestReset(email).andExpect(status().isAccepted());
        return mailpit.latestLinkToken(email);
    }

    private ResultActions requestReset(String resetEmail) throws Exception {
        ResultActions result = mockMvc.perform(post("/api/auth/password-reset-requests").with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new ForgotPasswordRequest(resetEmail))));
        notificationDelivery.deliverEventsFor(Customer.normalizeEmail(resetEmail));
        return result;
    }

    private ResultActions resetPassword(String token, String newPassword) throws Exception {
        ResultActions result = mockMvc.perform(post("/api/auth/password-reset").with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new ResetPasswordRequest(token, newPassword))));
        notificationDelivery.deliverEventsFor(email);
        return result;
    }

    private String issueToken(String password) throws Exception {
        return objectMapper.readValue(
                mockMvc.perform(post("/api/auth/token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new LoginRequest(email, password))))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(),
                LoginResponse.class
        ).accessToken();
    }

    private Cookie login(String password) throws Exception {
        return loginRequest(password)
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(SESSION_COOKIE);
    }

    private ResultActions loginRequest(String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login").with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new LoginRequest(email, password))));
    }
}
