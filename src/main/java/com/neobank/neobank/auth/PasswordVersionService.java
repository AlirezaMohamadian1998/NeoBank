package com.neobank.neobank.auth;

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

    // No customer matches no session or token, since a stored version is never negative
    public long currentVersion(String email) {
        return customerRepository.findPasswordVersionByEmail(email).orElse(-1L);
    }

    // Commits with the new password, so no crash between the two can leave the old sessions and tokens working
    @Transactional(propagation = Propagation.MANDATORY)
    public long increment(String email) {
        customerRepository.incrementPasswordVersion(email);
        return currentVersion(email);
    }
}
