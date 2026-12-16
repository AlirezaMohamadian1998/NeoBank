package com.neobank.neobank.admin;

import com.neobank.neobank.admin.AdminProperties.ConfiguredAdmin;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdminCredentialsTest {

    private static final String HASH = "{bcrypt}$2a$10$EnDgg92Smwdat7mcVqLan.OT.RCKMKYCH1pt3M8Xz7o7nhbEe8jau";
    private static final String OTHER_HASH = "{bcrypt}$2a$10$abcdefghijklmnopqrstuuJ3rV5pV8wq0V3oQ9cC7Yz6kQe1mN2bO";

    private final AdminCredentials credentials = credentialsFor(HASH);

    @Test
    void anAdminLoadsWithAPrefixedPrincipalNameAndTheAdminRole() {
        UserDetails admin = credentials.loadAdmin(" Owner@NeoBank.test ");

        assertThat(admin.getUsername()).isEqualTo("admin:owner@neobank.test");
        assertThat(admin.getPassword()).isEqualTo(HASH);
        assertThat(admin.getAuthorities()).extracting(GrantedAuthority::getAuthority).containsExactly("ROLE_ADMIN");
    }

    @Test
    void anEmailNotInConfigIsNotAnAdmin() {
        assertThatThrownBy(() -> credentials.loadAdmin("someone@neobank.test"))
                .isInstanceOf(UsernameNotFoundException.class);
    }

    @Test
    void thePasswordVersionStaysTheSameForTheSameHash() {
        assertThat(credentials.passwordVersion("admin:owner@neobank.test"))
                .isEqualTo(credentialsFor(HASH).passwordVersion("admin:owner@neobank.test"))
                .isNotNegative();
    }

    @Test
    void aNewHashInConfigGivesANewPasswordVersion() {
        assertThat(credentialsFor(OTHER_HASH).passwordVersion("admin:owner@neobank.test"))
                .isNotEqualTo(credentials.passwordVersion("admin:owner@neobank.test"));
    }

    @Test
    void anAdminRemovedFromConfigHasNoPasswordVersion() {
        assertThat(credentials.passwordVersion("admin:former@neobank.test")).isEqualTo(-1L);
    }

    @Test
    void onlyPrefixedNamesAreAdminPrincipals() {
        assertThat(AdminCredentials.isAdminPrincipal("admin:owner@neobank.test")).isTrue();
        assertThat(AdminCredentials.isAdminPrincipal("admin@neobank.test")).isFalse();
        assertThat(AdminCredentials.isAdminPrincipal("admin.smith@neobank.test")).isFalse();
    }

    private static AdminCredentials credentialsFor(String passwordHash) {
        return new AdminCredentials(new AdminProperties(List.of(new ConfiguredAdmin("owner@neobank.test", passwordHash))));
    }
}
