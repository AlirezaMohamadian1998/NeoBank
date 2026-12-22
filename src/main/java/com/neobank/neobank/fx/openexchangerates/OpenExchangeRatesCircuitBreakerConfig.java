package com.neobank.neobank.fx.openexchangerates;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Slf4j
@Configuration(proxyBeanMethods = false)
public class OpenExchangeRatesCircuitBreakerConfig {

    // Counts failures in a row, not a rate over many calls: rates are cached, so a healthy provider is called about once an hour
    @Bean
    CircuitBreaker openExchangeRatesCircuitBreaker(OpenExchangeRatesProperties properties, Clock clock) {
        int failuresBeforePause = properties.circuitBreaker().failuresBeforePause();
        CircuitBreaker circuitBreaker = CircuitBreaker.of("openExchangeRates", CircuitBreakerConfig.custom()
                .slidingWindowSize(failuresBeforePause)
                .minimumNumberOfCalls(failuresBeforePause)
                .failureRateThreshold(100)
                .waitDurationInOpenState(properties.circuitBreaker().pauseDuration())
                .permittedNumberOfCallsInHalfOpenState(1)
                .clock(clock)
                .build());
        circuitBreaker.getEventPublisher().onStateTransition(event -> log.warn("Open Exchange Rates circuit breaker went from {} to {}",
                event.getStateTransition().getFromState(), event.getStateTransition().getToState()));
        return circuitBreaker;
    }
}
