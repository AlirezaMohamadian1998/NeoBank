package com.neobank.neobank.customer;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class CustomerTest {

    @Test
    void newCustomersStoreATrimmedLowercasedEmailAndATrimmedName() {
        Customer customer = Customer.createNew(" Ada@Example.COM ", "{bcrypt}hash", " Ada Lovelace ");

        assertThat(customer.getEmail()).isEqualTo("ada@example.com");
        assertThat(customer.getFullName()).isEqualTo("Ada Lovelace");
    }

    @Test
    void emailLowercasingIgnoresATurkishDefaultLocale() {
        Locale defaultLocale = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        try {
            assertThat(Customer.createNew("IVY@EXAMPLE.COM", "{bcrypt}hash", "Ivy").getEmail()).isEqualTo("ivy@example.com");
        } finally {
            Locale.setDefault(defaultLocale);
        }
    }
}
