package com.neobank.neobank.loan.collection;

import com.neobank.neobank.loan.LoanRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;

@Slf4j
@Component
@RequiredArgsConstructor
public class LoanCollectionJob {

    private final LoanRepository loanRepository;

    private final LoanCollectionService loanCollectionService;

    private final Clock clock;

    @Scheduled(cron = "${loan-collections.cron:0 30 0 * * *}", zone = "UTC")
    public void collectDueInstallments() {
        LocalDate today = LocalDate.now(clock);

        for(Long loanId : loanRepository.findIdsWithInstallmentDueBy(today)) {
            try {
                loanCollectionService.collectDueInstallments(loanId, today);
            } catch(RuntimeException e) {
                log.error("Collecting due installments failed for loan {}", loanId, e);
            }
        }
    }
}
