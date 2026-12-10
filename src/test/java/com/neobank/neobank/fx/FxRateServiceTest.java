package com.neobank.neobank.fx;

import com.neobank.neobank.fx.dto.FxRateLockResponse;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.CurrencyContext;
import com.neobank.neobank.transaction.FxInfo;
import com.neobank.neobank.transaction.FxInfoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class FxRateServiceTest {

    @Mock
    private ProviderRateCache rateCache;

    @Mock
    private FxRateLockCache rateLockCache;

    @Mock
    private FxRateLockProperties properties;

    @Mock
    private FxInfoRepository fxInfoRepository;

    private FxRateService fxRateService;

    private FxProviderRates providerRates;

    private static final Instant NOW = Instant.parse("2026-08-27T12:00:00Z");

    @BeforeEach
    void setUp() {
        fxRateService = new FxRateService(
                rateCache,
                rateLockCache,
                Clock.fixed(NOW, ZoneOffset.UTC),
                properties,
                fxInfoRepository
        );
        Map<CurrencyCode, BigDecimal> rates = Map.of(
                CurrencyCode.USD, BigDecimal.ONE,
                CurrencyCode.TRY, new BigDecimal("48.14"),
                CurrencyCode.GBP, new BigDecimal("0.74"),
                CurrencyCode.EUR, new BigDecimal("0.86")
        );
        providerRates = new FxProviderRates(
                "example",
                CurrencyCode.USD,
                rates,
                Instant.parse("2026-08-27T12:00:00Z")
        );
    }

    @Test
    void nonUsdBaseReturnsNormalizedRates() {
        String email = "example.com";

        given(rateCache.getLatestRates())
                .willReturn(providerRates);

        given(properties.duration())
                .willReturn(Duration.ofMinutes(5));

        FxRateLockResponse response = fxRateService.createRateLock(CurrencyCode.TRY, email);

        Map<CurrencyCode, BigDecimal> normalizedRates = Map.of(
                CurrencyCode.TRY, BigDecimal.ONE,
                CurrencyCode.USD, new BigDecimal("0.02077275"),
                CurrencyCode.GBP, new BigDecimal("0.01537183"),
                CurrencyCode.EUR, new BigDecimal("0.01786456")
        );

        assertThat(response.rates())
                .isEqualTo(normalizedRates);

        assertThat(response.baseCurrency())
                .isSameAs(CurrencyCode.TRY);

        assertThat(UUID.fromString(response.lockId()))
                .isNotNull();

        assertThat(response.expiresAt())
                .isEqualTo(NOW.plus(properties.duration()));

        verify(rateCache, times(1))
                .getLatestRates();
    }

    @Test
    void getCachedRateReturnsAvailableLock() {
        String email = "customer@example.com";
        String lockId = "123e4567-e89b-12d3-a456-426614174000";

        FxRateLockResponse response = new FxRateLockResponse(
                lockId,
                Instant.parse("2026-08-28T16:30:00Z"),
                CurrencyCode.USD,
                Map.of(
                        CurrencyCode.USD, BigDecimal.ONE,
                        CurrencyCode.TRY, new BigDecimal("48.14"),
                        CurrencyCode.GBP, new BigDecimal("0.74"),
                        CurrencyCode.EUR, new BigDecimal("0.86")
                )
        );

        given(rateLockCache.get(email, lockId))
                .willReturn(Optional.of(response));

        assertThat(fxRateService.getCachedRate(email, lockId))
                .isEqualTo(response);
    }

    @Test
    void getCachedRateThrowsWhenLockIsAlreadyUsed() {
        String email = "customer@example.com";
        String lockId = "123e4567-e89b-12d3-a456-426614174000";

        given(rateLockCache.get(email, lockId))
                .willReturn(Optional.of(new FxRateLockResponse(lockId, NOW, CurrencyCode.USD, Map.of())));
        given(fxInfoRepository.existsByLockId(lockId))
                .willReturn(true);

        assertThatThrownBy(() -> fxRateService.getCachedRate(email, lockId))
                .isInstanceOf(FxRateLockUnavailableException.class)
                .hasMessage("FX rate lock already used");
    }

    @Test
    void getCachedRateThrowsWhenLockIsUnavailable() {
        String email = "customer@example.com";
        String lockId = "123e4567-e89b-12d3-a456-426614174000";

        given(rateLockCache.get(email, lockId))
                .willReturn(Optional.empty());

        assertThatThrownBy(() -> fxRateService.getCachedRate(email, lockId))
                .isInstanceOf(FxRateLockUnavailableException.class)
                .hasMessage("Invalid or expired FX rate lock");
    }

    @Test
    void lockedFxInfoTakesEachSidesRateFromTheLock() {
        String email = "customer@example.com";
        String lockId = "123e4567-e89b-12d3-a456-426614174000";

        given(rateLockCache.get(email, lockId))
                .willReturn(Optional.of(new FxRateLockResponse(lockId, NOW, CurrencyCode.EUR, Map.of(
                        CurrencyCode.EUR, BigDecimal.ONE,
                        CurrencyCode.TRY, new BigDecimal("55.97674419"),
                        CurrencyCode.USD, new BigDecimal("1.16279070")
                ))));

        FxInfo fxInfo = fxRateService.getLockedFxInfo(email, lockId, CurrencyCode.EUR, CurrencyCode.TRY, CurrencyCode.USD);

        assertThat(fxInfo.getLockId()).isEqualTo(lockId);
        assertThat(fxInfo.getFxRate(CurrencyContext.REQUEST).getCurrency()).isEqualTo(CurrencyCode.EUR);
        assertThat(fxInfo.getRate(CurrencyContext.REQUEST)).isEqualByComparingTo("1");
        assertThat(fxInfo.getFxRate(CurrencyContext.SOURCE).getCurrency()).isEqualTo(CurrencyCode.TRY);
        assertThat(fxInfo.getRate(CurrencyContext.SOURCE)).isEqualByComparingTo("55.97674419");
        assertThat(fxInfo.getFxRate(CurrencyContext.DESTINATION).getCurrency()).isEqualTo(CurrencyCode.USD);
        assertThat(fxInfo.getRate(CurrencyContext.DESTINATION)).isEqualByComparingTo("1.16279070");
    }

    @Test
    void lockedFxInfoRejectsALockInAnotherBaseCurrency() {
        String email = "customer@example.com";
        String lockId = "123e4567-e89b-12d3-a456-426614174000";

        given(rateLockCache.get(email, lockId))
                .willReturn(Optional.of(new FxRateLockResponse(lockId, NOW, CurrencyCode.USD, Map.of(
                        CurrencyCode.USD, BigDecimal.ONE,
                        CurrencyCode.TRY, new BigDecimal("48.14")
                ))));

        assertThatThrownBy(() -> fxRateService.getLockedFxInfo(email, lockId, CurrencyCode.TRY, CurrencyCode.TRY, CurrencyCode.USD))
                .isInstanceOf(FxRateLockUnavailableException.class)
                .hasMessage("The base currency in the cached fx rate must be the same as the requested currency");
    }

    @ParameterizedTest
    @EnumSource(CurrencyCode.class)
    void getRatesReturnsNormalizedImmutableRatesWithoutCreatingLock(CurrencyCode baseCurrency) {
        given(rateCache.getLatestRates())
                .willReturn(providerRates);

        Map<CurrencyCode, BigDecimal> rates = fxRateService.getRates(baseCurrency);

        assertThat(rates.keySet())
                .isEqualTo(providerRates.rates().keySet());

        assertThat(rates.get(baseCurrency))
                .isEqualByComparingTo(BigDecimal.ONE);

        BigDecimal baseRate = providerRates.rates().get(baseCurrency);

        providerRates.rates().forEach((currency, rate) ->
                assertThat(rates.get(currency))
                        .isEqualByComparingTo(rate.divide(baseRate, 8, RoundingMode.HALF_EVEN))
        );

        assertThatThrownBy(() -> rates.put(baseCurrency, BigDecimal.TEN))
                .isInstanceOf(UnsupportedOperationException.class);

        verify(rateCache, times(1))
                .getLatestRates();

        verifyNoInteractions(rateLockCache, properties);
    }
}
