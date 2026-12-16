package com.neobank.neobank.auth;

import com.neobank.neobank.auth.dto.ForgotPasswordRequest;
import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.auth.dto.ResetPasswordRequest;
import com.neobank.neobank.customer.dto.CompleteSignupRequest;
import com.neobank.neobank.customer.dto.StartSignupRequest;
import com.neobank.neobank.shared.KafkaTestContainerConfiguration;
import com.neobank.neobank.shared.MailpitClient;
import com.neobank.neobank.shared.NotificationDelivery;
import com.neobank.neobank.shared.TestContainerConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.UUID;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static com.neobank.neobank.support.TestFixtures.signUp;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "security.ip-rate-limit.login.max-requests=3",
        "security.ip-rate-limit.registration.max-requests=3",
        "security.ip-rate-limit.password-reset.max-requests=3"
})
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import({TestContainerConfiguration.class, KafkaTestContainerConfiguration.class})
class IpRateLimitIntegrationTest {

    private static final String PASSWORD = "raw-password-123";
    private static final String WRONG_PASSWORD = "wrong-password";
    private static final String IP = "203.0.113.10";
    private static final String OTHER_IP = "203.0.113.20";
    private static final long WINDOW_SECONDS = 60;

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
        email = "rate-limit-" + UUID.randomUUID() + "@example.com";

        signUp(mockMvc, objectMapper, mailpit, notificationDelivery, email, PASSWORD);
    }

    @Test
    void aLoginOverTheLimitIsRejectedWithRetryAfter() throws Exception {
        for (int i = 0; i < 3; i++) {
            login("/api/auth/login", IP, WRONG_PASSWORD).andExpect(status().isUnauthorized());
        }

        login("/api/auth/login", IP, WRONG_PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, matchesPattern("[1-9]|[1-5][0-9]|60")))
                .andExpect(jsonPath("$.title").value("Too many requests"))
                .andExpect(jsonPath("$.detail").value("Too many requests from this address, try again later"))
                .andExpect(jsonPath("$.instance").value("/api/auth/login"));
    }

    @Test
    void successfulLoginsCountTowardsTheLimit() throws Exception {
        for (int i = 0; i < 3; i++) {
            login("/api/auth/login", IP, PASSWORD).andExpect(status().isNoContent());
        }

        login("/api/auth/login", IP, PASSWORD).andExpect(status().isTooManyRequests());
    }

    @Test
    void sessionAndTokenLoginsShareTheCounter() throws Exception {
        login("/api/auth/login", IP, PASSWORD).andExpect(status().isNoContent());
        login("/api/auth/token", IP, PASSWORD).andExpect(status().isOk());
        login("/api/auth/login", IP, PASSWORD).andExpect(status().isNoContent());

        login("/api/auth/token", IP, PASSWORD).andExpect(status().isTooManyRequests());
    }

    @Test
    void adminSignInsShareTheLoginCounter() throws Exception {
        // The customer's email is no Admin, so these are refused, but each one still counts
        login("/api/admin/auth/login", IP, PASSWORD).andExpect(status().isUnauthorized());
        login("/api/admin/auth/token", IP, PASSWORD).andExpect(status().isUnauthorized());
        login("/api/auth/login", IP, PASSWORD).andExpect(status().isNoContent());

        login("/api/admin/auth/login", IP, PASSWORD).andExpect(status().isTooManyRequests());
    }

    @Test
    void anotherAddressIsNotLimited() throws Exception {
        for (int i = 0; i < 4; i++) {
            login("/api/auth/login", IP, PASSWORD);
        }

        login("/api/auth/login", OTHER_IP, PASSWORD).andExpect(status().isNoContent());
    }

    @Test
    void addressesInOneIpv6Slash64ShareTheCounter() throws Exception {
        login("/api/auth/login", "2001:db8:1:2::1", PASSWORD).andExpect(status().isNoContent());
        login("/api/auth/login", "2001:db8:1:2::2", PASSWORD).andExpect(status().isNoContent());
        login("/api/auth/login", "2001:db8:1:2:ffff::3", PASSWORD).andExpect(status().isNoContent());

        login("/api/auth/login", "2001:db8:1:2::4", PASSWORD).andExpect(status().isTooManyRequests());
        login("/api/auth/login", "2001:db8:1:3::1", PASSWORD).andExpect(status().isNoContent());
    }

    @Test
    void rejectedRequestsDoNotCountTowardsTheLoginLockout() throws Exception {
        for (int i = 0; i < 3; i++) {
            login("/api/auth/login", IP, WRONG_PASSWORD).andExpect(status().isUnauthorized());
        }
        for (int i = 0; i < 5; i++) {
            login("/api/auth/login", IP, WRONG_PASSWORD).andExpect(status().isTooManyRequests());
        }

        login("/api/auth/login", OTHER_IP, PASSWORD).andExpect(status().isNoContent());
    }

    @Test
    void theWindowStartsAtTheFirstRequestAndIsNotExtended() throws Exception {
        String key = "ip-rate:login:" + IP;
        login("/api/auth/login", IP, PASSWORD);
        assertThat(redisTemplate.getExpire(key)).isBetween(1L, WINDOW_SECONDS);

        redisTemplate.expire(key, Duration.ofSeconds(10));
        for (int i = 0; i < 5; i++) {
            login("/api/auth/login", IP, PASSWORD);
        }

        assertThat(redisTemplate.getExpire(key)).isBetween(1L, 10L);
        login("/api/auth/login", IP, PASSWORD)
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, matchesPattern("([1-9]|10)")));
    }

    @Test
    void aRegistrationOverTheLimitIsRejected() throws Exception {
        for (int i = 0; i < 3; i++) {
            register(IP).andExpect(status().isAccepted());
        }

        register(IP)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.instance").value("/api/customers"));
        register(OTHER_IP).andExpect(status().isAccepted());
    }

    @Test
    void registrationsAndLoginsHaveSeparateCounters() throws Exception {
        for (int i = 0; i < 3; i++) {
            register(IP).andExpect(status().isAccepted());
        }

        for (int i = 0; i < 3; i++) {
            login("/api/auth/login", IP, PASSWORD).andExpect(status().isNoContent());
        }
    }

    @Test
    void signupCompletionsCountTowardsTheRegistrationLimit() throws Exception {
        for (int i = 0; i < 3; i++) {
            completeSignup(IP).andExpect(status().isBadRequest());
        }

        completeSignup(IP).andExpect(status().isTooManyRequests());
        register(IP).andExpect(status().isTooManyRequests());
    }

    @Test
    void passwordResetRequestsAndResetsShareALimitSeparateFromLogins() throws Exception {
        for (int i = 0; i < 2; i++) {
            requestReset(IP).andExpect(status().isAccepted());
        }
        resetPassword(IP).andExpect(status().isBadRequest());

        requestReset(IP)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
        resetPassword(IP).andExpect(status().isTooManyRequests());
        login("/api/auth/login", IP, PASSWORD).andExpect(status().isNoContent());
    }

    private ResultActions completeSignup(String clientIp) throws Exception {
        return mockMvc.perform(post("/api/customers/signup-completion").with(csrf())
                .with(remoteAddress(clientIp))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new CompleteSignupRequest("unknown-token", PASSWORD, "Ada Lovelace"))));
    }

    private ResultActions requestReset(String clientIp) throws Exception {
        return mockMvc.perform(post("/api/auth/password-reset-requests").with(csrf())
                .with(remoteAddress(clientIp))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new ForgotPasswordRequest("unknown-" + UUID.randomUUID() + "@example.com"))));
    }

    private ResultActions resetPassword(String clientIp) throws Exception {
        return mockMvc.perform(post("/api/auth/password-reset").with(csrf())
                .with(remoteAddress(clientIp))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new ResetPasswordRequest("unknown-token", PASSWORD))));
    }

    private static RequestPostProcessor remoteAddress(String clientIp) {
        return request -> {
            request.setRemoteAddr(clientIp);
            return request;
        };
    }

    private ResultActions register(String clientIp) throws Exception {
        return mockMvc.perform(post("/api/customers").with(csrf())
                .with(request -> {
                    request.setRemoteAddr(clientIp);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(
                        new StartSignupRequest("rate-limit-" + UUID.randomUUID() + "@example.com"))));
    }

    private ResultActions login(String endpoint, String clientIp, String password) throws Exception {
        return mockMvc.perform(post(endpoint).with(csrf())
                .with(request -> {
                    request.setRemoteAddr(clientIp);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new LoginRequest(email, password))));
    }
}
