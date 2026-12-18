package com.neobank.neobank.creditaccount.payoff;

import com.neobank.neobank.shared.TestContainerConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("integration")
@Import(TestContainerConfiguration.class)
class PayoffQuoteCacheIntegrationTest {

    private static final long VALID_SECONDS = 600;

    @Autowired
    private PayoffQuoteCache payoffQuoteCache;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private Clock clock;

    private final String email = UUID.randomUUID() + "@example.com";

    @Test
    void storedQuoteComesBackUnchangedForTheSameCustomerAndCreditAccount() {
        PayoffQuote quote = quoteExpiringAt(Instant.now(clock).plusSeconds(VALID_SECONDS));

        payoffQuoteCache.put(email, quote);

        assertThat(payoffQuoteCache.get(email, quote.accountNumber(), quote.quoteId()))
                .contains(quote);
    }

    @Test
    void getReturnsEmptyForAnotherCustomerOrCreditAccount() {
        PayoffQuote quote = quoteExpiringAt(Instant.now(clock).plusSeconds(VALID_SECONDS));

        payoffQuoteCache.put(email, quote);

        assertThat(payoffQuoteCache.get(UUID.randomUUID() + "@example.com", quote.accountNumber(), quote.quoteId()))
                .isEmpty();
        assertThat(payoffQuoteCache.get(email, "99999999999999", quote.quoteId()))
                .isEmpty();
    }

    @Test
    void quoteKeyExpiresWhenTheQuoteDoes() {
        PayoffQuote quote = quoteExpiringAt(Instant.now(clock).plusSeconds(VALID_SECONDS));

        payoffQuoteCache.put(email, quote);

        assertThat(redisTemplate.getExpire("credit-account-payoff-quote:" + email + ":" + quote.accountNumber() + ":" + quote.quoteId()))
                .isBetween(1L, VALID_SECONDS);
    }

    @Test
    void alreadyExpiredQuoteIsNotStored() {
        PayoffQuote quote = quoteExpiringAt(Instant.now(clock).minusSeconds(1));

        payoffQuoteCache.put(email, quote);

        assertThat(payoffQuoteCache.get(email, quote.accountNumber(), quote.quoteId()))
                .isEmpty();
    }

    private PayoffQuote quoteExpiringAt(Instant expiresAt) {
        return new PayoffQuote(
                UUID.randomUUID().toString(),
                "55".repeat(7),
                new BigDecimal("600.00"),
                expiresAt
        );
    }
}
