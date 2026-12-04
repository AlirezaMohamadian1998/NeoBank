package com.neobank.neobank.savings;

import com.neobank.neobank.savings.dto.InterestBreakdownLineResponse;
import com.neobank.neobank.savings.dto.InterestTierResponse;
import com.neobank.neobank.savings.dto.SavingsInterestResponse;
import com.neobank.neobank.savings.dto.SavingsInterestRateResponse;
import lombok.experimental.UtilityClass;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@UtilityClass
public class SavingsInterestMapper {

    public static SavingsInterestResponse toResponse(List<InterestBreakdownLine> accruedLines, LocalDate nextPaymentDate) {
        return new SavingsInterestResponse(
                accruedLines.stream()
                        .map(InterestBreakdownLine::getAmount)
                        .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add),
                accruedLines.stream()
                        .map(SavingsInterestMapper::toLineResponse)
                        .toList(),
                nextPaymentDate
        );
    }

    public static InterestBreakdownLineResponse toLineResponse(InterestBreakdownLine line) {
        return new InterestBreakdownLineResponse(
                line.getLowerLimit(),
                line.getAnnualRate(),
                line.getStartDate(),
                line.getEndDate(),
                line.getAmount()
        );
    }

    public static SavingsInterestRateResponse toSavingsInterestRateResponse(InterestRateSchedule schedule) {
        return new SavingsInterestRateResponse(
                schedule.getCurrency(),
                schedule.getEffectiveDate(),
                schedule.getMinimumBalance(),
                schedule.getTiers().stream()
                        .map(tier -> new InterestTierResponse(tier.getLowerLimit(), tier.getAnnualRate()))
                        .toList()
        );
    }
}
