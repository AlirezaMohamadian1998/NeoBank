package com.neobank.neobank.auth;

import com.neobank.neobank.admin.AdminCredentials;
import com.neobank.neobank.customer.CustomerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PasswordVersionService {

    public static final String SESSION_ATTRIBUTE = "passwordVersion";

    private final CustomerRepository customerRepository;

    private final AdminCredentials adminCredentials;

    // No customer matches no session or token, since a stored version is never negative
    public long currentVersion(String principalName) {
        if (AdminCredentials.isAdminPrincipal(principalName)) {
            return adminCredentials.passwordVersion(principalName);
        }
        return customerRepository.findPasswordVersionByEmail(principalName).orElse(-1L);
    }

    // Commits with the new password, so no crash between the two can leave the old sessions and tokens working
    @Transactional(propagation = Propagation.MANDATORY)
    public long increment(String email) {
        customerRepository.incrementPasswordVersion(email);
        return currentVersion(email);
    }
}
