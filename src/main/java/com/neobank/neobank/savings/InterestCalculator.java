package com.neobank.neobank.savings;

import com.neobank.neobank.transaction.LedgerEntry;
import lombok.experimental.UtilityClass;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

@UtilityClass
public class InterestCalculator {

    private static final BigDecimal DAYS_PER_YEAR = BigDecimal.valueOf(365);

    // openingBalance is the Daily Balance of the day before periodStart; periodEnd is exclusive
    public static List<InterestBreakdownLine> calculateBreakdown(
            LocalDate periodStart,
            LocalDate periodEnd,
            BigDecimal openingBalance,
            List<LedgerEntry> entries,
            List<InterestRateSchedule> schedules
    ) {
        Map<LocalDate, BigDecimal> dailyBalanceByEntryDay = new HashMap<>();

        // a later entry on the same day overwrites the earlier one, so each entry day keeps its last balance
        entries.stream()
                .sorted(Comparator.comparing(LedgerEntry::getCreatedAt)
                        .thenComparing(LedgerEntry::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .forEach(entry -> dailyBalanceByEntryDay.put(LocalDate.ofInstant(entry.getCreatedAt(), ZoneOffset.UTC), entry.getBalanceAfter()));

        List<InterestRateSchedule> schedulesOldestFirst = schedules.stream()
                .sorted(Comparator.comparing(InterestRateSchedule::getEffectiveDate))
                .toList();

        List<InterestBreakdownLine> lines = new ArrayList<>();
        BigDecimal dailyBalance = openingBalance;
        LocalDate day = periodStart;

        for(int i = 0; i < schedulesOldestFirst.size(); i++) {
            InterestRateSchedule schedule = schedulesOldestFirst.get(i);
            LocalDate startDate = Collections.max(List.of(periodStart, schedule.getEffectiveDate()));
            LocalDate endDate = i + 1 < schedulesOldestFirst.size()
                    ? Collections.min(List.of(periodEnd, schedulesOldestFirst.get(i + 1).getEffectiveDate()))
                    : periodEnd;

            if(!startDate.isBefore(endDate)) {
                continue;
            }

            // replay entries on days no schedule covers, so the balance is right when earning starts
            while(day.isBefore(startDate)) {
                dailyBalance = dailyBalanceByEntryDay.getOrDefault(day, dailyBalance);
                day = day.plusDays(1);
            }

            // summed at full precision; divided by 365 and rounded only once per line
            Map<BigDecimal, BigDecimal> annualInterestSums = new LinkedHashMap<>();

            while(day.isBefore(endDate)) {
                // a day without entries keeps the previous day's balance
                dailyBalance = dailyBalanceByEntryDay.getOrDefault(day, dailyBalance);

                schedule.getAnnualInterestByTier(dailyBalance).forEach((lowerLimit, annualInterest) ->
                        annualInterestSums.merge(lowerLimit, annualInterest, BigDecimal::add)
                );

                day = day.plusDays(1);
            }

            annualInterestSums.forEach((lowerLimit, annualInterestSum) -> lines.add(InterestBreakdownLine.createNew(
                    schedule,
                    lowerLimit,
                    startDate,
                    endDate,
                    annualInterestSum.divide(DAYS_PER_YEAR, 2, RoundingMode.DOWN)
            )));
        }

        return lines;
    }
}
