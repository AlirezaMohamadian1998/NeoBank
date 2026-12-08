package com.neobank.neobank.auth;

import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.auth.dto.LoginResponse;
import com.neobank.neobank.customer.dto.RegisterCustomerRequest;
import com.neobank.neobank.shared.MySqlTestContainerConfiguration;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// A real server port, because without one Boot ignores server.servlet.session.cookie.* for the session cookie
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import(MySqlTestContainerConfiguration.class)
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
    private StringRedisTemplate redisTemplate;

    @Autowired
    private FindByIndexNameSessionRepository<?> sessionRepository;

    private String email;

    @BeforeEach
    void setUp() throws Exception {
        email = "session-" + UUID.randomUUID() + "@example.com";

        mockMvc.perform(withCsrf(post("/api/customers"), fetchCsrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterCustomerRequest(email, PASSWORD, "Ada Lovelace"))))
                .andExpect(status().isCreated());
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
                                new RegisterCustomerRequest("other-" + email, PASSWORD, "Grace Hopper"))))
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
    void bearerClientsNeedNoCsrfTokenAndGetNoSession() throws Exception {
        String token = objectMapper.readValue(
                mockMvc.perform(post("/api/auth/token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new LoginRequest(email, PASSWORD))))
                        .andExpect(status().isOk())
                        .andExpect(cookie().doesNotExist(SESSION_COOKIE))
                        .andReturn().getResponse().getContentAsString(),
                LoginResponse.class
        ).accessToken();

        // 400 (validation) instead of 403 shows the request got past security without a CSRF token
        mockMvc.perform(post("/api/accounts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(cookie().doesNotExist(SESSION_COOKIE));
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
