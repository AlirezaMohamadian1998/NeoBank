package com.neobank.neobank.customer;

import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.customer.dto.StartSignupRequest;
import com.neobank.neobank.shared.KafkaTestContainerConfiguration;
import com.neobank.neobank.shared.MailpitClient;
import com.neobank.neobank.shared.NotificationDelivery;
import com.neobank.neobank.shared.PostgresTestContainerConfiguration;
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
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static com.neobank.neobank.support.TestFixtures.clearMailCooldowns;
import static com.neobank.neobank.support.TestFixtures.csrf;
import static com.neobank.neobank.support.TestFixtures.signUp;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import({PostgresTestContainerConfiguration.class, KafkaTestContainerConfiguration.class})
class CustomerEmailIntegrationTest {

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

    private String email;

    private String accentedEmail;

    @BeforeEach
    void setUp() throws Exception {
        String id = UUID.randomUUID().toString();
        email = "jose-" + id + "@example.com";
        accentedEmail = "josé-" + id + "@example.com";

        signUp(mockMvc, objectMapper, mailpit, notificationDelivery, email, PASSWORD);
    }

    @Test
    void anAccentedSpellingOfAnExistingEmailCanSignUpAsADifferentCustomer() throws Exception {
        signUp(mockMvc, objectMapper, mailpit, notificationDelivery, accentedEmail, PASSWORD);
    }

    @Test
    void aDifferentlyCasedEmailIsStillTheSameCustomer() throws Exception {
        clearMailCooldowns(redisTemplate, email);

        mockMvc.perform(post("/api/customers").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new StartSignupRequest(email.toUpperCase()))))
                .andExpect(status().isAccepted());
        notificationDelivery.deliverEventsFor(email);

        assertThat(mailpit.subjectsSentTo(email)).first().isEqualTo("Someone tried to sign up with your email");
    }

    @Test
    void anAccentedSpellingDoesNotLogIntoTheOtherAccount() throws Exception {
        mockMvc.perform(post("/api/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(accentedEmail, PASSWORD))))
                .andExpect(status().isUnauthorized());
    }
}
