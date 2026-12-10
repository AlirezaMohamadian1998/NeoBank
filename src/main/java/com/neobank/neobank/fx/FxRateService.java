package com.neobank.neobank.fx;

import com.neobank.neobank.fx.dto.FxRateLockResponse;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.CurrencyContext;
import com.neobank.neobank.transaction.FxInfo;
import com.neobank.neobank.transaction.FxInfoRepository;
import com.neobank.neobank.transaction.FxRate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FxRateService {

    private final ProviderRateCache providerRateCache;

    private final FxRateLockCache fxRateLockCache;

    private final Clock clock;

    private final FxRateLockProperties properties;

    private final FxInfoRepository fxInfoRepository;

    public FxRateLockResponse createRateLock(CurrencyCode baseCurrency, String customerEmail) {
        Map<CurrencyCode, BigDecimal> rates = getRates(baseCurrency);

        String id = UUID.randomUUID().toString();

        Instant expiresAt = Instant.now(clock).plus(properties.duration());

        FxRateLockResponse response = new FxRateLockResponse(
                id,
                expiresAt,
                baseCurrency,
                rates
        );


        fxRateLockCache.put(customerEmail, response);
        return response;
    }

    public FxRateLockResponse getCachedRate(String customerEmail, String lockId) {
        FxRateLockResponse rateLock = fxRateLockCache.get(customerEmail, lockId)
                .orElseThrow(() -> new FxRateLockUnavailableException("Invalid or expired FX rate lock"));

        if(fxInfoRepository.existsByLockId(lockId)) {
            throw new FxRateLockUnavailableException("FX rate lock already used");
        }

        return rateLock;
    }

    // a lock's rates are per unit of its base currency, so the base must be the currency the amount is requested in
    public FxInfo getLockedFxInfo(
            String customerEmail,
            String lockId,
            CurrencyCode requestedCurrency,
            CurrencyCode sourceCurrency,
            CurrencyCode destinationCurrency
    ) {
        FxRateLockResponse rateLock = getCachedRate(customerEmail, lockId);

        if(rateLock.baseCurrency() != requestedCurrency) {
            throw new FxRateLockUnavailableException("The base currency in the cached fx rate must be the same as the requested currency");
        }

        return FxInfo.createNew(
                lockId,
                Set.of(
                        FxRate.createNew(CurrencyContext.REQUEST, requestedCurrency, rateLock.rates().get(requestedCurrency)),
                        FxRate.createNew(CurrencyContext.SOURCE, sourceCurrency, rateLock.rates().get(sourceCurrency)),
                        FxRate.createNew(CurrencyContext.DESTINATION, destinationCurrency, rateLock.rates().get(destinationCurrency))
                )
        );
    }

    public Map<CurrencyCode, BigDecimal> getRates(CurrencyCode baseCurrency) {
        FxProviderRates providerRates = providerRateCache.getLatestRates();

        if(baseCurrency == providerRates.baseCurrency()) {
            return Map.copyOf(providerRates.rates());
        }

        BigDecimal requestedBaseCurrencyRate = providerRates.rates().get(baseCurrency);
        Map<CurrencyCode, BigDecimal> normalizedRates = new HashMap<>();

        normalizedRates.put(baseCurrency, BigDecimal.ONE);
        providerRates.rates().forEach((currency, rate) -> {
                    if(currency != baseCurrency) {
                        normalizedRates.put(currency, rate.divide(requestedBaseCurrencyRate, 8, RoundingMode.HALF_EVEN));
                    }
                }
        );

        return Map.copyOf(normalizedRates);
    }
}
