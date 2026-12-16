package com.neobank.neobank.customer;

import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.customer.dto.CompleteSignupRequest;
import com.neobank.neobank.customer.dto.StartSignupRequest;
import com.neobank.neobank.mail.OutgoingMailProperties;
import com.neobank.neobank.shared.KafkaTestContainerConfiguration;
import com.neobank.neobank.shared.MailpitClient;
import com.neobank.neobank.shared.NotificationDelivery;
import com.neobank.neobank.shared.TestContainerConfiguration;
import com.neobank.neobank.shared.email.EmailAddresses;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.mail.MailException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static com.neobank.neobank.support.TestFixtures.clearMailCooldowns;
import static com.neobank.neobank.support.TestFixtures.csrf;
import static com.neobank.neobank.support.TestFixtures.signUp;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import({TestContainerConfiguration.class, KafkaTestContainerConfiguration.class})
class SignupIntegrationTest {

    private static final String PASSWORD = "raw-password-123";
    private static final String SIGNUP_LINK_SUBJECT = "Finish signing up to NeoBank";
    private static final String SIGNUP_ATTEMPT_SUBJECT = "Someone tried to sign up with your email";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MailpitClient mailpit;

    @Autowired
    private NotificationDelivery notificationDelivery;

    @Autowired
    private CustomerService customerService;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private OutgoingMailProperties mailProperties;

    @Autowired
    private CustomerRepository customerRepository;

    private String email;

    @BeforeEach
    void setUp() {
        email = "signup-" + UUID.randomUUID() + "@example.com";
    }

    @Test
    void aNewEmailGetsASignupLinkButNoCustomerYet() throws Exception {
        startSignup(email)
                .andExpect(status().isAccepted())
                .andExpect(content().string(""));

        assertThat(mailpit.subjectsSentTo(email)).containsExactly(SIGNUP_LINK_SUBJECT);
        assertThat(customerRepository.existsByEmail(email)).isFalse();
    }

    @Test
    void aRegisteredEmailGetsAWarningInsteadOfALinkAndTheSameAnswer() throws Exception {
        signUp(mockMvc, objectMapper, mailpit, notificationDelivery, email, PASSWORD);
        clearMailCooldowns(redisTemplate, email);

        startSignup(email)
                .andExpect(status().isAccepted())
                .andExpect(content().string(""));

        assertThat(mailpit.subjectsSentTo(email)).containsExactly(SIGNUP_ATTEMPT_SUBJECT, SIGNUP_LINK_SUBJECT);
    }

    @Test
    void completingSignupCreatesACustomerWithTheLinksEmailWhoCanLogIn() throws Exception {
        startSignup(email.toUpperCase()).andExpect(status().isAccepted());

        completeSignup(mailpit.latestLinkToken(email), PASSWORD)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.fullName").value("Ada Lovelace"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        mockMvc.perform(post("/api/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, PASSWORD))))
                .andExpect(status().isNoContent());
    }

    @Test
    void aSignupLinkWorksOnlyOnce() throws Exception {
        startSignup(email).andExpect(status().isAccepted());
        String token = mailpit.latestLinkToken(email);

        completeSignup(token, PASSWORD).andExpect(status().isCreated());

        completeSignup(token, PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid signup link"))
                .andExpect(jsonPath("$.detail").value("Signup link is invalid or expired"));
    }

    @Test
    void anUnknownSignupLinkIsRejected() throws Exception {
        completeSignup("unknown-token", PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid signup link"));
    }

    @Test
    void anInvalidCompletionKeepsTheLinkUsable() throws Exception {
        startSignup(email).andExpect(status().isAccepted());
        String token = mailpit.latestLinkToken(email);

        completeSignup(token, "too-short").andExpect(status().isBadRequest());

        completeSignup(token, PASSWORD).andExpect(status().isCreated());
    }

    @Test
    void aSecondSignupsLinkWorksAndTheEarlierOneCanNoLongerCreateADuplicate() throws Exception {
        startSignup(email).andExpect(status().isAccepted());
        String firstToken = mailpit.latestLinkToken(email);
        clearMailCooldowns(redisTemplate, email);
        startSignup(email).andExpect(status().isAccepted());
        String secondToken = mailpit.latestLinkToken(email);

        completeSignup(secondToken, PASSWORD).andExpect(status().isCreated());

        completeSignup(firstToken, PASSWORD).andExpect(status().isConflict());
    }

    @Test
    void aFailedSignupMailFreesTheCooldownSoTheConsumersRetrySendsTheLink() throws Exception {
        mailpit.rejectDeliveries();
        try {
            assertThatThrownBy(() -> customerService.sendSignupMail(email)).isInstanceOf(MailException.class);
        } finally {
            mailpit.restoreDeliveries();
        }

        customerService.sendSignupMail(email);

        assertThat(mailpit.subjectsSentTo(email)).containsExactly(SIGNUP_LINK_SUBJECT);
        completeSignup(mailpit.latestLinkToken(email), PASSWORD).andExpect(status().isCreated());
    }

    @Test
    void aSecondSignupWithinTheCooldownSendsNothingButGetsTheSameAnswer() throws Exception {
        startSignup(email).andExpect(status().isAccepted());

        startSignup(email.toUpperCase())
                .andExpect(status().isAccepted())
                .andExpect(content().string(""));

        assertThat(mailpit.subjectsSentTo(email)).containsExactly(SIGNUP_LINK_SUBJECT);
        assertThat(redisTemplate.getExpire("mail-cooldown:signup:" + email)).isBetween(1L, mailProperties.cooldown().toSeconds());
    }

    @Test
    void completingSignupWithoutACsrfTokenIsForbidden() throws Exception {
        startSignup(email).andExpect(status().isAccepted());

        mockMvc.perform(post("/api/customers/signup-completion")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CompleteSignupRequest(mailpit.latestLinkToken(email), PASSWORD, "Ada Lovelace"))))
                .andExpect(status().isForbidden());
    }

    private ResultActions startSignup(String signupEmail) throws Exception {
        ResultActions result = mockMvc.perform(post("/api/customers").with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new StartSignupRequest(signupEmail))));
        notificationDelivery.deliverEventsFor(EmailAddresses.normalize(signupEmail));
        return result;
    }

    private ResultActions completeSignup(String token, String password) throws Exception {
        return mockMvc.perform(post("/api/customers/signup-completion").with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new CompleteSignupRequest(token, password, "Ada Lovelace"))));
    }
}
