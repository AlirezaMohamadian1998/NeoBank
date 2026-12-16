package com.neobank.neobank.admin;

import com.neobank.neobank.admin.AdminProperties.ConfiguredAdmin;
import com.neobank.neobank.shared.email.EmailAddresses;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Optional;

// Not a UserDetailsService bean: a second one would stop Boot from building the Customer AuthenticationManager
@Component
@RequiredArgsConstructor
public class AdminCredentials {

    // No Customer email can contain ':', so an Admin and a Customer with the same email never share a principal name
    private static final String PRINCIPAL_PREFIX = "admin:";

    private final AdminProperties properties;

    public static String principalName(String email) {
        return PRINCIPAL_PREFIX + EmailAddresses.normalize(email);
    }

    public static boolean isAdminPrincipal(String principalName) {
        return principalName.startsWith(PRINCIPAL_PREFIX);
    }

    public static String emailOf(String adminPrincipalName) {
        return adminPrincipalName.substring(PRINCIPAL_PREFIX.length());
    }

    public UserDetails loadAdmin(String email) {
        return findConfiguredAdmin(email)
                .map(admin -> User.withUsername(principalName(email))
                        .password(admin.passwordHash())
                        .roles("ADMIN")
                        .build())
                .orElseThrow(() -> new UsernameNotFoundException("Admin not found"));
    }

    // A fingerprint of the configured hash, so a new password in config ends that Admin's older sessions and tokens.
    // -1 for an Admin no longer in config, which matches no session or token
    public long passwordVersion(String principalName) {
        Optional<ConfiguredAdmin> admin = findConfiguredAdmin(emailOf(principalName));
        if (admin.isEmpty()) {
            return -1;
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(admin.get().passwordHash().getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.wrap(digest).getLong() & Long.MAX_VALUE;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private Optional<ConfiguredAdmin> findConfiguredAdmin(String email) {
        String normalizedEmail = EmailAddresses.normalize(email);
        return properties.admins().stream()
                .filter(admin -> EmailAddresses.normalize(admin.email()).equals(normalizedEmail))
                .findFirst();
    }
}
