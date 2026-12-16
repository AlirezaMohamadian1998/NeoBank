package com.neobank.neobank.auth;

import com.neobank.neobank.admin.AdminRepository;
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
    // so attempts during a lock don't extend it. Returns 0 while allowed, else the lock's remaining seconds.
    private static final RedisScript<Long> COUNT_ATTEMPT = RedisScript.of("""
            local attempts = redis.call('INCR', KEYS[1])
            if attempts <= tonumber(ARGV[1]) then
                redis.call('EXPIRE', KEYS[1], ARGV[2])
                return 0
            end
            return math.max(redis.call('TTL', KEYS[1]), 1)
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    private final CustomerRepository customerRepository;

    private final AdminRepository adminRepository;

    private final LoginLockoutProperties properties;

    // Counted before the password is checked, so parallel requests can't all slip in under the limit.
    // Keyed by customer id: the email collation ignores case, so many spellings reach one account.
    // Unknown emails get no key, so made-up emails can't fill Redis.
    public long secondsUntilAllowed(String email) {
        return customerRepository.findByEmail(email)
                .map(customer -> countAttempt("login-failures:" + customer.getId()))
                .orElse(0L);
    }

    // Asked after a wrong password: the attempt that reaches the limit is the one that starts the Login Lockout.
    // shortcut: two wrong passwords at the same moment can both see the limit and record it twice
    public boolean hasReachedFailureLimit(String email) {
        return customerRepository.findByEmail(email)
                .map(customer -> attemptsCounted("login-failures:" + customer.getId()) >= properties.maxFailedAttempts())
                .orElse(false);
    }

    public void clearAttempts(String email) {
        customerRepository.findByEmail(email)
                .ifPresent(customer -> redisTemplate.delete("login-failures:" + customer.getId()));
    }

    // Admins have their own keys, so an Admin and a Customer with the same email never lock each other out
    public long secondsUntilAdminAllowed(String email) {
        return adminRepository.findByEmail(email)
                .map(admin -> countAttempt("login-failures:admin:" + admin.getId()))
                .orElse(0L);
    }

    public boolean hasAdminReachedFailureLimit(String email) {
        return adminRepository.findByEmail(email)
                .map(admin -> attemptsCounted("login-failures:admin:" + admin.getId()) >= properties.maxFailedAttempts())
                .orElse(false);
    }

    public void clearAdminAttempts(String email) {
        adminRepository.findByEmail(email)
                .ifPresent(admin -> redisTemplate.delete("login-failures:admin:" + admin.getId()));
    }

    private long countAttempt(String failuresKey) {
        return redisTemplate.execute(
                COUNT_ATTEMPT,
                List.of(failuresKey),
                String.valueOf(properties.maxFailedAttempts()),
                String.valueOf(properties.lockDuration().toSeconds())
        );
    }

    private long attemptsCounted(String failuresKey) {
        String attempts = redisTemplate.opsForValue().get(failuresKey);
        return attempts == null ? 0 : Long.parseLong(attempts);
    }
}
