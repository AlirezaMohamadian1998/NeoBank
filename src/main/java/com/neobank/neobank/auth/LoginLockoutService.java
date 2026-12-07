package com.neobank.neobank.auth;

import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class LoginLockoutService {

    // Counts the attempt and refreshes the expiry in one atomic step; once over the limit the expiry stays,
    // so attempts during a lock don't extend it
    private static final RedisScript<Long> COUNT_ATTEMPT = RedisScript.of("""
            local attempts = redis.call('INCR', KEYS[1])
            if attempts <= tonumber(ARGV[1]) then
                redis.call('EXPIRE', KEYS[1], ARGV[2])
            end
            return attempts
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    private final CustomerRepository customerRepository;

    private final LoginLockoutProperties properties;

    // Counted before the password is checked, so parallel requests can't all slip in under the limit.
    // Keyed by customer id: the email collation ignores case and accents, so many spellings reach one account.
    // Unknown emails get no key, so made-up emails can't fill Redis.
    public boolean tryReserveAttempt(String email) {
        return customerRepository.findByEmail(email)
                .map(customer -> redisTemplate.execute(
                        COUNT_ATTEMPT,
                        List.of(failuresKey(customer)),
                        String.valueOf(properties.maxFailedAttempts()),
                        String.valueOf(properties.lockDuration().toSeconds())
                ))
                .map(attempts -> attempts <= properties.maxFailedAttempts())
                .orElse(true);
    }

    public void clearAttempts(String email) {
        customerRepository.findByEmail(email)
                .ifPresent(customer -> redisTemplate.delete(failuresKey(customer)));
    }

    private static String failuresKey(Customer customer) {
        return "login-failures:" + customer.getId();
    }
}
