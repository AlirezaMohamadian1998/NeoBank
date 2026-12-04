package com.neobank.neobank.savings;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class SavingsInterestServiceTest {

    @Test
    void anAccountOpenedOnTheFirstIsPaidOnTheFirst() {
        LocalDate openingDay = LocalDate.of(2027, 1, 1);

        assertThat(SavingsInterestService.getNextPaymentDate(openingDay, openingDay)).isEqualTo(LocalDate.of(2027, 2, 1));
        assertThat(SavingsInterestService.getNextPaymentDate(openingDay, LocalDate.of(2027, 1, 31))).isEqualTo(LocalDate.of(2027, 2, 1));
    }

    @Test
    void theNextPaymentDateIsLaterThisMonthWhenThePaymentDayIsStillAhead() {
        LocalDate openingDay = LocalDate.of(2026, 11, 14);

        assertThat(SavingsInterestService.getNextPaymentDate(openingDay, LocalDate.of(2027, 1, 13))).isEqualTo(LocalDate.of(2027, 1, 14));
        assertThat(SavingsInterestService.getNextPaymentDate(openingDay, LocalDate.of(2027, 1, 14))).isEqualTo(LocalDate.of(2027, 2, 14));
    }

    @Test
    void anAccountOpenedOnThe28thIsPaidOnThe28thEvenInFebruary() {
        LocalDate openingDay = LocalDate.of(2027, 1, 28);

        assertThat(SavingsInterestService.getNextPaymentDate(openingDay, openingDay)).isEqualTo(LocalDate.of(2027, 2, 28));
    }

    @Test
    void anAccountOpenedAfterThe28thIsPaidOnThe28th() {
        assertThat(SavingsInterestService.getNextPaymentDate(LocalDate.of(2027, 1, 29), LocalDate.of(2027, 1, 29)))
                .isEqualTo(LocalDate.of(2027, 2, 28));
        assertThat(SavingsInterestService.getNextPaymentDate(LocalDate.of(2027, 1, 31), LocalDate.of(2027, 1, 31)))
                .isEqualTo(LocalDate.of(2027, 2, 28));
        assertThat(SavingsInterestService.getNextPaymentDate(LocalDate.of(2027, 1, 31), LocalDate.of(2027, 2, 28)))
                .isEqualTo(LocalDate.of(2027, 3, 28));
    }
}
