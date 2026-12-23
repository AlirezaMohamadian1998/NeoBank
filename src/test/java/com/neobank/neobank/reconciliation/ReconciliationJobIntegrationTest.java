package com.neobank.neobank.reconciliation;

import com.neobank.neobank.internalaccount.InternalAccountProjection;
import com.neobank.neobank.jobrun.JobRunRepository;
import com.neobank.neobank.jobrun.ScheduledJob;
import com.neobank.neobank.ledger.InternalEntryPosted;
import com.neobank.neobank.outbox.EventHeaders;
import com.neobank.neobank.outbox.OutboxEvent;
import com.neobank.neobank.outbox.OutboxEventRepository;
import com.neobank.neobank.shared.TestContainerConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionIntegrationTestSupport;
import com.neobank.neobank.transaction.deposit.DepositService;
import com.neobank.neobank.transaction.deposit.dto.DepositRequest;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("integration")
@Import(TestContainerConfiguration.class)
class ReconciliationJobIntegrationTest extends TransactionIntegrationTestSupport {

    @Autowired
    private ReconciliationJob reconciliationJob;

    @Autowired
    private DepositService depositService;

    @Autowired
    private InternalAccountProjection internalAccountProjection;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private JobRunRepository jobRunRepository;

    private String transactionReference;

    // the fixtures give internal accounts a balance without entries; every balance here comes from entries instead
    @BeforeEach
    void depositWithEntriesOnly() {
        outboxEventRepository.deleteAll();
        jdbcTemplate.update("UPDATE ledger_accounts SET balance = 0");

        transactionReference = depositService.deposit(
                new DepositRequest(new BigDecimal("100.00"), null, CurrencyCode.TRY, null),
                account.getAccountNumber(),
                customer.getEmail(),
                IDEMPOTENCY_KEY
        ).transactionReference();
    }

    @Test
    void balancesMatchingTheirAppliedEntriesReportNothingBeforeAndAfterProjection() {
        assertNothingReported(reconciliationJob.reconcile());

        projectTheSettlementEntry();

        assertThat(ledgerAccountRepository.findById(internalAccountTRY.getLedgerAccount().getId()).orElseThrow().getBalance())
                .isEqualByComparingTo("100.00");
        assertNothingReported(reconciliationJob.reconcile());
    }

    // The fixtures replace the seeded accounts, so the migrations run once more in an empty schema
    @Test
    void aNewBankStartsWithoutBalancesThatHaveNoEntries() {
        try {
            Flyway.configure().dataSource(jdbcTemplate.getDataSource()).schemas("new_bank").load().migrate();

            assertThat(jdbcTemplate.queryForList("SELECT balance FROM new_bank.ledger_accounts", BigDecimal.class))
                    .isNotEmpty()
                    .allSatisfy(balance -> assertThat(balance).isZero());
        } finally {
            jdbcTemplate.execute("DROP SCHEMA IF EXISTS new_bank CASCADE");
        }
    }

    @Test
    void aBalanceThatDiffersFromItsEntriesIsReported() {
        jdbcTemplate.update("UPDATE ledger_accounts SET balance = balance + 1 WHERE id = ?", account.getLedgerAccount().getId());

        ReconciliationResult result = reconciliationJob.reconcile();

        assertThat(result.balanceMismatches()).singleElement().satisfies(mismatch -> {
            assertThat(mismatch.getLedgerReference()).isEqualTo(account.getLedgerAccount().getLedgerReference());
            assertThat(mismatch.getStoredBalance()).isEqualByComparingTo("101.00");
            assertThat(mismatch.getAppliedEntriesTotal()).isEqualByComparingTo("100.00");
        });
        assertThat(result.unbalancedTransactions()).isEmpty();
    }

    @Test
    void aTransactionWhoseDebitsAndCreditsDifferIsReported() {
        unbalanceTheNotYetProjectedSettlementEntry();

        ReconciliationResult result = reconciliationJob.reconcile();

        assertThat(result.balanceMismatches()).isEmpty();
        assertThat(result.unbalancedTransactions()).singleElement().satisfies(transaction -> {
            assertThat(transaction.getReference()).isEqualTo(transactionReference);
            assertThat(transaction.getCurrency()).isEqualTo("TRY");
            assertThat(transaction.getDifference()).isEqualByComparingTo("1.00");
        });
    }

    @Test
    void anUnbalancedTransactionFromLongAgoIsStillReported() {
        unbalanceTheNotYetProjectedSettlementEntry();
        jdbcTemplate.update("UPDATE bank_transactions SET created_at = ? WHERE reference = ?",
                Timestamp.from(Instant.now().minus(Duration.ofDays(30))), transactionReference);

        assertThat(reconciliationJob.reconcile().unbalancedTransactions())
                .singleElement()
                .satisfies(transaction -> assertThat(transaction.getReference()).isEqualTo(transactionReference));
    }

    @Test
    void anInternalEntryNotAppliedForOverADayIsReportedUntilItIsProjected() {
        backdateTheSettlementEntryTo(Instant.now().minus(Duration.ofDays(1)).minusSeconds(60));

        ReconciliationResult result = reconciliationJob.reconcile();

        assertThat(result.balanceMismatches()).isEmpty();
        assertThat(result.unappliedInternalEntries()).singleElement().satisfies(unapplied -> {
            assertThat(unapplied.ledgerReference()).isEqualTo(internalAccountTRY.getLedgerAccount().getLedgerReference());
            assertThat(unapplied.entries()).isEqualTo(1);
        });

        projectTheSettlementEntry();

        assertNothingReported(reconciliationJob.reconcile());
    }

    @Test
    void anInternalEntryStillWaitingWithinADayIsNotReported() {
        backdateTheSettlementEntryTo(Instant.now().minus(Duration.ofDays(1)).plusSeconds(60));

        assertNothingReported(reconciliationJob.reconcile());
    }

    @Test
    void everyMismatchCountsAsAFailedItemOfTheJobRun() {
        backdateTheSettlementEntryTo(Instant.now().minus(Duration.ofDays(2)));
        unbalanceTheNotYetProjectedSettlementEntry();
        jdbcTemplate.update("UPDATE ledger_accounts SET balance = balance + 1 WHERE id = ?", account.getLedgerAccount().getId());
        jobRunRepository.deleteAll();

        reconciliationJob.runScheduled();

        assertThat(jobRunRepository.findAll()).singleElement().satisfies(run -> {
            assertThat(run.getJob()).isEqualTo(ScheduledJob.RECONCILIATION);
            assertThat(run.getFailedItems()).isEqualTo(3);
        });
    }

    private void projectTheSettlementEntry() {
        OutboxEvent event = outboxEventRepository.findAll().stream()
                .filter(outboxEvent -> InternalEntryPosted.TYPE.equals(outboxEvent.getType()))
                .findFirst().orElseThrow();
        ConsumerRecord<String, String> record = new ConsumerRecord<>(
                event.getAggregateType().getTopic(), 0, 0L, event.getAggregateId(), event.getPayload()
        );
        record.headers()
                .add(EventHeaders.TYPE, event.getType().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, String.valueOf(event.getEventVersion()).getBytes(StandardCharsets.UTF_8));
        internalAccountProjection.project(record);
    }

    private void backdateTheSettlementEntryTo(Instant createdAt) {
        jdbcTemplate.update("UPDATE ledger_entries SET created_at = ? WHERE ledger_account_id = ?",
                Timestamp.from(createdAt), internalAccountTRY.getLedgerAccount().getId());
    }

    private void unbalanceTheNotYetProjectedSettlementEntry() {
        jdbcTemplate.update("UPDATE ledger_entries SET amount = amount + 1 WHERE ledger_account_id = ?",
                internalAccountTRY.getLedgerAccount().getId());
    }

    private static void assertNothingReported(ReconciliationResult result) {
        assertThat(result.balanceMismatches()).isEmpty();
        assertThat(result.unbalancedTransactions()).isEmpty();
        assertThat(result.unappliedInternalEntries()).isEmpty();
    }
}
