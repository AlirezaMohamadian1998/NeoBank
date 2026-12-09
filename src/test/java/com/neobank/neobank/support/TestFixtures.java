package com.neobank.neobank.support;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.dto.RegisterCustomerRequest;
import com.neobank.neobank.shared.money.CurrencyCode;
import jakarta.servlet.http.Cookie;
import lombok.experimental.UtilityClass;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@UtilityClass
public class TestFixtures {

    public static Customer customer(String email) {
        return Customer.createNew(email, "{bcrypt}encoded-password", "Ada Lovelace");
    }

    public static void signUp(MockMvc mockMvc, ObjectMapper objectMapper, String email, String password) throws Exception {
        mockMvc.perform(post("/api/customers").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterCustomerRequest(email, password, "Ada Lovelace"))))
                .andExpect(status().isCreated());
    }

    // Double-submits its own token instead of Spring Security's csrf(), which swaps the CSRF repository
    // of the cached context for every later test in it
    public static RequestPostProcessor csrf() {
        String token = UUID.randomUUID().toString();
        return request -> {
            request.setCookies(new Cookie("XSRF-TOKEN", token));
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
