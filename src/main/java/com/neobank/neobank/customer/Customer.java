package com.neobank.neobank.customer;

import com.neobank.neobank.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.*;

import java.util.Locale;
import java.util.UUID;

@Entity
@Getter
@Table(name = "customers")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class Customer extends BaseEntity {

    @Column(unique = true, nullable = false, updatable = false, length = 32)
    private String customerReference;

    @Column(unique = true, nullable = false, length = 254)
    private String email;

    @Column(nullable = false, length = 255)
    private String passwordHash;

    @Column(nullable = false, length = 120)
    private String fullName;

    // customers.password_version is deliberately not mapped here: Hibernate writes every mapped column on update, so a
    // stale copy could undo a bump. PasswordVersionService reads it and bumps it with one atomic UPDATE.

    public static Customer createNew(String email, String passwordHash, String fullName) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email cannot be empty");
        }
        if (passwordHash == null || passwordHash.isBlank()) {
            throw new IllegalArgumentException("Password hash cannot be empty");
        }
        if (fullName == null || fullName.isBlank()) {
            throw new IllegalArgumentException("Full name cannot be empty");
        }

        // Made here rather than passed in like other references, so the many callers stay unchanged
        String customerReference = UUID.randomUUID().toString().replace("-", "");
        return new Customer(customerReference, normalizeEmail(email), passwordHash, fullName.trim());
    }

    // Locale.ROOT: under a Turkish default locale, "I" would lowercase to a dotless "ı"
    public static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    public void changePassword(String newPasswordHash) {
        if (newPasswordHash == null || newPasswordHash.isBlank()) {
            throw new IllegalArgumentException("Password hash cannot be empty");
        }

        this.passwordHash = newPasswordHash;
    }
}
