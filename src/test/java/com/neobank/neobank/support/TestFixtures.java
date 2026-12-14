package com.neobank.neobank.support;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.dto.CompleteSignupRequest;
import com.neobank.neobank.customer.dto.StartSignupRequest;
import com.neobank.neobank.shared.MailpitClient;
import com.neobank.neobank.shared.NotificationDelivery;
import com.neobank.neobank.shared.money.CurrencyCode;
import jakarta.servlet.http.Cookie;
import lombok.experimental.UtilityClass;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.ObjectMapper;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@UtilityClass
public class TestFixtures {

    public static Customer customer(String email) {
        return Customer.createNew(email, "{bcrypt}encoded-password", "Ada Lovelace");
    }

    public static void signUp(
            MockMvc mockMvc,
            ObjectMapper objectMapper,
            MailpitClient mailpit,
            NotificationDelivery notificationDelivery,
            String email,
            String password
    ) throws Exception {
        mockMvc.perform(post("/api/customers").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new StartSignupRequest(email))))
                .andExpect(status().isAccepted());
        notificationDelivery.deliverEventsFor(email);

        CompleteSignupRequest completion = new CompleteSignupRequest(mailpit.latestLinkToken(email), password, "Ada Lovelace");
        mockMvc.perform(post("/api/customers/signup-completion").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(completion)))
                .andExpect(status().isCreated());
    }

    // Lets a test send a second signup or reset mail to the same address right away
    public static void clearMailCooldowns(StringRedisTemplate redisTemplate, String email) {
        redisTemplate.delete(List.of("mail-cooldown:signup:" + email, "mail-cooldown:password-reset:" + email));
    }

    // Double-submits its own token instead of Spring Security's csrf(), which swaps the CSRF repository
    // of the cached context for every later test in it
    public static RequestPostProcessor csrf() {
        String token = UUID.randomUUID().toString();
        return request -> {
            Cookie[] cookies = request.getCookies() == null ? new Cookie[0] : request.getCookies();
            request.setCookies(Stream.concat(Arrays.stream(cookies), Stream.of(new Cookie("XSRF-TOKEN", token)))
                    .toArray(Cookie[]::new));
            request.addHeader("X-XSRF-TOKEN", token);
            return request;
        };
    }

    public static Account currentAccount(
            String accountNumber,
            String ledgerReference,
            Customer customer,
            CurrencyCode currency
    ) {
        return Account.createNew(
                accountNumber,
                ledgerReference,
                "Private Account",
                AccountType.CURRENT,
                customer,
                currency
        );
    }
}
