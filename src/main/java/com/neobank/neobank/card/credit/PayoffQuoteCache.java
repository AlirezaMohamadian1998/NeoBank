package com.neobank.neobank.card.credit;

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
                quoteKey(customerEmail, quote.cardReference(), quote.quoteId()),
                objectMapper.writeValueAsString(quote),
                remaining
        );
    }

    public Optional<PayoffQuote> get(String customerEmail, String cardReference, String quoteId) {
        return Optional.ofNullable(redisTemplate.opsForValue().get(quoteKey(customerEmail, cardReference, quoteId)))
                .map(json -> objectMapper.readValue(json, PayoffQuote.class));
    }

    private static String quoteKey(String customerEmail, String cardReference, String quoteId) {
        return "card-payoff-quote:" + customerEmail + ":" + cardReference + ":" + quoteId;
    }
}
