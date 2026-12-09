package com.neobank.neobank.loan.collection;

import com.neobank.neobank.loan.LoanRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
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
    @SchedulerLock(name = "loan-collections")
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

    // the startup run catches up a night missed while the app was down; the self-call skips the lock, so every instance catches up
    @EventListener(value = ApplicationReadyEvent.class, condition = "@environment.getProperty('scheduling.enabled', 'true') == 'true'")
    public void catchUpOnStartup() {
        collectDueInstallments();
    }
}
