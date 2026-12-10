package com.neobank.neobank.card.credit;

import com.neobank.neobank.shared.PostgresTestContainerConfiguration;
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
@Import(PostgresTestContainerConfiguration.class)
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
    void storedQuoteComesBackUnchangedForTheSameCustomerAndCard() {
        PayoffQuote quote = quoteExpiringAt(Instant.now(clock).plusSeconds(VALID_SECONDS));

        payoffQuoteCache.put(email, quote);

        assertThat(payoffQuoteCache.get(email, quote.cardReference(), quote.quoteId()))
                .contains(quote);
    }

    @Test
    void getReturnsEmptyForAnotherCustomerOrCard() {
        PayoffQuote quote = quoteExpiringAt(Instant.now(clock).plusSeconds(VALID_SECONDS));

        payoffQuoteCache.put(email, quote);

        assertThat(payoffQuoteCache.get(UUID.randomUUID() + "@example.com", quote.cardReference(), quote.quoteId()))
                .isEmpty();
        assertThat(payoffQuoteCache.get(email, UUID.randomUUID().toString(), quote.quoteId()))
                .isEmpty();
    }

    @Test
    void quoteKeyExpiresWhenTheQuoteDoes() {
        PayoffQuote quote = quoteExpiringAt(Instant.now(clock).plusSeconds(VALID_SECONDS));

        payoffQuoteCache.put(email, quote);

        assertThat(redisTemplate.getExpire("card-payoff-quote:" + email + ":" + quote.cardReference() + ":" + quote.quoteId()))
                .isBetween(1L, VALID_SECONDS);
    }

    @Test
    void alreadyExpiredQuoteIsNotStored() {
        PayoffQuote quote = quoteExpiringAt(Instant.now(clock).minusSeconds(1));

        payoffQuoteCache.put(email, quote);

        assertThat(payoffQuoteCache.get(email, quote.cardReference(), quote.quoteId()))
                .isEmpty();
    }

    private PayoffQuote quoteExpiringAt(Instant expiresAt) {
        return new PayoffQuote(
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                new BigDecimal("600.00"),
                3L,
                expiresAt
        );
    }
}
