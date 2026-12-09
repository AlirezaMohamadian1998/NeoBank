package com.neobank.neobank.customer;

import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.customer.dto.RegisterCustomerRequest;
import com.neobank.neobank.shared.MySqlTestContainerConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static com.neobank.neobank.support.TestFixtures.signUp;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import(MySqlTestContainerConfiguration.class)
class CustomerEmailIntegrationTest {

    private static final String PASSWORD = "raw-password-123";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String email;

    private String accentedEmail;

    @BeforeEach
    void setUp() throws Exception {
        String id = UUID.randomUUID().toString();
        email = "jose-" + id + "@example.com";
        accentedEmail = "josé-" + id + "@example.com";

        signUp(mockMvc, objectMapper, email, PASSWORD);
    }

    @Test
    void anAccentedSpellingOfAnExistingEmailCanSignUpAsADifferentCustomer() throws Exception {
        register(accentedEmail).andExpect(status().isCreated());
    }

    @Test
    void aDifferentlyCasedEmailIsStillTheSameCustomer() throws Exception {
        register(email.toUpperCase()).andExpect(status().isConflict());
    }

    @Test
    void anAccentedSpellingDoesNotLogIntoTheOtherAccount() throws Exception {
        mockMvc.perform(post("/api/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(accentedEmail, PASSWORD))))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions register(String customerEmail) throws Exception {
        return mockMvc.perform(post("/api/customers").with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new RegisterCustomerRequest(customerEmail, PASSWORD, "José García"))));
    }
}
