package com.neobank.neobank.admin;

import com.neobank.neobank.shared.TestContainerConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("integration")
@Import(TestContainerConfiguration.class)
class AdminSeederIntegrationTest {

    @Autowired
    private AdminSeeder adminSeeder;

    @Autowired
    private AdminRepository adminRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void theConfiguredAdminExistsAfterStartup() {
        assertThat(adminRepository.findAll())
                .extracting(Admin::getEmail)
                .contains("admin@neobank.test");
    }

    @Test
    void seedingAgainAddsNoSecondRow() {
        adminSeeder.run(new DefaultApplicationArguments());
        adminSeeder.run(new DefaultApplicationArguments());

        assertThat(countAdmins("admin@neobank.test")).isOne();
    }

    @Test
    void anAdminInAnotherCaseIsTheSameAdmin() {
        transactionTemplate.executeWithoutResult(status -> adminRepository.insertIfMissing("ADMIN@NeoBank.test", Instant.now()));

        assertThat(countAdmins("admin@neobank.test")).isOne();
    }

    private Integer countAdmins(String email) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM admins WHERE email = ?", Integer.class, email);
    }
}
