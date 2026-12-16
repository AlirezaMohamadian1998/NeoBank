package com.neobank.neobank.auth;

import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.shared.KafkaTestContainerConfiguration;
import com.neobank.neobank.shared.MailpitClient;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.NotificationDelivery;
import com.neobank.neobank.shared.TestContainerConfiguration;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.session.data.redis.RedisIndexedSessionRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static com.neobank.neobank.support.TestFixtures.signUp;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// A real server port, because without one Boot ignores server.servlet.session.cookie.* for the session cookie
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import({TestContainerConfiguration.class, KafkaTestContainerConfiguration.class, MutableClockConfiguration.class})
class SessionLifetimeIntegrationTest {

    private static final String SESSION_COOKIE = "NEOBANK_SESSION";
    private static final String PASSWORD = "raw-password-123";
    private static final Duration MAX_LIFETIME = Duration.ofHours(12);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MailpitClient mailpit;

    @Autowired
    private NotificationDelivery notificationDelivery;

    @Autowired
    private MutableClock clock;

    @Autowired
    private RedisIndexedSessionRepository sessionRepository;

    private String email;

    @BeforeEach
    void setUp() throws Exception {
        email = "lifetime-" + UUID.randomUUID() + "@example.com";
        signUp(mockMvc, objectMapper, mailpit, notificationDelivery, email, PASSWORD);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void anActiveSessionEndsAtItsMaximumLifetime() throws Exception {
        Cookie session = login(null);

        clock.advance(MAX_LIFETIME.minusMinutes(1));
        mockMvc.perform(get("/api/customers/me").cookie(session)).andExpect(status().isOk());

        clock.advance(Duration.ofMinutes(1));
        mockMvc.perform(get("/api/customers/me").cookie(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void signingInAgainOnTheSameSessionRestartsItsLifetime() throws Exception {
        Cookie first = login(null);
        clock.advance(MAX_LIFETIME.minusHours(1));

        Cookie second = login(first);
        clock.advance(Duration.ofHours(2));

        mockMvc.perform(get("/api/customers/me").cookie(second)).andExpect(status().isOk());
    }

    @Test
    void aSessionFromBeforeTheLifetimeExistedCountsFromItsNextRequest() throws Exception {
        Cookie session = login(null);
        var stored = sessionRepository.findById(sessionId(session));
        stored.removeAttribute(SessionService.SIGNED_IN_AT_ATTRIBUTE);
        sessionRepository.save(stored);
        clock.advance(Duration.ofHours(20));

        mockMvc.perform(get("/api/customers/me").cookie(session)).andExpect(status().isOk());

        clock.advance(MAX_LIFETIME);
        mockMvc.perform(get("/api/customers/me").cookie(session)).andExpect(status().isUnauthorized());
    }

    private Cookie login(Cookie existingSession) throws Exception {
        var request = post("/api/auth/login").with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new LoginRequest(email, PASSWORD)));
        if (existingSession != null) {
            request.cookie(existingSession);
        }
        return mockMvc.perform(request)
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(SESSION_COOKIE);
    }

    private static String sessionId(Cookie session) {
        return new String(Base64.getDecoder().decode(session.getValue()), StandardCharsets.UTF_8);
    }
}
