package com.neobank.neobank.admin;

import com.neobank.neobank.shared.email.EmailAddresses;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

@Component
@RequiredArgsConstructor
public class AdminSeeder implements ApplicationRunner {

    private final AdminProperties properties;

    private final AdminRepository adminRepository;

    private final Clock clock;

    // Admins removed from config keep their row, so their Audit Events still name them
    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Instant now = clock.instant();
        properties.admins().forEach(admin ->
                adminRepository.insertIfMissing(EmailAddresses.normalize(admin.email()), now));
    }
}
