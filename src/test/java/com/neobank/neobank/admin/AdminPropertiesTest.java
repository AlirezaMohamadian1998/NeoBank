package com.neobank.neobank.admin;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class AdminPropertiesTest {

    private static final String HASH = "{bcrypt}$2a$10$EnDgg92Smwdat7mcVqLan.OT.RCKMKYCH1pt3M8Xz7o7nhbEe8jau";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
            .withUserConfiguration(PropertiesConfiguration.class);

    @Test
    void bindsEveryConfiguredAdmin() {
        contextRunner
                .withPropertyValues(
                        "admin.admins[0].email=owner@neobank.test",
                        "admin.admins[0].password-hash=" + HASH,
                        "admin.admins[1].email=second@neobank.test",
                        "admin.admins[1].password-hash=" + HASH
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(AdminProperties.class).admins())
                            .extracting(AdminProperties.ConfiguredAdmin::email)
                            .containsExactly("owner@neobank.test", "second@neobank.test");
                });
    }

    @Test
    void noAdminsAreConfiguredWhenTheSectionIsMissing() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(AdminProperties.class).admins()).isEmpty();
        });
    }

    @Test
    void aPlainPasswordIsRejected() {
        assertFails("admin.admins[0].password-hash=admin-password-123");
    }

    @Test
    void aBcryptHashWithoutTheEncoderIdIsRejected() {
        assertFails("admin.admins[0].password-hash=" + HASH.substring("{bcrypt}".length()));
    }

    @Test
    void anInvalidEmailIsRejected() {
        contextRunner
                .withPropertyValues("admin.admins[0].email=not-an-email", "admin.admins[0].password-hash=" + HASH)
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void theSameEmailTwiceIsRejectedWhateverItsCase() {
        contextRunner
                .withPropertyValues(
                        "admin.admins[0].email=owner@neobank.test",
                        "admin.admins[0].password-hash=" + HASH,
                        "admin.admins[1].email= Owner@NeoBank.test",
                        "admin.admins[1].password-hash=" + HASH
                )
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .rootCause()
                        .hasMessageContaining("configured twice"));
    }

    private void assertFails(String passwordHashProperty) {
        contextRunner
                .withPropertyValues("admin.admins[0].email=owner@neobank.test", passwordHashProperty)
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .hasStackTraceContaining("must be a {bcrypt} BCrypt hash"));
    }

    @Configuration
    @EnableConfigurationProperties(AdminProperties.class)
    static class PropertiesConfiguration {
    }
}
