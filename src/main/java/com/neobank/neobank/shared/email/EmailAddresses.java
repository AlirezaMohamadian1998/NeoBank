package com.neobank.neobank.shared.email;

import lombok.experimental.UtilityClass;

import java.util.Locale;

@UtilityClass
public class EmailAddresses {

    // Locale.ROOT: under a Turkish default locale, "I" would lowercase to a dotless "ı"
    public static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
