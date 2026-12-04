package com.neobank.neobank.savings;

import com.neobank.neobank.shared.money.CurrencyCode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface InterestRateScheduleRepository extends JpaRepository<InterestRateSchedule, Long> {

    boolean existsByCurrencyAndEffectiveDateLessThanEqual(CurrencyCode currency, LocalDate date);

    Optional<InterestRateSchedule> findFirstByCurrencyAndEffectiveDateLessThanEqualOrderByEffectiveDateDesc(CurrencyCode currency, LocalDate date);

    // the schedule in force on periodStart plus those taking effect before periodEnd; with none in force yet, only the latter
    @Query("""
            select s from InterestRateSchedule s
            where s.currency = :currency
              and s.effectiveDate < :periodEnd
              and s.effectiveDate >= coalesce(
                  (select max(earlier.effectiveDate) from InterestRateSchedule earlier
                   where earlier.currency = :currency and earlier.effectiveDate <= :periodStart),
                  :periodStart)
            order by s.effectiveDate
            """)
    List<InterestRateSchedule> findApplyingDuring(
            @Param("currency") CurrencyCode currency,
            @Param("periodStart") LocalDate periodStart,
            @Param("periodEnd") LocalDate periodEnd
    );
}
