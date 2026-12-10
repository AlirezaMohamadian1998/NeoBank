package com.neobank.neobank.fx;

import com.neobank.neobank.fx.dto.FxRateLockResponse;
import com.neobank.neobank.shared.PostgresTestContainerConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("integration")
@Import(PostgresTestContainerConfiguration.class)
class FxRateLockCacheIntegrationTest {

    @Autowired
    private FxRateLockCache rateLockCache;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private FxRateLockProperties properties;

    private final String email = UUID.randomUUID() + "@example.com";

    private final FxRateLockResponse response = new FxRateLockResponse(
            UUID.randomUUID().toString(),
            Instant.parse("2026-08-28T16:30:00Z"),
            CurrencyCode.USD,
            Map.of(
                    CurrencyCode.USD, BigDecimal.ONE,
                    CurrencyCode.TRY, new BigDecimal("48.14"),
                    CurrencyCode.GBP, new BigDecimal("0.74"),
                    CurrencyCode.EUR, new BigDecimal("0.86")
            )
    );

    @Test
    void storedLockComesBackWithTheSameRatesForTheSameCustomer() {
        rateLockCache.put(email, response);

        assertThat(rateLockCache.get(email, response.lockId()))
                .contains(response);
    }

    @Test
    void getReturnsEmptyForDifferentCustomer() {
        rateLockCache.put(email, response);

        assertThat(rateLockCache.get(UUID.randomUUID() + "@example.com", response.lockId()))
                .isEmpty();
    }

    @Test
    void getReturnsEmptyWhenLockDoesNotExist() {
        assertThat(rateLockCache.get(email, UUID.randomUUID().toString()))
                .isEmpty();
    }

    @Test
    void lockKeyExpiresAfterTheConfiguredDuration() {
        rateLockCache.put(email, response);

        assertThat(redisTemplate.getExpire("fx-rate-lock:" + email + ":" + response.lockId()))
                .isBetween(1L, properties.duration().toSeconds());
    }
}
