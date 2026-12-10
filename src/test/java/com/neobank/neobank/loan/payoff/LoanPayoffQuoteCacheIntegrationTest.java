package com.neobank.neobank.loan.payoff;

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
class LoanPayoffQuoteCacheIntegrationTest {

    private static final long VALID_SECONDS = 600;

    @Autowired
    private LoanPayoffQuoteCache loanPayoffQuoteCache;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private Clock clock;

    private final String email = UUID.randomUUID() + "@example.com";

    @Test
    void storedQuoteComesBackUnchangedForTheSameCustomerAndLoan() {
        LoanPayoffQuote quote = quoteExpiringAt(Instant.now(clock).plusSeconds(VALID_SECONDS));

        loanPayoffQuoteCache.put(email, quote);

        assertThat(loanPayoffQuoteCache.get(email, quote.loanReference(), quote.quoteId()))
                .contains(quote);
    }

    @Test
    void getReturnsEmptyForAnotherCustomerOrLoan() {
        LoanPayoffQuote quote = quoteExpiringAt(Instant.now(clock).plusSeconds(VALID_SECONDS));

        loanPayoffQuoteCache.put(email, quote);

        assertThat(loanPayoffQuoteCache.get(UUID.randomUUID() + "@example.com", quote.loanReference(), quote.quoteId()))
                .isEmpty();
        assertThat(loanPayoffQuoteCache.get(email, UUID.randomUUID().toString(), quote.quoteId()))
                .isEmpty();
    }

    @Test
    void quoteKeyExpiresWhenTheQuoteDoes() {
        LoanPayoffQuote quote = quoteExpiringAt(Instant.now(clock).plusSeconds(VALID_SECONDS));

        loanPayoffQuoteCache.put(email, quote);

        assertThat(redisTemplate.getExpire("loan-payoff-quote:" + email + ":" + quote.loanReference() + ":" + quote.quoteId()))
                .isBetween(1L, VALID_SECONDS);
    }

    @Test
    void alreadyExpiredQuoteIsNotStored() {
        LoanPayoffQuote quote = quoteExpiringAt(Instant.now(clock).minusSeconds(1));

        loanPayoffQuoteCache.put(email, quote);

        assertThat(loanPayoffQuoteCache.get(email, quote.loanReference(), quote.quoteId()))
                .isEmpty();
    }

    private LoanPayoffQuote quoteExpiringAt(Instant expiresAt) {
        return new LoanPayoffQuote(
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                new BigDecimal("1250.40"),
                7L,
                expiresAt
        );
    }
}
