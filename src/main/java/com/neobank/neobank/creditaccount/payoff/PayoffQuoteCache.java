package com.neobank.neobank.creditaccount.payoff;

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
public class PayoffQuoteCache {

    private final StringRedisTemplate redisTemplate;

    private final ObjectMapper objectMapper;

    private final Clock clock;

    public void put(String customerEmail, PayoffQuote quote) {
        Duration remaining = Duration.between(Instant.now(clock), quote.expiresAt());

        // Redis rejects non-positive expiry times, and an expired quote can't be used anyway
        if(!remaining.isPositive()) {
            return;
        }

        redisTemplate.opsForValue().set(
                quoteKey(customerEmail, quote.accountNumber(), quote.quoteId()),
                objectMapper.writeValueAsString(quote),
                remaining
        );
    }

    public Optional<PayoffQuote> get(String customerEmail, String accountNumber, String quoteId) {
        return Optional.ofNullable(redisTemplate.opsForValue().get(quoteKey(customerEmail, accountNumber, quoteId)))
                .map(json -> objectMapper.readValue(json, PayoffQuote.class));
    }

    private static String quoteKey(String customerEmail, String accountNumber, String quoteId) {
        return "credit-account-payoff-quote:" + customerEmail + ":" + accountNumber + ":" + quoteId;
    }
}
