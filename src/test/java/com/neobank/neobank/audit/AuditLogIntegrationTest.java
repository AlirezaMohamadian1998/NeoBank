package com.neobank.neobank.audit;

import com.neobank.neobank.admin.AdminRepository;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerRepository;
import com.neobank.neobank.auth.SessionService;
import com.neobank.neobank.auth.dto.ForgotPasswordRequest;
import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.auth.dto.ResetPasswordRequest;
import com.neobank.neobank.customer.dto.ChangePasswordRequest;
import com.neobank.neobank.shared.KafkaTestContainerConfiguration;
import com.neobank.neobank.shared.MailpitClient;
import com.neobank.neobank.shared.NotificationDelivery;
import com.neobank.neobank.shared.TestContainerConfiguration;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static com.neobank.neobank.support.TestFixtures.signUp;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import({TestContainerConfiguration.class, KafkaTestContainerConfiguration.class})
class AuditLogIntegrationTest {

    private static final String SESSION_COOKIE = "NEOBANK_SESSION";
    private static final String PASSWORD = "raw-password-123";
    private static final String NEW_PASSWORD = "new-password-456";
    private static final String ADMIN_EMAIL = "admin@neobank.test";
    private static final String ADMIN_PASSWORD = "admin-password-123";
    private static final String USER_AGENT = "AuditTest/1.0";
    private static final RequestPostProcessor ADMIN = user("admin:" + ADMIN_EMAIL).roles("ADMIN");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MailpitClient mailpit;

    @Autowired
    private NotificationDelivery notificationDelivery;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private AdminRepository adminRepository;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private CustomerRepository customerRepository;

    @LocalServerPort
    private int port;

    private String email;

    @BeforeEach
    void setUp() throws Exception {
        email = "audit-" + UUID.randomUUID() + "@example.com";
        signUp(mockMvc, objectMapper, mailpit, notificationDelivery, email, PASSWORD);
    }

    @Test
    void aSessionSignInAndSignOutAreRecordedWithTheSessionIpAndUserAgent() throws Exception {
        Cookie session = login(email, PASSWORD, "/api/auth/login");

        mockMvc.perform(post("/api/auth/logout").with(csrf()).cookie(session))
                .andExpect(status().isNoContent());

        String sessionId = publicId(session);
        assertThat(customerEvents()).containsExactly(
                Map.of("event_type", "SIGN_IN", "target_type", "SESSION", "target_reference", sessionId),
                Map.of("event_type", "SIGN_OUT", "target_type", "SESSION", "target_reference", sessionId)
        );
        assertThat(jdbcTemplate.queryForMap(
                "SELECT e.ip, e.user_agent FROM audit_events e JOIN customers c ON c.id = e.customer_id WHERE c.email = ? LIMIT 1", email
        )).containsEntry("ip", "127.0.0.1").containsEntry("user_agent", USER_AGENT);
    }

    @Test
    void theIpIsTheClientAddressTheTrustedProxyForwarded() {
        // Through a real connection, since Tomcat reads X-Forwarded-For before MockMvc would see the request;
        // the leftmost address is client-supplied and must be ignored
        RestClient.create("http://localhost:" + port).post()
                .uri("/api/auth/token")
                .header("X-Forwarded-For", "198.51.100.1, 203.0.113.7")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new LoginRequest(email, PASSWORD))
                .retrieve()
                .toBodilessEntity();

        assertThat(jdbcTemplate.queryForObject(
                "SELECT e.ip FROM audit_events e JOIN customers c ON c.id = e.customer_id WHERE c.email = ?", String.class, email
        )).isEqualTo("203.0.113.7");
    }

    @Test
    void theIpIsTheVisitorsWhenTheWebAppsProxySendsItsSecret() {
        // The visitor, the web app's proxy, then the public proxy in front of the server, which Tomcat takes as the client
        RestClient.create("http://localhost:" + port).post()
                .uri("/api/auth/token")
                .header("X-Proxy-Secret", "test-proxy-secret")
                .header("X-Forwarded-For", "203.0.113.7, 198.51.100.1, 104.23.124.53")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new LoginRequest(email, PASSWORD))
                .retrieve()
                .toBodilessEntity();

        assertThat(jdbcTemplate.queryForObject(
                "SELECT e.ip FROM audit_events e JOIN customers c ON c.id = e.customer_id WHERE c.email = ?", String.class, email
        )).isEqualTo("203.0.113.7");
    }

    @Test
    void aTokenSignInIsRecordedWithoutASession() throws Exception {
        signIn("/api/auth/token", email, PASSWORD).andExpect(status().isOk());

        assertThat(customerEventTypes()).containsExactly("SIGN_IN");
        assertThat(customerEvents().getFirst()).containsEntry("target_type", null);
    }

    @Test
    void wrongPasswordsAreRecordedAndTheFifthStartsTheLoginLockout() throws Exception {
        for (int i = 0; i < 5; i++) {
            signIn("/api/auth/login", email, "wrong-password").andExpect(status().isUnauthorized());
        }
        signIn("/api/auth/login", email, PASSWORD).andExpect(status().isUnauthorized());

        assertThat(customerEventTypes()).containsExactly(
                "SIGN_IN_FAILED", "SIGN_IN_FAILED", "SIGN_IN_FAILED", "SIGN_IN_FAILED", "SIGN_IN_FAILED",
                "LOGIN_LOCKOUT_STARTED"
        );
    }

    @Test
    void signInsWithAnUnknownEmailRecordNothing() throws Exception {
        long before = eventCount();

        signIn("/api/auth/login", "unknown-" + UUID.randomUUID() + "@example.com", PASSWORD)
                .andExpect(status().isUnauthorized());

        assertThat(eventCount()).isEqualTo(before);
    }

    @Test
    void aPasswordChangeAndAPasswordResetAreRecorded() throws Exception {
        Cookie session = login(email, PASSWORD, "/api/auth/login");
        mockMvc.perform(put("/api/customers/me/password").with(csrf()).cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChangePasswordRequest(PASSWORD, NEW_PASSWORD))))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/auth/password-reset-requests").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest(email))))
                .andExpect(status().isAccepted());
        notificationDelivery.deliverEventsFor(email);
        mockMvc.perform(post("/api/auth/password-reset").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ResetPasswordRequest(mailpit.latestLinkToken(email), PASSWORD))))
                .andExpect(status().isNoContent());

        // The reset ends every session, so the one still open is recorded as revoked
        assertThat(customerEventTypes()).containsExactly("SIGN_IN", "PASSWORD_CHANGED", "PASSWORD_RESET", "SESSION_REVOKED");
    }

    @Test
    void revokingASessionIsRecordedWithThatSession() throws Exception {
        Cookie current = login(email, PASSWORD, "/api/auth/login");
        Cookie other = login(email, PASSWORD, "/api/auth/login");

        mockMvc.perform(delete("/api/auth/sessions/" + publicId(other)).with(csrf()).cookie(current))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/auth/sessions/" + publicId(current)).with(csrf()).cookie(current))
                .andExpect(status().isNoContent());

        assertThat(customerEvents()).filteredOn(event -> event.get("event_type").equals("SESSION_REVOKED"))
                .extracting(event -> event.get("target_reference"))
                .containsExactly(publicId(other), publicId(current));
    }

    @Test
    void endingEveryOtherSessionRecordsEachOne() throws Exception {
        Cookie current = login(email, PASSWORD, "/api/auth/login");
        Cookie first = login(email, PASSWORD, "/api/auth/login");
        Cookie second = login(email, PASSWORD, "/api/auth/login");

        mockMvc.perform(delete("/api/auth/sessions").with(csrf()).cookie(current))
                .andExpect(status().isNoContent());

        assertThat(customerEvents()).filteredOn(event -> event.get("event_type").equals("SESSION_REVOKED"))
                .extracting(event -> event.get("target_reference"))
                .containsExactlyInAnyOrder(publicId(first), publicId(second));
    }

    @Test
    void anAdminsSignInsAndSignOutAreRecordedWithTheAdminAsActor() throws Exception {
        // Other test classes in this context may leave the shared Admin locked out
        redisTemplate.delete("login-failures:admin:" + adminRepository.findByEmail(ADMIN_EMAIL).orElseThrow().getId());
        long lastId = lastEventId();

        signIn("/api/admin/auth/login", ADMIN_EMAIL, "wrong-password").andExpect(status().isUnauthorized());
        Cookie session = login(ADMIN_EMAIL, ADMIN_PASSWORD, "/api/admin/auth/login");
        mockMvc.perform(post("/api/auth/logout").with(csrf()).cookie(session))
                .andExpect(status().isNoContent());

        assertThat(jdbcTemplate.queryForList(
                "SELECT e.event_type FROM audit_events e JOIN admins a ON a.id = e.admin_id WHERE a.email = ? AND e.id > ? ORDER BY e.id",
                String.class, ADMIN_EMAIL, lastId
        )).containsExactly("SIGN_IN_FAILED", "SIGN_IN", "SIGN_OUT");
    }

    @Test
    void aCustomerReadsTheirOwnAuditLogNewestFirst() throws Exception {
        Cookie session = login(email, PASSWORD, "/api/auth/login");
        auditLogService.recordChange(email, AuditEventType.CARD_STATUS_CHANGED, AuditTargetType.DEBIT_CARD, "2".repeat(32), "ACTIVE", "FROZEN");

        mockMvc.perform(get("/api/customers/me/audit-events").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].eventType").value("CARD_STATUS_CHANGED"))
                .andExpect(jsonPath("$.content[0].targetType").value("DEBIT_CARD"))
                .andExpect(jsonPath("$.content[0].details.from").value("ACTIVE"))
                .andExpect(jsonPath("$.content[0].details.to").value("FROZEN"))
                .andExpect(jsonPath("$.content[1].eventType").value("SIGN_IN"))
                .andExpect(jsonPath("$.content[1].targetReference").value(publicId(session)))
                .andExpect(jsonPath("$.content[1].ip").value("127.0.0.1"))
                .andExpect(jsonPath("$.content[1].userAgent").value(USER_AGENT))
                .andExpect(jsonPath("$.content[1].details").isEmpty());
    }

    @Test
    void aCreditAccountAuditEventIsStoredAndReturned() throws Exception {
        Cookie session = login(email, PASSWORD, "/api/auth/login");
        auditLogService.record(email, AuditEventType.CREDIT_ACCOUNT_CLOSED, AuditTargetType.CREDIT_ACCOUNT, "12345678901234");

        mockMvc.perform(get("/api/customers/me/audit-events").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].eventType").value("CREDIT_ACCOUNT_CLOSED"))
                .andExpect(jsonPath("$.content[0].targetType").value("CREDIT_ACCOUNT"))
                .andExpect(jsonPath("$.content[0].targetReference").value("12345678901234"));
    }

    @Test
    void anotherCustomersAndAnAdminsEventsAreNotShown() throws Exception {
        String otherEmail = "audit-other-" + UUID.randomUUID() + "@example.com";
        signUp(mockMvc, objectMapper, mailpit, notificationDelivery, otherEmail, PASSWORD);
        login(otherEmail, PASSWORD, "/api/auth/login");
        auditLogService.record("admin:" + ADMIN_EMAIL, AuditEventType.SIGN_IN, null, null);
        Cookie session = login(email, PASSWORD, "/api/auth/login");

        mockMvc.perform(get("/api/customers/me/audit-events").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].targetReference").value(publicId(session)));
    }

    @Test
    void theAuditLogIsPagedAndIgnoresASort() throws Exception {
        Cookie session = login(email, PASSWORD, "/api/auth/login");
        auditLogService.record(email, AuditEventType.PASSWORD_CHANGED, null, null);
        auditLogService.record(email, AuditEventType.PASSWORD_RESET, null, null);

        mockMvc.perform(get("/api/customers/me/audit-events").param("size", "2").param("sort", "createdAt,asc").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].eventType").value("PASSWORD_RESET"))
                .andExpect(jsonPath("$.content[1].eventType").value("PASSWORD_CHANGED"));
    }

    @Test
    void outOfRangePagingFallsBackToTheFirstPageAndTheAllowedSizes() throws Exception {
        Cookie session = login(email, PASSWORD, "/api/auth/login");

        mockMvc.perform(get("/api/customers/me/audit-events").param("page", "-1").param("size", "0").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.number").value(0))
                .andExpect(jsonPath("$.page.size").value(20));
        mockMvc.perform(get("/api/customers/me/audit-events").param("size", "-1").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.size").value(20));
        mockMvc.perform(get("/api/customers/me/audit-events").param("size", "101").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.size").value(100));
    }

    @Test
    void anAdminCannotReadTheCustomerAuditLog() throws Exception {
        redisTemplate.delete("login-failures:admin:" + adminRepository.findByEmail(ADMIN_EMAIL).orElseThrow().getId());
        Cookie adminSession = login(ADMIN_EMAIL, ADMIN_PASSWORD, "/api/admin/auth/login");

        mockMvc.perform(get("/api/customers/me/audit-events").cookie(adminSession))
                .andExpect(status().isForbidden());
    }

    @Test
    void anAdminReadsACustomersEventsAndTheAdminViewsAboutThem() throws Exception {
        login(email, PASSWORD, "/api/auth/login");
        Customer customer = customerRepository.findByEmail(email).orElseThrow();
        auditLogService.recordAdminView(
                "admin:" + ADMIN_EMAIL, customer, AuditEventType.RECORD_VIEWED, AuditTargetType.CUSTOMER, customer.getCustomerReference(), null);

        mockMvc.perform(get("/api/admin/audit-events").param("customerReference", customer.getCustomerReference()).with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].eventType").value("RECORD_VIEWED"))
                .andExpect(jsonPath("$.content[0].adminEmail").value(ADMIN_EMAIL))
                .andExpect(jsonPath("$.content[0].subjectCustomerReference").value(customer.getCustomerReference()))
                .andExpect(jsonPath("$.content[0].customerReference").doesNotExist())
                .andExpect(jsonPath("$.content[1].eventType").value("SIGN_IN"))
                .andExpect(jsonPath("$.content[1].customerReference").value(customer.getCustomerReference()))
                .andExpect(jsonPath("$.content[1].adminEmail").doesNotExist());

        mockMvc.perform(get("/api/admin/audit-events")
                        .param("customerReference", customer.getCustomerReference())
                        .param("eventType", "RECORDS_SEARCHED")
                        .param("adminEmail", ADMIN_EMAIL)
                        .with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].targetType").value("AUDIT_EVENT"))
                .andExpect(jsonPath("$.content[0].details.customerReference").value(customer.getCustomerReference()));
    }

    @Test
    void aCustomerSeesNoneOfTheAdminOnlyFields() throws Exception {
        Cookie session = login(email, PASSWORD, "/api/auth/login");

        mockMvc.perform(get("/api/customers/me/audit-events").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].customerReference").doesNotExist())
                .andExpect(jsonPath("$.content[0].adminEmail").doesNotExist())
                .andExpect(jsonPath("$.content[0].subjectCustomerReference").doesNotExist());
    }

    @Test
    void searchingForAnUnknownCustomerIsNotFoundAndRecordsNothing() throws Exception {
        long eventsBefore = eventCount();

        mockMvc.perform(get("/api/admin/audit-events").param("customerReference", "f".repeat(32)).with(ADMIN))
                .andExpect(status().isNotFound());

        assertThat(eventCount()).isEqualTo(eventsBefore);
    }

    @Test
    void aCustomerCannotSearchTheWholeAuditLog() throws Exception {
        Cookie session = login(email, PASSWORD, "/api/auth/login");

        mockMvc.perform(get("/api/admin/audit-events").cookie(session))
                .andExpect(status().isForbidden());
    }

    private List<Map<String, Object>> customerEvents() {
        return jdbcTemplate.queryForList(
                "SELECT e.event_type, e.target_type, e.target_reference FROM audit_events e "
                        + "JOIN customers c ON c.id = e.customer_id WHERE c.email = ? ORDER BY e.id",
                email
        );
    }

    private List<String> customerEventTypes() {
        return customerEvents().stream().map(event -> (String) event.get("event_type")).toList();
    }

    private long eventCount() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM audit_events", Long.class);
    }

    private long lastEventId() {
        return jdbcTemplate.queryForObject("SELECT COALESCE(MAX(id), 0) FROM audit_events", Long.class);
    }

    private Cookie login(String loginEmail, String password, String path) throws Exception {
        return signIn(path, loginEmail, password)
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(SESSION_COOKIE);
    }

    private ResultActions signIn(String path, String loginEmail, String password) throws Exception {
        return mockMvc.perform(post(path).with(csrf())
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new LoginRequest(loginEmail, password))));
    }

    // The cookie holds the Base64 of the raw session id
    private static String publicId(Cookie session) {
        return SessionService.publicId(new String(Base64.getDecoder().decode(session.getValue()), StandardCharsets.UTF_8));
    }
}
