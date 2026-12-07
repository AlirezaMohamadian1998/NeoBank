package com.neobank.neobank.auth;

import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.customer.CustomerRepository;
import com.neobank.neobank.customer.dto.RegisterCustomerRequest;
import com.neobank.neobank.shared.MySqlTestContainerConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atMost;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import(MySqlTestContainerConfiguration.class)
class LoginLockoutIntegrationTest {

    private static final String PASSWORD = "raw-password-123";
    private static final String WRONG_PASSWORD = "wrong-password";
    private static final long LOCK_SECONDS = 15 * 60;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private CustomerRepository customerRepository;

    @MockitoSpyBean
    private PasswordEncoder passwordEncoder;

    private String email;

    @BeforeEach
    void setUp() throws Exception {
        email = "lockout-" + UUID.randomUUID() + "@example.com";

        mockMvc.perform(post("/api/customers").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterCustomerRequest(email, PASSWORD, "Ada Lovelace"))))
                .andExpect(status().isCreated());
    }

    @Test
    void theFifthFailedLoginLocksTheAccountEvenForTheCorrectPassword() throws Exception {
        failLogins("/api/auth/login", email, 4);
        assertThat(redisTemplate.opsForValue().get(failuresKey(email))).isEqualTo("4");

        failLogins("/api/auth/login", email, 1);

        attempt("/api/auth/login", email, PASSWORD)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid email or password."));
    }

    @Test
    void failedLoginsWhileLockedDoNotExtendTheLock() throws Exception {
        failLogins("/api/auth/login", email, 5);
        redisTemplate.expire(failuresKey(email), Duration.ofSeconds(60));

        failLogins("/api/auth/login", email, 3);

        assertThat(redisTemplate.getExpire(failuresKey(email))).isBetween(1L, 60L);
    }

    @Test
    void parallelLoginsCheckThePasswordNoMoreOftenThanTheLimit() throws Exception {
        clearInvocations(passwordEncoder);
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(20)) {
            List<Future<Integer>> statuses = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                statuses.add(executor.submit(() -> {
                    start.await();
                    return attempt("/api/auth/login", email, WRONG_PASSWORD).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> status : statuses) {
                assertThat(status.get()).isEqualTo(401);
            }
        }

        verify(passwordEncoder, atMost(5)).matches(any(), any());
        attempt("/api/auth/login", email, PASSWORD)
                .andExpect(status().isUnauthorized());
    }

    @Test
    void sessionAndTokenLoginsShareTheFailureCounter() throws Exception {
        failLogins("/api/auth/login", email, 3);
        failLogins("/api/auth/token", email, 2);

        attempt("/api/auth/token", email, PASSWORD)
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aSuccessfulLoginResetsTheFailureCounter() throws Exception {
        failLogins("/api/auth/login", email, 4);
        attempt("/api/auth/login", email, PASSWORD)
                .andExpect(status().isNoContent());

        failLogins("/api/auth/login", email, 4);

        attempt("/api/auth/login", email, PASSWORD)
                .andExpect(status().isNoContent());
    }

    @Test
    void differentlyCasedEmailsCountTowardsTheSameLock() throws Exception {
        failLogins("/api/auth/login", email.toUpperCase(), 5);

        attempt("/api/auth/login", email, PASSWORD)
                .andExpect(status().isUnauthorized());
    }

    @Test
    void accentedSpellingsOfTheEmailCountTowardsTheSameLock() throws Exception {
        String accented = email.replaceFirst("lockout", "lóckóut");
        attempt("/api/auth/login", accented, PASSWORD)
                .andExpect(status().isNoContent());

        failLogins("/api/auth/login", accented, 3);
        failLogins("/api/auth/login", email, 2);

        attempt("/api/auth/login", email, PASSWORD)
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unknownEmailsGetTheSameAnswerButCreateNoKey() throws Exception {
        String unknownEmail = "unknown-" + email;
        int keysBefore = redisTemplate.keys("login-failures:*").size();

        for (int i = 0; i < 6; i++) {
            attempt("/api/auth/login", unknownEmail, WRONG_PASSWORD)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail").value("Invalid email or password."));
        }

        assertThat(redisTemplate.keys("login-failures:*")).hasSize(keysBefore);
    }

    @Test
    void theCounterExpiresWithinTheLockDuration() throws Exception {
        failLogins("/api/auth/login", email, 1);
        assertThat(redisTemplate.getExpire(failuresKey(email))).isBetween(1L, LOCK_SECONDS);

        failLogins("/api/auth/login", email, 4);
        assertThat(redisTemplate.getExpire(failuresKey(email))).isBetween(1L, LOCK_SECONDS);
    }

    private void failLogins(String endpoint, String loginEmail, int times) throws Exception {
        for (int i = 0; i < times; i++) {
            attempt(endpoint, loginEmail, WRONG_PASSWORD)
                    .andExpect(status().isUnauthorized());
        }
    }

    private ResultActions attempt(String endpoint, String loginEmail, String password) throws Exception {
        return mockMvc.perform(post(endpoint).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new LoginRequest(loginEmail, password))));
    }

    private String failuresKey(String loginEmail) {
        return "login-failures:" + customerRepository.findByEmail(loginEmail).orElseThrow().getId();
    }
}
