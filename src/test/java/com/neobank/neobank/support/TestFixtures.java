package com.neobank.neobank.support;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.shared.money.CurrencyCode;
import jakarta.servlet.http.Cookie;
import lombok.experimental.UtilityClass;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

@UtilityClass
public class TestFixtures {

    public static Customer customer(String email) {
        return Customer.createNew(email, "{bcrypt}encoded-password", "Ada Lovelace");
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
