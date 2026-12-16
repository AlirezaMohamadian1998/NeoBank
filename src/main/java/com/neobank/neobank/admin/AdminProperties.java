package com.neobank.neobank.admin;

import com.neobank.neobank.shared.email.EmailAddresses;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

// The only source of Admin credentials: passwords are fixed here and never stored in the database
@ConfigurationProperties(prefix = "admin")
@Validated
public record AdminProperties(
        @Valid
        List<ConfiguredAdmin> admins
) {

    public AdminProperties {
        admins = admins == null ? List.of() : List.copyOf(admins);

        Set<String> emails = new HashSet<>();
        for (ConfiguredAdmin admin : admins) {
            if (admin.email() != null && !emails.add(EmailAddresses.normalize(admin.email()))) {
                throw new IllegalArgumentException("Admin email is configured twice: " + admin.email());
            }
        }
    }

    public record ConfiguredAdmin(
            @NotBlank
            @Email
            String email,

            // The {bcrypt} id the delegating PasswordEncoder reads, then a BCrypt hash
            @NotBlank
            @Pattern(regexp = "^\\{bcrypt}\\$2[aby]\\$\\d{2}\\$[./A-Za-z0-9]{53}$", message = "must be a {bcrypt} BCrypt hash")
            String passwordHash
    ) {}
}
