package com.neobank.neobank.auth;

import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.auth.dto.LoginResponse;
import com.neobank.neobank.customer.dto.StartSignupRequest;
import com.neobank.neobank.shared.KafkaTestContainerConfiguration;
import com.neobank.neobank.shared.MailpitClient;
import com.neobank.neobank.shared.NotificationDelivery;
import com.neobank.neobank.shared.TestContainerConfiguration;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.data.redis.RedisIndexedSessionRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static com.neobank.neobank.support.TestFixtures.signUp;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// A real server port, because without one Boot ignores server.servlet.session.cookie.* for the session cookie
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import({TestContainerConfiguration.class, KafkaTestContainerConfiguration.class})
class AuthSessionIntegrationTest {

    private static final String SESSION_COOKIE = "NEOBANK_SESSION";
    private static final String CSRF_COOKIE = "XSRF-TOKEN";
    private static final String CSRF_HEADER = "X-XSRF-TOKEN";
    private static final String PASSWORD = "raw-password-123";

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

    @Autowired
    private FindByIndexNameSessionRepository<?> sessionRepository;

    @Autowired
    private RedisIndexedSessionRepository redisSessionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JwtProperties jwtProperties;

    private String email;

    @BeforeEach
    void setUp() throws Exception {
        email = "session-" + UUID.randomUUID() + "@example.com";
        signUp(mockMvc, objectMapper, mailpit, notificationDelivery, email, PASSWORD);
    }

    @Test
    void loginStartsASessionThatAuthenticatesLaterRequests() throws Exception {
        Cookie session = login();

        assertThat(session.isHttpOnly()).isTrue();
        assertThat(session.getSecure()).isTrue();
        assertThat(session.getAttribute("SameSite")).isEqualTo("Lax");
        assertThat(redisTemplate.hasKey(sessionKey(session))).isTrue();

        mockMvc.perform(get("/api/customers/me").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void loginWithAWrongPasswordReturnsUnauthorizedWithoutASession() throws Exception {
        mockMvc.perform(withCsrf(post("/api/auth/login"), fetchCsrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, "wrong-password"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid email or password."))
                .andExpect(cookie().doesNotExist(SESSION_COOKIE));
    }

    @Test
    void loginWithoutACsrfTokenIsForbidden() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, PASSWORD))))
                .andExpect(status().isForbidden())
                .andExpect(cookie().doesNotExist(SESSION_COOKIE));
    }

    @Test
    void registrationWithoutACsrfTokenIsForbidden() throws Exception {
        mockMvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new StartSignupRequest("other-" + email))))
                .andExpect(status().isForbidden());
    }

    @Test
    void sessionRequestWithoutACsrfTokenIsForbidden() throws Exception {
        mockMvc.perform(post("/api/accounts")
                        .cookie(login())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void loggingInAgainReplacesTheSessionAndTheCsrfToken() throws Exception {
        Cookie csrf = fetchCsrfCookie();
        Cookie firstSession = login(csrf);

        var response = mockMvc.perform(withCsrf(post("/api/auth/login"), csrf)
                        .cookie(firstSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, PASSWORD))))
                .andExpect(status().isNoContent())
                .andReturn().getResponse();
        Cookie secondSession = response.getCookie(SESSION_COOKIE);

        assertThat(secondSession.getValue()).isNotEqualTo(firstSession.getValue());
        assertThat(response.getCookie(CSRF_COOKIE).getValue()).isNotEqualTo(csrf.getValue());
        mockMvc.perform(get("/api/customers/me").cookie(firstSession))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/customers/me").cookie(secondSession))
                .andExpect(status().isOk());
    }

    @Test
    void logoutEndsTheSession() throws Exception {
        Cookie csrf = fetchCsrfCookie();
        Cookie session = login(csrf);

        mockMvc.perform(withCsrf(post("/api/auth/logout"), csrf).cookie(session))
                .andExpect(status().isNoContent())
                .andExpect(cookie().maxAge(SESSION_COOKIE, 0));

        assertThat(sessionRepository.findById(sessionId(session))).isNull();
        mockMvc.perform(get("/api/customers/me").cookie(session))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void sessionsAreFoundByTheCustomersEmailUntilLogout() throws Exception {
        Cookie csrf = fetchCsrfCookie();
        Cookie session = login(csrf);

        assertThat(sessionRepository.findByPrincipalName(email)).containsOnlyKeys(sessionId(session));

        mockMvc.perform(withCsrf(post("/api/auth/logout"), csrf).cookie(session))
                .andExpect(status().isNoContent());

        assertThat(sessionRepository.findByPrincipalName(email)).isEmpty();
    }

    @Test
    void requestWithoutASessionOrTokenIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/customers/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aBearerTokenSignedWithAnotherSecretIsUnauthorized() throws Exception {
        JwtProperties forgedProperties = new JwtProperties(
                jwtProperties.issuer(), jwtProperties.accessTokenTtl(), "ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA=");
        JwtConfig forgedConfig = new JwtConfig(forgedProperties);
        String forged = new TokenService(forgedProperties, forgedConfig.jwtEncoder(forgedConfig.jwtSecretKey()), Clock.systemUTC())
                .generateAccessToken(new UsernamePasswordAuthenticationToken(email, null, List.of()), 0);

        mockMvc.perform(get("/api/customers/me").header("Authorization", "Bearer " + forged))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void bearerClientsNeedNoCsrfTokenAndGetNoSession() throws Exception {
        String token = issueToken();

        // 400 (validation) instead of 403 shows the request got past security without a CSRF token
        mockMvc.perform(post("/api/accounts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(cookie().doesNotExist(SESSION_COOKIE));
    }

    @Test
    void sessionListShowsTheCurrentSessionFirstThenTheMostRecentlyActive() throws Exception {
        Cookie firefox = loginAs(email, "Firefox");
        Cookie safari = loginAs(email, "Safari");
        Cookie edge = loginAs(email, "Edge");

        mockMvc.perform(get("/api/customers/me").cookie(safari))
                .andExpect(status().isOk());

        String body = mockMvc.perform(get("/api/auth/sessions").cookie(firefox))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].id").value(SessionService.publicId(sessionId(firefox))))
                .andExpect(jsonPath("$[0].userAgent").value("Firefox"))
                .andExpect(jsonPath("$[0].current").value(true))
                .andExpect(jsonPath("$[0].signedInAt").exists())
                .andExpect(jsonPath("$[0].lastActiveAt").exists())
                .andExpect(jsonPath("$[1].userAgent").value("Safari"))
                .andExpect(jsonPath("$[1].current").value(false))
                .andExpect(jsonPath("$[2].userAgent").value("Edge"))
                .andExpect(jsonPath("$[2].current").value(false))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain(sessionId(firefox), sessionId(safari), sessionId(edge));
    }

    @Test
    void bearerClientsSeeTheSessionsWithNoneMarkedCurrent() throws Exception {
        loginAs(email, "Firefox");

        mockMvc.perform(get("/api/auth/sessions").header("Authorization", "Bearer " + issueToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].userAgent").value("Firefox"))
                .andExpect(jsonPath("$[0].current").value(false));
    }

    @Test
    void sessionListLeavesOutOtherCustomersSessions() throws Exception {
        String otherEmail = "other-" + email;
        signUp(mockMvc, objectMapper, mailpit, notificationDelivery, otherEmail, PASSWORD);
        loginAs(otherEmail, "Safari");

        mockMvc.perform(get("/api/auth/sessions").cookie(loginAs(email, "Firefox")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].userAgent").value("Firefox"));
    }

    @Test
    void loggingInAgainWithoutAUserAgentClearsTheEarlierOne() throws Exception {
        Cookie csrf = fetchCsrfCookie();
        Cookie firstSession = mockMvc.perform(withCsrf(post("/api/auth/login"), csrf)
                        .header("User-Agent", "Firefox")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, PASSWORD))))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(SESSION_COOKIE);
        var secondLogin = mockMvc.perform(withCsrf(post("/api/auth/login"), csrf)
                        .cookie(firstSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, PASSWORD))))
                .andExpect(status().isNoContent())
                .andReturn().getResponse();

        mockMvc.perform(get("/api/auth/sessions").cookie(secondLogin.getCookie(SESSION_COOKIE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].userAgent").isEmpty());
    }

    @Test
    void loginKeepsOnlyTheFirst255CharactersOfTheUserAgent() throws Exception {
        mockMvc.perform(get("/api/auth/sessions").cookie(loginAs(email, "a".repeat(300))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].userAgent").value("a".repeat(255)));
    }

    @Test
    void revokingAnotherSessionLogsItOut() throws Exception {
        Cookie csrf = fetchCsrfCookie();
        Cookie current = login(csrf);
        Cookie other = loginAs(email, "Safari");

        mockMvc.perform(withCsrf(delete("/api/auth/sessions/{id}", SessionService.publicId(sessionId(other))), csrf)
                        .cookie(current))
                .andExpect(status().isNoContent());

        assertThat(sessionRepository.findById(sessionId(other))).isNull();
        mockMvc.perform(get("/api/customers/me").cookie(other))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/customers/me").cookie(current))
                .andExpect(status().isOk());
    }

    @Test
    void revokingTheCurrentSessionLogsItOutAndClearsTheCookie() throws Exception {
        Cookie csrf = fetchCsrfCookie();
        Cookie current = login(csrf);

        mockMvc.perform(withCsrf(delete("/api/auth/sessions/{id}", SessionService.publicId(sessionId(current))), csrf)
                        .cookie(current))
                .andExpect(status().isNoContent())
                .andExpect(cookie().maxAge(SESSION_COOKIE, 0));

        assertThat(sessionRepository.findById(sessionId(current))).isNull();
        mockMvc.perform(get("/api/customers/me").cookie(current))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void revokingAnUnknownSessionIsNotFound() throws Exception {
        Cookie csrf = fetchCsrfCookie();
        Cookie current = login(csrf);

        mockMvc.perform(withCsrf(delete("/api/auth/sessions/{id}", SessionService.publicId("unknown")), csrf)
                        .cookie(current))
                .andExpect(status().isNotFound());
    }

    @Test
    void revokingAnotherCustomersSessionIsNotFound() throws Exception {
        String otherEmail = "other-" + email;
        signUp(mockMvc, objectMapper, mailpit, notificationDelivery, otherEmail, PASSWORD);
        Cookie otherCustomersSession = loginAs(otherEmail, "Safari");
        Cookie csrf = fetchCsrfCookie();
        Cookie current = login(csrf);

        mockMvc.perform(withCsrf(delete("/api/auth/sessions/{id}", SessionService.publicId(sessionId(otherCustomersSession))), csrf)
                        .cookie(current))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/customers/me").cookie(otherCustomersSession))
                .andExpect(status().isOk());
    }

    @Test
    void revokingOtherSessionsKeepsOnlyTheCurrentOne() throws Exception {
        Cookie csrf = fetchCsrfCookie();
        Cookie current = login(csrf);
        Cookie safari = loginAs(email, "Safari");
        Cookie edge = loginAs(email, "Edge");

        mockMvc.perform(withCsrf(delete("/api/auth/sessions"), csrf).cookie(current))
                .andExpect(status().isNoContent());

        assertThat(sessionRepository.findByPrincipalName(email)).containsOnlyKeys(sessionId(current));
        mockMvc.perform(get("/api/customers/me").cookie(safari))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/customers/me").cookie(edge))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/customers/me").cookie(current))
                .andExpect(status().isOk());
    }

    @Test
    void bearerClientsRevokingOtherSessionsEndEverySession() throws Exception {
        Cookie firefox = loginAs(email, "Firefox");
        Cookie safari = loginAs(email, "Safari");

        mockMvc.perform(delete("/api/auth/sessions").header("Authorization", "Bearer " + issueToken()))
                .andExpect(status().isNoContent());

        assertThat(sessionRepository.findByPrincipalName(email)).isEmpty();
        mockMvc.perform(get("/api/customers/me").cookie(firefox))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/customers/me").cookie(safari))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void revokingSessionsWithoutACsrfTokenIsForbidden() throws Exception {
        Cookie current = login();
        Cookie other = loginAs(email, "Safari");

        mockMvc.perform(delete("/api/auth/sessions/{id}", SessionService.publicId(sessionId(other))).cookie(current))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/auth/sessions").cookie(current))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/customers/me").cookie(other))
                .andExpect(status().isOk());
    }

    @Test
    void aSixthLoginLogsOutTheLeastRecentlyActiveSession() throws Exception {
        List<Cookie> sessions = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            sessions.add(loginAs(email, "Browser " + i));
        }
        mockMvc.perform(get("/api/customers/me").cookie(sessions.getFirst()))
                .andExpect(status().isOk());

        Cookie sixth = loginAs(email, "Browser 6");

        Cookie leastRecentlyActive = sessions.get(1);
        assertThat(sessionRepository.findByPrincipalName(email))
                .hasSize(5)
                .doesNotContainKey(sessionId(leastRecentlyActive));
        mockMvc.perform(get("/api/customers/me").cookie(leastRecentlyActive))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/customers/me").cookie(sessions.getFirst()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/customers/me").cookie(sixth))
                .andExpect(status().isOk());
    }

    @Test
    void loggingInAgainOnASessionAtTheCapLogsNoOtherSessionOut() throws Exception {
        Cookie csrf = fetchCsrfCookie();
        Cookie reused = login(csrf);
        List<Cookie> others = new ArrayList<>();
        for (int i = 2; i <= 5; i++) {
            others.add(loginAs(email, "Browser " + i));
        }

        Cookie rotated = mockMvc.perform(withCsrf(post("/api/auth/login"), csrf)
                        .cookie(reused)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, PASSWORD))))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(SESSION_COOKIE);

        assertThat(sessionRepository.findByPrincipalName(email)).hasSize(5);
        mockMvc.perform(get("/api/customers/me").cookie(rotated))
                .andExpect(status().isOk());
        for (Cookie other : others) {
            mockMvc.perform(get("/api/customers/me").cookie(other))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void tokenLoginsDoNotCountTowardTheSessionCap() throws Exception {
        List<Cookie> sessions = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            sessions.add(loginAs(email, "Browser " + i));
        }

        issueToken();

        assertThat(sessionRepository.findByPrincipalName(email)).hasSize(5);
        for (Cookie session : sessions) {
            mockMvc.perform(get("/api/customers/me").cookie(session))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void aSessionFromBeforeTheLatestPasswordVersionIsEnded() throws Exception {
        Cookie session = login();

        bumpPasswordVersion();

        mockMvc.perform(get("/api/customers/me").cookie(session))
                .andExpect(status().isUnauthorized());
        assertThat(sessionRepository.findById(sessionId(session))).isNull();
    }

    @Test
    void aSessionEndedByThePasswordVersionCanLogInAgain() throws Exception {
        Cookie csrf = fetchCsrfCookie();
        Cookie staleSession = login(csrf);
        bumpPasswordVersion();

        Cookie newSession = mockMvc.perform(withCsrf(post("/api/auth/login"), csrf)
                        .cookie(staleSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, PASSWORD))))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(SESSION_COOKIE);

        mockMvc.perform(get("/api/customers/me").cookie(newSession))
                .andExpect(status().isOk());
    }

    @Test
    void aSessionWithoutAPasswordVersionKeepsWorkingWhileTheVersionIsZero() throws Exception {
        Cookie session = login();
        var storedSession = redisSessionRepository.findById(sessionId(session));
        storedSession.removeAttribute(PasswordVersionService.SESSION_ATTRIBUTE);
        redisSessionRepository.save(storedSession);

        mockMvc.perform(get("/api/customers/me").cookie(session))
                .andExpect(status().isOk());
    }

    private Cookie loginAs(String customerEmail, String userAgent) throws Exception {
        return mockMvc.perform(withCsrf(post("/api/auth/login"), fetchCsrfCookie())
                        .header("User-Agent", userAgent)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(customerEmail, PASSWORD))))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(SESSION_COOKIE);
    }

    private String issueToken() throws Exception {
        return objectMapper.readValue(
                mockMvc.perform(post("/api/auth/token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new LoginRequest(email, PASSWORD))))
                        .andExpect(status().isOk())
                        .andExpect(cookie().doesNotExist(SESSION_COOKIE))
                        .andReturn().getResponse().getContentAsString(),
                LoginResponse.class
        ).accessToken();
    }

    private Cookie login() throws Exception {
        return login(fetchCsrfCookie());
    }

    private Cookie login(Cookie csrf) throws Exception {
        return mockMvc.perform(withCsrf(post("/api/auth/login"), csrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, PASSWORD))))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(SESSION_COOKIE);
    }

    private Cookie fetchCsrfCookie() throws Exception {
        return mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(CSRF_COOKIE);
    }

    // what a password change does to the version, without changing the password
    private void bumpPasswordVersion() {
        jdbcTemplate.update("UPDATE customers SET password_version = password_version + 1 WHERE email = ?", email);
    }

    private static MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request, Cookie csrf) {
        return request.cookie(csrf).header(CSRF_HEADER, csrf.getValue());
    }

    private static String sessionKey(Cookie session) {
        return "spring:session:sessions:" + sessionId(session);
    }

    private static String sessionId(Cookie session) {
        return new String(Base64.getDecoder().decode(session.getValue()), StandardCharsets.UTF_8);
    }
}
