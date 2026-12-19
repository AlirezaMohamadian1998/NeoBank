package com.neobank.neobank.inbox;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.creditaccount.statement.CreditStatement;
import com.neobank.neobank.creditaccount.statement.CreditStatementService;
import com.neobank.neobank.creditaccount.statement.StatementIssued;
import com.neobank.neobank.creditaccount.statement.StatementPaymentReminder;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.loan.InstallmentDueSoon;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.loan.collection.LoanCollectionService;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.outbox.AggregateType;
import com.neobank.neobank.outbox.EventHeaders;
import com.neobank.neobank.outbox.OutboxEventRepository;
import com.neobank.neobank.outbox.OutboxPublisher;
import com.neobank.neobank.shared.KafkaTestContainerConfiguration;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.TestContainerConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.TransactionIntegrationTestSupport;
import com.neobank.neobank.transaction.TransactionType;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest
@ActiveProfiles("integration")
@Import({TestContainerConfiguration.class, KafkaTestContainerConfiguration.class, MutableClockConfiguration.class})
class PaymentReminderJobIntegrationTest extends TransactionIntegrationTestSupport {

    @Autowired
    private PaymentReminderJob paymentReminderJob;

    @Autowired
    private CreditStatementService creditStatementService;

    @Autowired
    private LoanCollectionService loanCollectionService;

    @Autowired
    private LedgerPostingService ledgerPostingService;

    @Autowired
    private ReferenceGenerator referenceGenerator;

    @Autowired
    private OutboxPublisher outboxPublisher;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private MutableClock mutableClock;

    private CreditAccount creditAccount;

    @BeforeEach
    void setUpReminderFixture() {
        outboxEventRepository.deleteAll();
        internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.INTEREST_INCOME,
                LedgerAccount.createNew("9d3c8a21d9e64b5fa2c17e9084bd6d34", LedgerAccountType.INCOME, CurrencyCode.USD, null, null)
        ));
        internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.FEE_INCOME,
                LedgerAccount.createNew("4f1e2b7c8a9d40e6b3c5d7e9f0a1b2c3", LedgerAccountType.INCOME, CurrencyCode.USD, null, null)
        ));
        internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.INTEREST_INCOME,
                LedgerAccount.createNew("e1".repeat(16), LedgerAccountType.INCOME, CurrencyCode.TRY, null, null)
        ));
        internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.FEE_INCOME,
                LedgerAccount.createNew("e2".repeat(16), LedgerAccountType.INCOME, CurrencyCode.TRY, null, null)
        ));

        mutableClock.setInstant(Instant.parse("2026-01-15T10:00:00Z"));
        creditAccount = creditAccountRepository.save(CreditAccount.createNew(
                "55".repeat(7),
                "5".repeat(32),
                customer,
                CurrencyCode.USD,
                new BigDecimal("5000.00"),
                new BigDecimal("0.2499"),
                LocalDate.of(2026, 1, 15)
        ));
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void statementDueFourDaysOutGetsNothing() {
        CreditStatement statement = issueStatementFor("1000.00");

        runJobOn(statement.getDueDate().minusDays(4));

        assertThat(outboxEventRepository.findAll())
                .filteredOn(event -> StatementPaymentReminder.TYPE.equals(event.getType()))
                .isEmpty();
    }

    @Test
    void unpaidStatementGetsDueSoonAndDueTodayReminders() {
        CreditStatement statement = issueStatementFor("1000.00");
        LocalDate dueDate = statement.getDueDate();

        runJobOn(dueDate.minusDays(3));
        outboxPublisher.publishPendingEvents();

        awaitNotifications(1);
        assertThat(notifications()).singleElement().satisfies(soon -> {
            assertThat(soon.getKind()).isEqualTo(NotificationKind.STATEMENT_DUE_SOON);
            assertThat(soon.getTargetReference()).isEqualTo(statement.getStatementReference());
            assertThat(soon.getDueDate()).isEqualTo(dueDate);
            assertThat(soon.getTitle()).isEqualTo("Credit Statement Due Soon");
            assertThat(soon.getMessage()).isEqualTo(
                    "Your minimum payment of 30.00 USD is due by %s. Pay at least this amount to avoid a Late Fee, or 1000.00 USD in full to avoid interest."
                            .formatted(dueDate)
            );
        });

        runJobOn(dueDate);
        outboxPublisher.publishPendingEvents();

        awaitNotifications(2);
        assertThat(notifications())
                .filteredOn(n -> n.getKind() == NotificationKind.STATEMENT_DUE_TODAY)
                .singleElement().satisfies(today -> {
                    assertThat(today.getTargetReference()).isEqualTo(statement.getStatementReference());
                    assertThat(today.getDueDate()).isEqualTo(dueDate);
                    assertThat(today.getTitle()).isEqualTo("Credit Statement Due Today");
                    assertThat(today.getMessage()).isEqualTo(
                            "Your minimum payment of 30.00 USD is due by %s. Pay at least this amount to avoid a Late Fee, or 1000.00 USD in full to avoid interest."
                                    .formatted(dueDate)
                    );
                });
    }

    @Test
    void paidInFullStatementGetsNoReminder() {
        CreditStatement statement = issueStatementFor("1000.00");
        LocalDate dueDate = statement.getDueDate();

        repayCreditAccount("1000.00", "2026-02-20T10:00:00Z");
        outboxEventRepository.deleteAll();

        runJobOn(dueDate.minusDays(2));
        runJobOn(dueDate);
        outboxPublisher.publishPendingEvents();

        String sentinelRef = sendCreditAccountSentinel();
        awaitNotifications(1);
        assertThat(notifications()).singleElement()
                .extracting(Notification::getTargetReference)
                .isEqualTo(sentinelRef);
    }

    @Test
    void statementPaidInFullAfterJobRanWritesNothing() {
        CreditStatement statement = issueStatementFor("1000.00");
        LocalDate dueDate = statement.getDueDate();

        runJobOn(dueDate.minusDays(2));
        repayCreditAccount("1000.00", "2026-03-10T12:00:00Z");
        outboxPublisher.publishPendingEvents();

        String sentinelRef = sendCreditAccountSentinel();
        awaitNotifications(1);
        assertThat(notifications()).singleElement()
                .extracting(Notification::getTargetReference)
                .isEqualTo(sentinelRef);
    }

    @Test
    void statementReminderRecordedBeforeDueDateButConsumedOnDueDateWritesDueToday() {
        CreditStatement statement = issueStatementFor("1000.00");
        LocalDate dueDate = statement.getDueDate();

        runJobOn(dueDate.minusDays(2));
        mutableClock.setInstant(dueDate.atTime(9, 0).toInstant(ZoneOffset.UTC));
        outboxPublisher.publishPendingEvents();

        awaitNotifications(1);
        assertThat(notifications()).singleElement().satisfies(today -> {
            assertThat(today.getKind()).isEqualTo(NotificationKind.STATEMENT_DUE_TODAY);
            assertThat(today.getTargetReference()).isEqualTo(statement.getStatementReference());
            assertThat(today.getDueDate()).isEqualTo(dueDate);
            assertThat(today.getTitle()).isEqualTo("Credit Statement Due Today");
        });
    }

    @Test
    void statementReminderConsumedAfterDueDateWritesNothing() {
        CreditStatement statement = issueStatementFor("1000.00");
        LocalDate dueDate = statement.getDueDate();

        runJobOn(dueDate);
        mutableClock.setInstant(dueDate.plusDays(1).atTime(9, 0).toInstant(ZoneOffset.UTC));
        outboxPublisher.publishPendingEvents();

        String sentinelRef = sendCreditAccountSentinel();
        awaitNotifications(1);
        assertThat(notifications()).singleElement()
                .extracting(Notification::getTargetReference)
                .isEqualTo(sentinelRef);
    }

    @Test
    void statementWithMinimumMetGetsPayRemainingWording() {
        CreditStatement statement = issueStatementFor("1000.00");
        LocalDate dueDate = statement.getDueDate();

        repayCreditAccount("100.00", "2026-02-20T10:00:00Z");
        outboxEventRepository.deleteAll();

        runJobOn(dueDate.minusDays(2));
        outboxPublisher.publishPendingEvents();

        awaitNotifications(1);
        assertThat(notifications()).singleElement().satisfies(reminder -> {
            assertThat(reminder.getKind()).isEqualTo(NotificationKind.STATEMENT_DUE_SOON);
            assertThat(reminder.getTargetReference()).isEqualTo(statement.getStatementReference());
            assertThat(reminder.getDueDate()).isEqualTo(dueDate);
            assertThat(reminder.getMessage()).isEqualTo(
                    "You've paid the minimum. Pay the remaining 900.00 USD by %s to avoid interest.".formatted(dueDate)
            );
        });
    }

    @Test
    void rerunningReminderJobWritesNoDuplicateNotification() {
        CreditStatement statement = issueStatementFor("1000.00");
        LocalDate dueDate = statement.getDueDate();

        runJobOn(dueDate.minusDays(3));
        runJobOn(dueDate.minusDays(3));
        outboxPublisher.publishPendingEvents();

        String sentinelRef = sendCreditAccountSentinel();
        awaitNotifications(2);
        assertThat(notifications()).satisfiesExactlyInAnyOrder(
                soon -> assertThat(soon.getKind()).isEqualTo(NotificationKind.STATEMENT_DUE_SOON),
                sentinel -> assertThat(sentinel.getTargetReference()).isEqualTo(sentinelRef)
        );
    }

    @Test
    void missedDueSoonDayIsCaughtUpAndDueTodayOnlyFiresOnDueDate() {
        CreditStatement statement = issueStatementFor("1000.00");
        LocalDate dueDate = statement.getDueDate();

        // Missed both dueDate-3 and dueDate-2; running on dueDate-1 still catches up STATEMENT_DUE_SOON
        runJobOn(dueDate.minusDays(1));
        outboxPublisher.publishPendingEvents();

        awaitNotifications(1);
        assertThat(notifications()).singleElement().satisfies(soon -> {
            assertThat(soon.getKind()).isEqualTo(NotificationKind.STATEMENT_DUE_SOON);
            assertThat(soon.getDueDate()).isEqualTo(dueDate);
        });

        // Running after the due date does not send STATEMENT_DUE_TODAY
        outboxEventRepository.deleteAll();
        runJobOn(dueDate.plusDays(1));

        assertThat(outboxEventRepository.findAll())
                .filteredOn(event -> StatementPaymentReminder.TYPE.equals(event.getType()))
                .isEmpty();
    }

    @Test
    void upcomingLoanInstallmentNotifiesWithinWindowAndSupportsUnnamedAccount() {
        Account unnamedRepayment = accountRepository.save(Account.createNew(
                "99887766554321", "9".repeat(32), null, AccountType.CURRENT, customer, CurrencyCode.TRY
        ));

        String namedLoanRef = takeLoan(
                new LoanApplicationRequest(new BigDecimal("20000.00"), 6, account.getAccountNumber(), account.getAccountNumber()),
                "1".repeat(32)
        );
        String unnamedLoanRef = takeLoan(
                new LoanApplicationRequest(new BigDecimal("20000.00"), 6, account.getAccountNumber(), unnamedRepayment.getAccountNumber()),
                "2".repeat(32)
        );
        outboxEventRepository.deleteAll();

        Loan namedLoan = loanRepository.findByLoanReferenceAndCustomer_Email(namedLoanRef, customer.getEmail()).orElseThrow();
        LoanInstallment firstInstallment = namedLoan.getInstallments().getFirst();
        LocalDate dueDate = firstInstallment.getDueDate();

        // 4 days out: outside window
        runJobOn(dueDate.minusDays(4));
        assertThat(outboxEventRepository.findAll())
                .filteredOn(event -> InstallmentDueSoon.TYPE.equals(event.getType()))
                .isEmpty();

        // 2 days out: inside window for both loans
        runJobOn(dueDate.minusDays(2));
        outboxPublisher.publishPendingEvents();

        awaitNotifications(2);
        assertThat(notifications()).satisfiesExactlyInAnyOrder(
                named -> {
                    assertThat(named.getKind()).isEqualTo(NotificationKind.INSTALLMENT_DUE_SOON);
                    assertThat(named.getTargetReference()).isEqualTo(namedLoanRef);
                    assertThat(named.getDueDate()).isEqualTo(dueDate);
                    assertThat(named.getTitle()).isEqualTo("Loan Installment Due Soon");
                    assertThat(named.getMessage()).isEqualTo(
                            "Your installment of %s TRY will be collected from Private Account, ending in 0987 on %s."
                                    .formatted(firstInstallment.getAmount().toPlainString(), dueDate)
                    );
                },
                unnamed -> {
                    assertThat(unnamed.getKind()).isEqualTo(NotificationKind.INSTALLMENT_DUE_SOON);
                    assertThat(unnamed.getTargetReference()).isEqualTo(unnamedLoanRef);
                    assertThat(unnamed.getDueDate()).isEqualTo(dueDate);
                    assertThat(unnamed.getTitle()).isEqualTo("Loan Installment Due Soon");
                    assertThat(unnamed.getMessage()).isEqualTo(
                            "Your installment of %s TRY will be collected from account ending in 4321 on %s."
                                    .formatted(firstInstallment.getAmount().toPlainString(), dueDate)
                    );
                }
        );

        // On the due date itself: collection handles it, so no InstallmentDueSoon event is recorded
        outboxEventRepository.deleteAll();
        runJobOn(dueDate);
        assertThat(outboxEventRepository.findAll())
                .filteredOn(event -> InstallmentDueSoon.TYPE.equals(event.getType()))
                .isEmpty();
    }

    @Test
    void installmentPaidAfterJobRanWritesNothing() {
        creditAndSave(account, new BigDecimal("40000.00"));
        String loanRef = takeLoan(
                new LoanApplicationRequest(new BigDecimal("20000.00"), 6, account.getAccountNumber(), account.getAccountNumber()),
                "1".repeat(32)
        );
        outboxEventRepository.deleteAll();

        Loan loan = loanRepository.findByLoanReferenceAndCustomer_Email(loanRef, customer.getEmail()).orElseThrow();
        LocalDate firstDueDate = loan.getInstallments().get(0).getDueDate();
        LocalDate secondDueDate = loan.getInstallments().get(1).getDueDate();

        runJobOn(firstDueDate.minusDays(2));
        loanCollectionService.collectDueInstallments(loan.getId(), firstDueDate);
        // Remove the Loan Repayment transaction event so only the InstallmentDueSoon reminder is published
        outboxEventRepository.deleteAll(outboxEventRepository.findAll().stream()
                .filter(event -> !InstallmentDueSoon.TYPE.equals(event.getType()))
                .toList());
        outboxPublisher.publishPendingEvents();

        // Sentinel on the same single-partition LOAN topic (the second, unpaid installment) proves the paid first one was already dropped
        sendLoanSentinel(loanRef, secondDueDate);
        awaitNotifications(1);
        assertThat(notifications()).singleElement().satisfies(sentinel -> {
            assertThat(sentinel.getKind()).isEqualTo(NotificationKind.INSTALLMENT_DUE_SOON);
            assertThat(sentinel.getDueDate()).isEqualTo(secondDueDate);
        });
    }

    @Test
    void installmentDueSoonConsumedOnItsDueDateWritesNothing() {
        String loanRef = takeLoan(
                new LoanApplicationRequest(new BigDecimal("20000.00"), 6, account.getAccountNumber(), account.getAccountNumber()),
                "1".repeat(32)
        );
        outboxEventRepository.deleteAll();

        Loan loan = loanRepository.findByLoanReferenceAndCustomer_Email(loanRef, customer.getEmail()).orElseThrow();
        LocalDate firstDueDate = loan.getInstallments().get(0).getDueDate();
        LocalDate secondDueDate = loan.getInstallments().get(1).getDueDate();

        runJobOn(firstDueDate.minusDays(2));
        mutableClock.setInstant(firstDueDate.atTime(9, 0).toInstant(ZoneOffset.UTC));
        outboxPublisher.publishPendingEvents();

        // Sentinel on the same single-partition LOAN topic (the second, still-future installment) proves the due-today first one was dropped
        sendLoanSentinel(loanRef, secondDueDate);
        awaitNotifications(1);
        assertThat(notifications()).singleElement().satisfies(sentinel -> {
            assertThat(sentinel.getKind()).isEqualTo(NotificationKind.INSTALLMENT_DUE_SOON);
            assertThat(sentinel.getDueDate()).isEqualTo(secondDueDate);
        });
    }

    private CreditStatement issueStatementFor(String purchaseAmount) {
        postCreditEntry(TransactionType.CARD_PURCHASE, EntryDirection.DEBIT, EntryDirection.CREDIT, purchaseAmount, "2026-01-20T10:00:00Z");
        Instant statementInstant = Instant.parse("2026-02-15T00:15:00Z");
        mutableClock.setInstant(statementInstant);
        creditStatementService.closeCyclesAndChargeLateFeesUpTo(
                creditAccount.getId(), LocalDate.ofInstant(statementInstant, ZoneOffset.UTC)
        );
        outboxEventRepository.deleteAll();
        return creditStatementRepository.findFirstByCreditAccountOrderByStatementDateDesc(creditAccount).orElseThrow();
    }

    private void repayCreditAccount(String amount, String at) {
        postCreditEntry(TransactionType.CREDIT_CARD_REPAYMENT, EntryDirection.CREDIT, EntryDirection.DEBIT, amount, at);
    }

    private void postCreditEntry(
            TransactionType type,
            EntryDirection cardDirection,
            EntryDirection settlementDirection,
            String amount,
            String at
    ) {
        mutableClock.setInstant(Instant.parse(at));
        transactionTemplate.executeWithoutResult(status -> {
            LedgerAccount cardLedger = ledgerAccountRepository.findById(creditAccount.getLedgerAccount().getId()).orElseThrow();
            LedgerAccount settlementLedger = ledgerAccountRepository.findById(internalAccountUSD.getLedgerAccount().getId()).orElseThrow();
            BankTransaction tx = BankTransaction.createNew(
                    new BigDecimal(amount), CurrencyCode.USD, type, referenceGenerator.generate(), null
            );
            ledgerPostingService.post(tx, cardLedger, cardDirection, new BigDecimal(amount));
            ledgerPostingService.post(tx, settlementLedger, settlementDirection, new BigDecimal(amount));
            tx.complete();
            bankTransactionRepository.save(tx);
        });
    }

    private void runJobOn(LocalDate date) {
        mutableClock.setInstant(date.atTime(0, 20).toInstant(ZoneOffset.UTC));
        paymentReminderJob.sendPaymentReminders();
    }

    private String sendCreditAccountSentinel() {
        String sentinelRef = referenceGenerator.generate();
        ProducerRecord<String, String> record = new ProducerRecord<>(
                AggregateType.CREDIT_ACCOUNT.getTopic(),
                creditAccount.getAccountNumber(),
                objectMapper.writeValueAsString(new StatementIssued(
                        sentinelRef, customer.getId(), BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2),
                        LocalDate.of(2026, 4, 12), CurrencyCode.USD
                ))
        );
        record.headers()
                .add(EventHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.TYPE, StatementIssued.TYPE.getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, String.valueOf(StatementIssued.VERSION).getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record);
        return sentinelRef;
    }

    private void sendLoanSentinel(String loanRef, LocalDate futureDueDate) {
        ProducerRecord<String, String> record = new ProducerRecord<>(
                AggregateType.LOAN.getTopic(),
                loanRef,
                objectMapper.writeValueAsString(new InstallmentDueSoon(loanRef, futureDueDate))
        );
        record.headers()
                .add(EventHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.TYPE, InstallmentDueSoon.TYPE.getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, String.valueOf(InstallmentDueSoon.VERSION).getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record);
    }

    private List<Notification> notifications() {
        return notificationRepository.findByCustomer_Email(customer.getEmail(), Pageable.unpaged()).getContent();
    }

    private void awaitNotifications(int expected) {
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(notifications()).hasSize(expected));
    }
}
