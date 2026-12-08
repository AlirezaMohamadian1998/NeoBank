package com.neobank.neobank.loan.payoff;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class LoanPayoffQuoteCache {

    private final StringRedisTemplate redisTemplate;

    private final ObjectMapper objectMapper;

    private final Clock clock;

    public void put(String customerEmail, LoanPayoffQuote quote) {
        Duration remaining = Duration.between(Instant.now(clock), quote.expiresAt());

        // Redis rejects non-positive expiry times, and an expired quote can't be used anyway
        if(!remaining.isPositive()) {
            return;
        }

        redisTemplate.opsForValue().set(
                quoteKey(customerEmail, quote.loanReference(), quote.quoteId()),
                objectMapper.writeValueAsString(quote),
                remaining
        );
    }

    public Optional<LoanPayoffQuote> get(String customerEmail, String loanReference, String quoteId) {
        return Optional.ofNullable(redisTemplate.opsForValue().get(quoteKey(customerEmail, loanReference, quoteId)))
                .map(json -> objectMapper.readValue(json, LoanPayoffQuote.class));
    }

    private static String quoteKey(String customerEmail, String loanReference, String quoteId) {
        return "loan-payoff-quote:" + customerEmail + ":" + loanReference + ":" + quoteId;
    }
}
