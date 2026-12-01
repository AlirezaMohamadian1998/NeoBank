package com.neobank.neobank.loan.payoff;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

@Component
public class LoanPayoffQuoteCache {

    private record QuoteKey(String customerEmail, String loanReference, String quoteId) {
    }

    private final Cache<QuoteKey, LoanPayoffQuote> cache;

    public LoanPayoffQuoteCache(Clock clock) {
        this.cache = Caffeine.newBuilder()
                .expireAfter(new Expiry<QuoteKey, LoanPayoffQuote>() {
                    @Override
                    public long expireAfterCreate(QuoteKey key, LoanPayoffQuote quote, long currentTime) {
                        return Duration.between(Instant.now(clock), quote.expiresAt()).toNanos();
                    }

                    @Override
                    public long expireAfterUpdate(QuoteKey key, LoanPayoffQuote quote, long currentTime, long currentDuration) {
                        return currentDuration;
                    }

                    @Override
                    public long expireAfterRead(QuoteKey key, LoanPayoffQuote quote, long currentTime, long currentDuration) {
                        return currentDuration;
                    }
                })
                .maximumSize(10000)
                .build();
    }

    public void put(String customerEmail, LoanPayoffQuote quote) {
        cache.put(new QuoteKey(customerEmail, quote.loanReference(), quote.quoteId()), quote);
    }

    public Optional<LoanPayoffQuote> get(String customerEmail, String loanReference, String quoteId) {
        return Optional.ofNullable(cache.getIfPresent(new QuoteKey(customerEmail, loanReference, quoteId)));
    }
}
