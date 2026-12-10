package com.neobank.neobank.savings;

import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.PostgresTestContainerConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// every currency has the seeded schedule from 2026-12-04
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import({PostgresTestContainerConfiguration.class, MutableClockConfiguration.class})
class SavingsInterestRateIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private InterestRateScheduleRepository interestRateScheduleRepository;

    private final List<InterestRateSchedule> addedSchedules = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        interestRateScheduleRepository.deleteAll(addedSchedules);
        mutableClock.reset();
    }

    @Test
    void everyCurrencyShowsTheScheduleInForceWithItsTiers() throws Exception {
        getRates("2027-01-10T10:00:00Z")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].currency", contains("USD", "EUR", "GBP", "TRY")))
                .andExpect(jsonPath("$[3].effectiveDate").value("2026-12-04"))
                .andExpect(jsonPath("$[3].minimumBalance").value(2500.00))
                .andExpect(jsonPath("$[3].tiers[*].lowerLimit", contains(0.00, 50000.00, 250000.00)))
                .andExpect(jsonPath("$[3].tiers[*].annualRate", contains(0.35, 0.40, 0.45)))
                .andExpect(jsonPath("$[0].minimumBalance").value(250.00))
                .andExpect(jsonPath("$[0].tiers[*].annualRate", contains(0.005, 0.015)));
    }

    @Test
    void aNewScheduleReplacesTheOldOneFromItsEffectiveDate() throws Exception {
        addUsdSchedule(LocalDate.of(2027, 1, 10), "0.0200");

        getRates("2027-01-09T23:59:59Z")
                .andExpect(jsonPath("$[0].effectiveDate").value("2026-12-04"));

        getRates("2027-01-10T00:00:00Z")
                .andExpect(jsonPath("$[0].effectiveDate").value("2027-01-10"))
                .andExpect(jsonPath("$[0].tiers[*].annualRate", contains(0.02)));
    }

    @Test
    void aCurrencyIsLeftOutBeforeItsFirstScheduleTakesEffect() throws Exception {
        getRates("2026-12-03T10:00:00Z")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void ratesRequireLogin() throws Exception {
        mockMvc.perform(get("/api/savings/interest-rates"))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions getRates(String at) throws Exception {
        mutableClock.setInstant(Instant.parse(at));

        return mockMvc.perform(get("/api/savings/interest-rates").with(user("customer@example.com")));
    }

    private void addUsdSchedule(LocalDate effectiveDate, String annualRate) {
        TreeMap<BigDecimal, BigDecimal> rates = new TreeMap<>();
        rates.put(BigDecimal.ZERO, new BigDecimal(annualRate));
        addedSchedules.add(interestRateScheduleRepository.save(
                InterestRateSchedule.createNew(CurrencyCode.USD, effectiveDate, new BigDecimal("250"), rates)
        ));
    }
}
