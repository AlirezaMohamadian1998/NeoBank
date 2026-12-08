package com.neobank.neobank.auth;

import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PasswordVersionService {

    public static final String SESSION_ATTRIBUTE = "passwordVersion";

    private final StringRedisTemplate redisTemplate;

    private final CustomerRepository customerRepository;

    public long currentVersion(String email) {
        String version = redisTemplate.opsForValue().get(versionKey(email));
        return version == null ? 0 : Long.parseLong(version);
    }

    // The key uses the stored email, and a login may type it in a different case
    public long currentVersionForLoginEmail(String typedEmail) {
        return customerRepository.findByEmail(typedEmail.trim())
                .map(Customer::getEmail)
                .map(this::currentVersion)
                .orElse(0L);
    }

    public long increment(String email) {
        return redisTemplate.opsForValue().increment(versionKey(email));
    }

    private static String versionKey(String email) {
        return "password-version:" + email;
    }
}
