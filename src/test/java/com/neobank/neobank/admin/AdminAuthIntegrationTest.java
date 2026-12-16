package com.neobank.neobank.admin;

import com.neobank.neobank.auth.JwtProperties;
import com.neobank.neobank.auth.TokenService;
import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.auth.dto.LoginResponse;
import com.neobank.neobank.customer.dto.StartSignupRequest;
import com.neobank.neobank.shared.KafkaTestContainerConfiguration;
import com.neobank.neobank.shared.MailpitClient;
import com.neobank.neobank.shared.NotificationDelivery;
import com.neobank.neobank.shared.TestContainerConfiguration;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static com.neobank.neobank.support.TestFixtures.signUp;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// A real server port, because without one Boot ignores server.servlet.session.cookie.* for the session cookie
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import({TestContainerConfiguration.class, KafkaTestContainerConfiguration.class})
class AdminAuthIntegrationTest {

    private static final String SESSION_COOKIE = "NEOBANK_SESSION";
    private static final String ADMIN_EMAIL = "admin@neobank.test";
    private static final String ADMIN_PASSWORD = "admin-password-123";
    private static final String CUSTOMER_PASSWORD = "raw-password-123";
    // No admin endpoint exists yet: a 404 here means the request got past security
    private static final String ADMIN_ENDPOINT = "/api/admin/anything";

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
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AdminRepository adminRepository;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private JwtProperties jwtProperties;

    @Test
    void anAdminSessionReachesAdminEndpoints() throws Exception {
        Cookie session = adminSession();

        mockMvc.perform(get(ADMIN_ENDPOINT).cookie(session))
                .andExpect(status().isNotFound());
    }

    @Test
    void anAdminTokenReachesAdminEndpoints() throws Exception {
        mockMvc.perform(get(ADMIN_ENDPOINT).header("Authorization", "Bearer " + adminToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    void anAdminIsRefusedOnCustomerEndpoints() throws Exception {
        mockMvc.perform(get("/api/customers/me").cookie(adminSession()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/accounts").header("Authorization", "Bearer " + adminToken()))
                .andExpect(status().isForbidden());
    }

    @Test
    void aCustomerIsRefusedOnAdminEndpoints() throws Exception {
        String email = newCustomer();

        mockMvc.perform(get(ADMIN_ENDPOINT).cookie(customerSession(email, CUSTOMER_PASSWORD)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ADMIN_ENDPOINT).header("Authorization", "Bearer " + customerToken(email)))
                .andExpect(status().isForbidden());
    }

    @Test
    void withoutASessionOrTokenAdminEndpointsAreUnauthorized() throws Exception {
        mockMvc.perform(get(ADMIN_ENDPOINT))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aCustomerAndAnAdminWithTheSameEmailStayApart() throws Exception {
        signUp(mockMvc, objectMapper, mailpit, notificationDelivery, ADMIN_EMAIL, CUSTOMER_PASSWORD);

        mockMvc.perform(get("/api/customers/me").cookie(customerSession(ADMIN_EMAIL, CUSTOMER_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(ADMIN_EMAIL));
        mockMvc.perform(get(ADMIN_ENDPOINT).cookie(adminSession()))
                .andExpect(status().isNotFound());

        // Each password only opens its own side
        attempt("/api/admin/auth/login", ADMIN_EMAIL, CUSTOMER_PASSWORD).andExpect(status().isUnauthorized());
        attempt("/api/auth/login", ADMIN_EMAIL, ADMIN_PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    void aCustomerEmailCannotLookLikeAnAdminPrincipal() throws Exception {
        mockMvc.perform(post("/api/customers").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new StartSignupRequest("admin:" + ADMIN_EMAIL))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aWrongAdminPasswordIsUnauthorized() throws Exception {
        attempt("/api/admin/auth/login", ADMIN_EMAIL, "wrong-password").andExpect(status().isUnauthorized());
        attempt("/api/admin/auth/token", ADMIN_EMAIL, "wrong-password").andExpect(status().isUnauthorized());
    }

    @Test
    void theFifthFailedAdminLoginLocksItEvenForTheCorrectPassword() throws Exception {
        for (int i = 0; i < 5; i++) {
            attempt("/api/admin/auth/login", ADMIN_EMAIL, "wrong-password").andExpect(status().isUnauthorized());
        }

        attempt("/api/admin/auth/token", ADMIN_EMAIL, ADMIN_PASSWORD).andExpect(status().isUnauthorized());
        Long adminId = adminRepository.findByEmail(ADMIN_EMAIL).orElseThrow().getId();
        assertThat(redisTemplate.hasKey("login-failures:admin:" + adminId)).isTrue();
    }

    @Test
    void anAdminNoLongerInConfigCannotSignIn() throws Exception {
        String formerAdmin = "former-" + UUID.randomUUID() + "@neobank.test";
        jdbcTemplate.update("INSERT INTO admins (email, created_at, updated_at) VALUES (?, now(), now())", formerAdmin);

        attempt("/api/admin/auth/login", formerAdmin, ADMIN_PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    void anAdminTokenFromAnOlderConfigPasswordIsUnauthorized() throws Exception {
        String stale = tokenService.generateAccessToken(
                new UsernamePasswordAuthenticationToken("admin:" + ADMIN_EMAIL, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))),
                12345
        );

        mockMvc.perform(get(ADMIN_ENDPOINT).header("Authorization", "Bearer " + stale))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aCustomerTokenFromBeforeRolesExistedStillWorks() throws Exception {
        String email = newCustomer();
        Long passwordVersion = jdbcTemplate.queryForObject("SELECT password_version FROM customers WHERE email = ?", Long.class, email);
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(jwtProperties.issuer())
                .subject(email)
                .issuedAt(now)
                .expiresAt(now.plus(jwtProperties.accessTokenTtl()))
                .claim("pwv", passwordVersion)
                .build();
        String roleLessToken = jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();

        mockMvc.perform(get("/api/customers/me").header("Authorization", "Bearer " + roleLessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
    }

    private String newCustomer() throws Exception {
        String email = "admin-auth-" + UUID.randomUUID() + "@example.com";
        signUp(mockMvc, objectMapper, mailpit, notificationDelivery, email, CUSTOMER_PASSWORD);
        return email;
    }

    private Cookie adminSession() throws Exception {
        return attempt("/api/admin/auth/login", ADMIN_EMAIL, ADMIN_PASSWORD)
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(SESSION_COOKIE);
    }

    private Cookie customerSession(String email, String password) throws Exception {
        return attempt("/api/auth/login", email, password)
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(SESSION_COOKIE);
    }

    private String adminToken() throws Exception {
        return tokenFrom(attempt("/api/admin/auth/token", ADMIN_EMAIL, ADMIN_PASSWORD));
    }

    private String customerToken(String email) throws Exception {
        return tokenFrom(attempt("/api/auth/token", email, CUSTOMER_PASSWORD));
    }

    private String tokenFrom(ResultActions response) throws Exception {
        String body = response.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readValue(body, LoginResponse.class).accessToken();
    }

    private ResultActions attempt(String path, String email, String password) throws Exception {
        return mockMvc.perform(post(path).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new LoginRequest(email, password))));
    }
}
