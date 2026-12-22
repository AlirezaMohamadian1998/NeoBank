package com.neobank.neobank.reconciliation;

import com.neobank.neobank.jobrun.JobRunRecorder;
import com.neobank.neobank.jobrun.ScheduledJob;
import com.neobank.neobank.ledger.LedgerAccountRepository;
import com.neobank.neobank.transaction.BankTransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class ReconciliationJob {

    private final LedgerAccountRepository ledgerAccountRepository;

    private final BankTransactionRepository bankTransactionRepository;

    private final JobRunRecorder jobRunRecorder;

    @Scheduled(cron = "${reconciliation.cron}", zone = "UTC")
    @SchedulerLock(name = "reconciliation")
    public void runScheduled() {
        jobRunRecorder.record(ScheduledJob.RECONCILIATION, () -> {
            ReconciliationResult result = reconcile();
            return result.balanceMismatches().size() + result.unbalancedTransactions().size();
        });
    }

    // Checks every account and every transaction in full each night, so a missed night leaves nothing unchecked
    public ReconciliationResult reconcile() {
        ReconciliationResult result = new ReconciliationResult(
                ledgerAccountRepository.findBalanceMismatches(),
                bankTransactionRepository.findUnbalanced()
        );

        result.balanceMismatches().forEach(mismatch -> log.error(
                "Reconciliation: ledger account {} has a stored balance of {} but its applied entries total {}",
                mismatch.getLedgerReference(), mismatch.getStoredBalance(), mismatch.getAppliedEntriesTotal()));

        result.unbalancedTransactions().forEach(transaction -> log.error(
                "Reconciliation: transaction {} debits and credits in {} differ by {}",
                transaction.getReference(), transaction.getCurrency(), transaction.getDifference()));

        log.info("Reconciliation finished: {} balance mismatches, {} unbalanced transactions",
                result.balanceMismatches().size(), result.unbalancedTransactions().size());

        return result;
    }

    // the startup run catches up a night missed while the app was down; the self-call skips the lock, so every instance checks
    @EventListener(value = ApplicationReadyEvent.class, condition = "@environment.getProperty('scheduling.enabled', 'true') == 'true'")
    public void catchUpOnStartup() {
        runScheduled();
    }
}
