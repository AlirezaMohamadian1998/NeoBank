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
    void newCustomersGetTheirOwnPublicReference() {
        Customer first = Customer.createNew("ada@example.com", "{bcrypt}hash", "Ada");
        Customer second = Customer.createNew("ivy@example.com", "{bcrypt}hash", "Ivy");

        assertThat(first.getCustomerReference()).matches("[0-9a-f]{32}");
        assertThat(first.getCustomerReference()).isNotEqualTo(second.getCustomerReference());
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
