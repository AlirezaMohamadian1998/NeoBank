package com.neobank.neobank.auth;

import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class LoginLockoutService {

    private final StringRedisTemplate redisTemplate;

    private final CustomerRepository customerRepository;

    private final LoginLockoutProperties properties;

    // Keyed by customer id: the email collation ignores case and accents, so many spellings reach one account.
    // Unknown emails get no key, so made-up emails can't fill Redis.
    public boolean isLocked(String email) {
        return customerRepository.findByEmail(email)
                .map(customer -> redisTemplate.opsForValue().get(failuresKey(customer)))
                .map(failures -> Long.parseLong(failures) >= properties.maxFailedAttempts())
                .orElse(false);
    }

    public void recordFailure(String email) {
        customerRepository.findByEmail(email).ifPresent(customer -> {
            String failuresKey = failuresKey(customer);
            redisTemplate.opsForValue().increment(failuresKey);
            redisTemplate.expire(failuresKey, properties.lockDuration());
        });
    }

    public void recordSuccess(String email) {
        customerRepository.findByEmail(email)
                .ifPresent(customer -> redisTemplate.delete(failuresKey(customer)));
    }

    private static String failuresKey(Customer customer) {
        return "login-failures:" + customer.getId();
    }
}
