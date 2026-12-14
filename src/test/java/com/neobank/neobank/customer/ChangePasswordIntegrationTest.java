package com.neobank.neobank.customer;

import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.auth.dto.LoginResponse;
import com.neobank.neobank.customer.dto.ChangePasswordRequest;
import com.neobank.neobank.shared.MailpitClient;
import com.neobank.neobank.shared.PostgresTestContainerConfiguration;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static com.neobank.neobank.support.TestFixtures.signUp;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// A real server port, because without one Boot ignores server.servlet.session.cookie.* for the session cookie
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import(PostgresTestContainerConfiguration.class)
class ChangePasswordIntegrationTest {

    private static final String SESSION_COOKIE = "NEOBANK_SESSION";
    private static final String CSRF_COOKIE = "XSRF-TOKEN";
    private static final String CSRF_HEADER = "X-XSRF-TOKEN";
    private static final String PASSWORD = "raw-password-123";
    private static final String NEW_PASSWORD = "new-password-456";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MailpitClient mailpit;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    private String email;

    @BeforeEach
    void setUp() throws Exception {
        email = "password-" + UUID.randomUUID() + "@example.com";

        signUp(mockMvc, objectMapper, mailpit, email, PASSWORD);
    }

    @Test
    void changingThePasswordKeepsTheCurrentSessionUnderANewIdAndEndsTheOthers() throws Exception {
        Cookie current = login(PASSWORD);
        Cookie other = login(PASSWORD);

        Cookie rotated = changePassword(new ChangePasswordRequest(PASSWORD, NEW_PASSWORD), current)
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(SESSION_COOKIE);

        assertThat(rotated.getValue()).isNotEqualTo(current.getValue());
        mockMvc.perform(get("/api/customers/me").cookie(rotated))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/customers/me").cookie(current))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/customers/me").cookie(other))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void afterAChangeOnlyTheNewPasswordLogsIn() throws Exception {
        changePassword(new ChangePasswordRequest(PASSWORD, NEW_PASSWORD), login(PASSWORD))
                .andExpect(status().isNoContent());

        loginRequest(PASSWORD).andExpect(status().isUnauthorized());
        loginRequest(NEW_PASSWORD).andExpect(status().isNoContent());
    }

    @Test
    void wrongCurrentPasswordsCountTowardTheLoginLockout() throws Exception {
        Cookie session = login(PASSWORD);

        for (int i = 0; i < 5; i++) {
            changePassword(new ChangePasswordRequest("wrong-password", NEW_PASSWORD), session)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("Current password is incorrect"));
        }

        changePassword(new ChangePasswordRequest(PASSWORD, NEW_PASSWORD), session)
                .andExpect(status().isTooManyRequests());
        mockMvc.perform(get("/api/customers/me").cookie(session))
                .andExpect(status().isOk());
        loginRequest(PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    void aNewPasswordEqualToTheCurrentOneIsRejected() throws Exception {
        changePassword(new ChangePasswordRequest(PASSWORD, PASSWORD), login(PASSWORD))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("New password must differ from the current password"));
    }

    @Test
    void bearerClientsChangingThePasswordEndEverySessionAndTheirOwnToken() throws Exception {
        Cookie session = login(PASSWORD);
        String token = issueToken(PASSWORD);

        mockMvc.perform(withJson(put("/api/customers/me/password"), new ChangePasswordRequest(PASSWORD, NEW_PASSWORD))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/customers/me").cookie(session))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/customers/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void changingThePasswordEndsEarlierTokensButNotLaterOnes() throws Exception {
        String earlierToken = issueToken(PASSWORD);

        changePassword(new ChangePasswordRequest(PASSWORD, NEW_PASSWORD), login(PASSWORD))
                .andExpect(status().isNoContent());
        String laterToken = issueToken(NEW_PASSWORD);

        mockMvc.perform(get("/api/customers/me").header("Authorization", "Bearer " + earlierToken))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/customers/me").header("Authorization", "Bearer " + laterToken))
                .andExpect(status().isOk());
    }

    @Test
    void changingThePasswordStoresTheNewVersionWithTheCustomer() throws Exception {
        changePassword(new ChangePasswordRequest(PASSWORD, NEW_PASSWORD), login(PASSWORD))
                .andExpect(status().isNoContent());

        assertThat(jdbcTemplate.queryForObject("SELECT password_version FROM customers WHERE email = ?", Long.class, email))
                .isEqualTo(1L);
    }

    @Test
    void anEarlierTokenStaysEndedWhenRedisLosesItsData() throws Exception {
        String earlierToken = issueToken(PASSWORD);
        changePassword(new ChangePasswordRequest(PASSWORD, NEW_PASSWORD), login(PASSWORD))
                .andExpect(status().isNoContent());

        redisTemplate.execute((RedisCallback<Void>) connection -> {
            connection.serverCommands().flushDb();
            return null;
        });

        mockMvc.perform(get("/api/customers/me").header("Authorization", "Bearer " + earlierToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void changingThePasswordMailsTheCustomer() throws Exception {
        changePassword(new ChangePasswordRequest(PASSWORD, NEW_PASSWORD), login(PASSWORD))
                .andExpect(status().isNoContent());

        assertThat(mailpit.subjectsSentTo(email)).first().isEqualTo("Your password was changed");
    }

    @Test
    void aFailedPasswordChangedMailStillChangesThePassword() throws Exception {
        Cookie session = login(PASSWORD);

        mailpit.rejectDeliveries();
        try {
            changePassword(new ChangePasswordRequest(PASSWORD, NEW_PASSWORD), session)
                    .andExpect(status().isNoContent());
        } finally {
            mailpit.restoreDeliveries();
        }

        assertThat(mailpit.subjectsSentTo(email)).doesNotContain("Your password was changed");
        loginRequest(NEW_PASSWORD).andExpect(status().isNoContent());
    }

    @Test
    void changingThePasswordWithoutACsrfTokenIsForbidden() throws Exception {
        mockMvc.perform(withJson(put("/api/customers/me/password"), new ChangePasswordRequest(PASSWORD, NEW_PASSWORD))
                        .cookie(login(PASSWORD)))
                .andExpect(status().isForbidden());

        loginRequest(PASSWORD).andExpect(status().isNoContent());
    }

    private ResultActions changePassword(ChangePasswordRequest request, Cookie session) throws Exception {
        return mockMvc.perform(withCsrf(withJson(put("/api/customers/me/password"), request)).cookie(session));
    }

    private String issueToken(String password) throws Exception {
        return objectMapper.readValue(
                mockMvc.perform(withJson(post("/api/auth/token"), new LoginRequest(email, password)))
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
        return mockMvc.perform(withCsrf(withJson(post("/api/auth/login"), new LoginRequest(email, password))));
    }

    // the real XSRF cookie, not csrf(): that post-processor swaps the shared context's CSRF repository for a session one
    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request) throws Exception {
        Cookie csrf = mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(CSRF_COOKIE);
        return request.cookie(csrf).header(CSRF_HEADER, csrf.getValue());
    }

    private MockHttpServletRequestBuilder withJson(MockHttpServletRequestBuilder request, Object body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
    }
}
