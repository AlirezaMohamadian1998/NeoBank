package com.neobank.neobank.reconciliation;

import com.neobank.neobank.jobrun.JobRunRecorder;
import com.neobank.neobank.jobrun.ScheduledJob;
import com.neobank.neobank.ledger.LedgerAccountRepository;
import com.neobank.neobank.transaction.BankTransactionRepository;
import com.neobank.neobank.transaction.LedgerEntryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

@Slf4j
@Component
@RequiredArgsConstructor
public class ReconciliationJob {

    // An entry is normally applied within seconds; a day lets a Kafka outage pass and still leaves time to retry a dead letter
    private static final Duration MAX_PROJECTION_DELAY = Duration.ofDays(1);

    private final LedgerAccountRepository ledgerAccountRepository;

    private final BankTransactionRepository bankTransactionRepository;

    private final LedgerEntryRepository ledgerEntryRepository;

    private final JobRunRecorder jobRunRecorder;

    private final Clock clock;

    @Scheduled(cron = "${reconciliation.cron}", zone = "UTC")
    @SchedulerLock(name = "reconciliation")
    public void runScheduled() {
        jobRunRecorder.record(ScheduledJob.RECONCILIATION, () -> {
            ReconciliationResult result = reconcile();
            return result.balanceMismatches().size() + result.unbalancedTransactions().size() + result.unappliedInternalEntries().size();
        });
    }

    // Checks every account and every transaction in full each night, so a missed night leaves nothing unchecked
    public ReconciliationResult reconcile() {
        ReconciliationResult result = new ReconciliationResult(
                ledgerAccountRepository.findBalanceMismatches(),
                bankTransactionRepository.findUnbalanced(),
                ledgerEntryRepository.findUnappliedInternalEntriesCreatedBefore(Instant.now(clock).minus(MAX_PROJECTION_DELAY))
        );

        result.balanceMismatches().forEach(mismatch -> log.error(
                "Reconciliation: ledger account {} has a stored balance of {} but its applied entries total {}",
                mismatch.getLedgerReference(), mismatch.getStoredBalance(), mismatch.getAppliedEntriesTotal()));

        result.unbalancedTransactions().forEach(transaction -> log.error(
                "Reconciliation: transaction {} debits and credits in {} differ by {}",
                transaction.getReference(), transaction.getCurrency(), transaction.getDifference()));

        result.unappliedInternalEntries().forEach(unapplied -> log.error(
                "Reconciliation: internal ledger account {} has {} entries never applied to its balance, the oldest from {}",
                unapplied.ledgerReference(), unapplied.entries(), unapplied.oldestCreatedAt()));

        log.info("Reconciliation finished: {} balance mismatches, {} unbalanced transactions, {} internal accounts with unapplied entries",
                result.balanceMismatches().size(), result.unbalancedTransactions().size(), result.unappliedInternalEntries().size());

        return result;
    }

    // the startup run catches up a night missed while the app was down; the self-call skips the lock, so every instance checks
    @EventListener(value = ApplicationReadyEvent.class, condition = "@environment.getProperty('scheduling.enabled', 'true') == 'true'")
    public void catchUpOnStartup() {
        runScheduled();
    }
}
