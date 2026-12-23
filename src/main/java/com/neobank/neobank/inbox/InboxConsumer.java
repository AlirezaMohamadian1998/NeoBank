package com.neobank.neobank.inbox;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.card.payment.CardAuthorizationReversed;
import com.neobank.neobank.card.payment.CardAuthorized;
import com.neobank.neobank.card.payment.CardPurchaseDetails;
import com.neobank.neobank.card.payment.CardRefundDetails;
import com.neobank.neobank.card.payment.CardRefundDetailsRepository;
import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.creditaccount.CreditAccountRepository;
import com.neobank.neobank.creditaccount.statement.CreditStatement;
import com.neobank.neobank.creditaccount.statement.CreditStatementRepository;
import com.neobank.neobank.creditaccount.statement.CreditStatementService;
import com.neobank.neobank.creditaccount.statement.StatementIssued;
import com.neobank.neobank.creditaccount.statement.StatementPaymentReminder;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.ledger.TransactionCompleted;
import com.neobank.neobank.loan.InstallmentDueSoon;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.loan.LoanInstallmentRepository;
import com.neobank.neobank.loan.LoanRepository;
import com.neobank.neobank.loan.collection.CollectionFailed;
import com.neobank.neobank.outbox.EventBatchHandler;
import com.neobank.neobank.outbox.EventHeaders;
import com.neobank.neobank.outbox.UnknownEventTypeException;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.BankTransactionRepository;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.TransactionType;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.jspecify.annotations.Nullable;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class InboxConsumer {

    private static final Set<TransactionType> SILENT_TYPES = EnumSet.of(
            TransactionType.ACCOUNT_CLOSING_PAYOUT,
            TransactionType.LOAN_INTEREST,
            TransactionType.LOAN_LATE_FEE,
            TransactionType.LOAN_PENALTY_INTEREST
    );

    private final BankTransactionRepository bankTransactionRepository;

    private final AccountRepository accountRepository;

    private final CreditAccountRepository creditAccountRepository;

    private final CreditStatementRepository creditStatementRepository;

    private final CreditStatementService creditStatementService;

    private final CardRefundDetailsRepository cardRefundDetailsRepository;

    private final LoanInstallmentRepository loanInstallmentRepository;

    private final LoanRepository loanRepository;

    private final InboxService inboxService;

    private final EventBatchHandler eventBatchHandler;

    private final ObjectMapper objectMapper;

    private final Clock clock;

    @KafkaListener(
            id = "inbox",
            topics = {
                    "#{T(com.neobank.neobank.outbox.AggregateType).TRANSACTION.topic}",
                    "#{T(com.neobank.neobank.outbox.AggregateType).CARD_AUTHORIZATION.topic}",
                    "#{T(com.neobank.neobank.outbox.AggregateType).LOAN.topic}",
                    "#{T(com.neobank.neobank.outbox.AggregateType).CREDIT_ACCOUNT.topic}"
            },
            batch = "true"
    )
    public void handleAll(List<ConsumerRecord<String, String>> records) {
        eventBatchHandler.handle(records, this::handle);
    }

    @Transactional
    public void handle(ConsumerRecord<String, String> record) {
        String type = EventHeaders.readHeader(record, EventHeaders.TYPE);
        switch (type) {
            case TransactionCompleted.TYPE -> {
                EventHeaders.ensureVersion(record, type, TransactionCompleted.VERSION);
                TransactionCompleted event = objectMapper.readValue(record.value(), TransactionCompleted.class);
                notifyTransaction(event.transactionReference());
            }
            case CardAuthorized.TYPE -> {
                EventHeaders.ensureVersion(record, type, CardAuthorized.VERSION);
                CardAuthorized event = objectMapper.readValue(record.value(), CardAuthorized.class);
                notifyCardAuthorized(event);
            }
            case CardAuthorizationReversed.TYPE -> {
                EventHeaders.ensureVersion(record, type, CardAuthorizationReversed.VERSION);
                CardAuthorizationReversed event = objectMapper.readValue(record.value(), CardAuthorizationReversed.class);
                notifyCardAuthorizationReversed(event);
            }
            case CollectionFailed.TYPE -> {
                EventHeaders.ensureVersion(record, type, CollectionFailed.VERSION);
                CollectionFailed event = objectMapper.readValue(record.value(), CollectionFailed.class);
                notifyCollectionFailed(event);
            }
            case StatementIssued.TYPE -> {
                EventHeaders.ensureVersion(record, type, StatementIssued.VERSION);
                StatementIssued event = objectMapper.readValue(record.value(), StatementIssued.class);
                notifyStatementIssued(event);
            }
            case StatementPaymentReminder.TYPE -> {
                EventHeaders.ensureVersion(record, type, StatementPaymentReminder.VERSION);
                StatementPaymentReminder event = objectMapper.readValue(record.value(), StatementPaymentReminder.class);
                notifyStatementPaymentReminder(event);
            }
            case InstallmentDueSoon.TYPE -> {
                EventHeaders.ensureVersion(record, type, InstallmentDueSoon.VERSION);
                InstallmentDueSoon event = objectMapper.readValue(record.value(), InstallmentDueSoon.class);
                notifyInstallmentDueSoon(event);
            }
            default -> throw new UnknownEventTypeException(type);
        }
    }

    private void notifyCardAuthorized(CardAuthorized event) {
        inboxService.add(
                event.customerId(),
                NotificationKind.CARD_AUTHORIZATION,
                event.authorizationReference(),
                null,
                "Card Payment",
                "Card payment: %s %s at %s with card ••%s.".formatted(
                        event.heldAmount().toPlainString(),
                        event.heldCurrency(),
                        event.merchantName(),
                        event.cardLastFour()
                )
        );
    }

    private void notifyCardAuthorizationReversed(CardAuthorizationReversed event) {
        String message = switch (event.reason()) {
            case RELEASED -> "Your %s %s payment at %s with card ••%s was released. The held money is available again.";
            case EXPIRED -> "Your %s %s payment at %s with card ••%s expired without being captured. The held money is available again.";
        };
        inboxService.add(
                event.customerId(),
                NotificationKind.CARD_AUTHORIZATION_REVERSED,
                event.authorizationReference(),
                null,
                "Card Payment Reverted",
                message.formatted(
                        event.heldAmount().toPlainString(),
                        event.heldCurrency(),
                        event.merchantName(),
                        event.cardLastFour()
                )
        );
    }

    private void notifyCollectionFailed(CollectionFailed event) {
        Loan loan = loanRepository.findByLoanReference(event.loanReference())
                .orElseThrow(() -> new IllegalStateException("Loan not found: " + event.loanReference()));

        String account = event.repaymentAccountName() == null
                ? "account ending in " + event.repaymentAccountLastFour()
                : event.repaymentAccountName() + ", ending in " + event.repaymentAccountLastFour();
        String cause = switch (event.reason()) {
            case INSUFFICIENT_FUNDS -> account + " didn't have enough money";
            case ACCOUNT_FROZEN -> account + " is frozen";
        };

        inboxService.add(
                loan.getCustomer().getId(),
                NotificationKind.COLLECTION_FAILED,
                event.loanReference(),
                event.dueDate(),
                "Failed Collection",
                "We couldn't collect your Loan installment due on %s because %s. %s %s is needed to catch up."
                        .formatted(event.dueDate(), cause, event.amountNeeded().toPlainString(), event.currency())
        );
    }

    private void notifyStatementIssued(StatementIssued event) {
        String message = switch (event.closingBalance().signum()) {
            case 1 -> "Your statement is ready. Your balance is %s %s, with a minimum payment of %s %s due by %s.".formatted(
                    event.closingBalance().toPlainString(), event.currency(),
                    event.minimumPayment().toPlainString(), event.currency(), event.dueDate());
            case -1 -> "Your statement is ready. You have a credit balance of %s %s. No payment is due.".formatted(
                    event.closingBalance().abs().toPlainString(), event.currency());
            default -> "Your statement is ready. No payment is due.";
        };

        inboxService.add(
                event.customerId(),
                NotificationKind.STATEMENT_ISSUED,
                event.statementReference(),
                null,
                "Credit Statement Ready",
                message
        );
    }

    private void notifyStatementPaymentReminder(StatementPaymentReminder event) {
        // A reminder read late tells what's true now; paid or past due, it's dropped.
        CreditStatement statement = creditStatementRepository.findByStatementReference(event.statementReference())
                .orElseThrow(() -> new IllegalStateException("Credit statement not found: " + event.statementReference()));

        LocalDate today = LocalDate.now(clock);
        BigDecimal paid = creditStatementService.getPaymentsTowardStatement(statement);
        if (paid.compareTo(statement.getClosingBalance()) >= 0 || statement.getDueDate().isBefore(today)) {
            return;
        }

        boolean dueToday = statement.getDueDate().isEqual(today);
        NotificationKind kind = dueToday
                ? NotificationKind.STATEMENT_DUE_TODAY
                : NotificationKind.STATEMENT_DUE_SOON;
        String title = dueToday
                ? "Credit Statement Due Today"
                : "Credit Statement Due Soon";

        CreditAccount creditAccount = statement.getCreditAccount();

        BigDecimal remainingBalance = statement.getClosingBalance().subtract(paid);
        BigDecimal remainingMinimum = statement.getMinimumPayment().subtract(paid).max(BigDecimal.ZERO);

        String message = remainingMinimum.signum() > 0
                ? "Your minimum payment of %s %s is due by %s. Pay at least this amount to avoid a Late Fee, or %s %s in full to avoid interest.".formatted(
                        remainingMinimum.toPlainString(), creditAccount.getCurrency(),
                        statement.getDueDate(),
                        remainingBalance.toPlainString(), creditAccount.getCurrency())
                : "You've paid the minimum. Pay the remaining %s %s by %s to avoid interest.".formatted(
                        remainingBalance.toPlainString(), creditAccount.getCurrency(), statement.getDueDate());

        inboxService.add(
                creditAccount.getCustomer().getId(),
                kind,
                statement.getStatementReference(),
                statement.getDueDate(),
                title,
                message
        );
    }

    private void notifyInstallmentDueSoon(InstallmentDueSoon event) {
        // A reminder read late tells what's true now; paid or past due, it's dropped.
        LoanInstallment installment = loanInstallmentRepository
                .findByLoan_LoanReferenceAndDueDate(event.loanReference(), event.dueDate())
                .orElseThrow(() -> new IllegalStateException(
                        "Loan installment not found for loan " + event.loanReference() + " due " + event.dueDate()));

        LocalDate today = LocalDate.now(clock);
        if (installment.isPaid() || !installment.getDueDate().isAfter(today)) {
            return;
        }

        Loan loan = installment.getLoan();

        Account repaymentAccount = loan.getRepaymentAccount();

        String accountNumber = repaymentAccount.getAccountNumber();
        String lastFour = accountNumber.substring(accountNumber.length() - 4);
        String account = repaymentAccount.getName() == null
                ? "account ending in " + lastFour
                : repaymentAccount.getName() + ", ending in " + lastFour;

        inboxService.add(
                loan.getCustomer().getId(),
                NotificationKind.INSTALLMENT_DUE_SOON,
                loan.getLoanReference(),
                installment.getDueDate(),
                "Loan Installment Due Soon",
                "Your installment of %s %s will be collected from %s on %s.".formatted(
                        installment.getAmount().toPlainString(),
                        loan.getCurrency(),
                        account,
                        installment.getDueDate()
                )
        );
    }

    private void notifyTransaction(String transactionReference) {
        BankTransaction transaction = bankTransactionRepository.findByReference(transactionReference)
                .orElseThrow(() -> new IllegalStateException("Transaction not found: " + transactionReference));

        TransactionType type = transaction.getTransactionType();
        if (SILENT_TYPES.contains(type)) {
            return;
        }

        List<Leg> legs = transaction.getEntries().stream()
                .map(this::toLeg)
                .flatMap(Optional::stream)
                .toList();

        // Own-account transfers move money within the same customer and stay silent
        if (type == TransactionType.TRANSFER
                && legs.stream().map(leg -> leg.customer().getId()).distinct().count() <= 1) {
            return;
        }

        // At most one customer leg per side; Internal and clearing legs aren't Legs
        Map<EntryDirection, Leg> legsByDirection = legs.stream()
                .collect(Collectors.toMap(Leg::direction, Function.identity()));

        for (Leg leg : legs) {
            Leg other = legsByDirection.get(
                    leg.direction() == EntryDirection.CREDIT ? EntryDirection.DEBIT : EntryDirection.CREDIT
            );

            NotificationContent content = textFor(transaction, leg, other);
            if (content != null) {
                inboxService.add(
                        leg.customer().getId(),
                        NotificationKind.TRANSACTION,
                        transaction.getReference(),
                        null,
                        content.title(),
                        content.message()
                );
            }
        }
    }

    private Optional<Leg> toLeg(LedgerEntry entry) {
        // Only an Internal Account's entry has no balance after, so its owner isn't looked up
        if (entry.getBalanceAfter() == null) {
            return Optional.empty();
        }

        String money = entry.getAmount().toPlainString() + " " + entry.getCurrency();

        Optional<Account> account = accountRepository.findByLedgerAccount_Id(entry.getLedgerAccount().getId());
        if (account.isPresent()) {
            String number = account.get().getAccountNumber();
            String lastFour = number.substring(number.length() - 4);
            String name = account.get().getName();

            return Optional.of(new Leg(
                    entry.getDirection(),
                    money,
                    account.get().getCustomer(),
                    name == null ? "account ending in " + lastFour : name + ", ending in " + lastFour
            ));
        }

        // Loan ledgers match neither and are skipped: every notified Loan transaction has a Deposit Account leg
        return creditAccountRepository.findByLedgerAccount(entry.getLedgerAccount())
                .map(creditAccount -> {
                    String number = creditAccount.getAccountNumber();
                    return new Leg(
                            entry.getDirection(),
                            money,
                            creditAccount.getCustomer(),
                            "Credit Account ending in " + number.substring(number.length() - 4)
                    );
                });
    }

    private @Nullable NotificationContent textFor(BankTransaction transaction, Leg leg, @Nullable Leg other) {
        boolean in = leg.direction() == EntryDirection.CREDIT;
        return switch (transaction.getTransactionType()) {
            case DEPOSIT -> new NotificationContent(
                    "Deposit",
                    "You deposited %s into %s.".formatted(leg.money(), leg.account())
            );
            case WITHDRAWAL -> new NotificationContent(
                    "Withdrawal",
                    "You withdrew %s from %s.".formatted(leg.money(), leg.account())
            );
            case TRANSFER -> in
                    ? new NotificationContent(
                            "Incoming Transfer",
                            "%s sent you %s. It's in %s.".formatted(other.customer().getFullName(), leg.money(), leg.account())
                    )
                    : new NotificationContent(
                            "Transfer Sent",
                            "You sent %s to %s from %s.".formatted(leg.money(), other.customer().getFullName(), leg.account())
                    );
            case CARD_PURCHASE -> {
                if (in) {
                    yield new NotificationContent(
                            "Card Sale",
                            "You received a Card Sale of %s in %s.".formatted(leg.money(), leg.account())
                    );
                }
                // the cardholder was notified at Authorization
                yield null;
            }
            case CARD_REFUND -> {
                CardPurchaseDetails purchase = cardRefundDetailsRepository.findByBankTransaction_Reference(transaction.getReference())
                        .map(CardRefundDetails::getCardPurchaseDetails)
                        .orElseThrow(() -> new IllegalStateException("Card refund details not found for transaction " + transaction.getReference()));

                if (in) {
                    yield new NotificationContent(
                            "Card Refund",
                            "%s refunded %s to %s.".formatted(purchase.getMerchantName(), leg.money(), leg.account())
                    );
                }
                // An own refund is already covered by the cardholder's Card Refund
                if (other != null && other.customer().getId().equals(leg.customer().getId())) {
                    yield null;
                }
                LocalDate saleDate = LocalDate.ofInstant(purchase.getBankTransaction().getCreatedAt(), ZoneOffset.UTC);
                yield new NotificationContent(
                        "Sale Refund",
                        "You refunded %s for the Card Sale on %s to card ••%s from %s.".formatted(
                                leg.money(), saleDate, purchase.getCardLastFourDigits(), leg.account()
                        )
                );
            }
            case CREDIT_CARD_REPAYMENT -> in
                    ? null
                    : new NotificationContent(
                            "Credit Account Repayment",
                            "You repaid %s to your %s from %s.".formatted(leg.money(), other.account(), leg.account())
                    );
            case CREDIT_CARD_PAYOUT -> in
                    ? new NotificationContent(
                            "Credit Account Payout",
                            "%s was paid out from your %s to %s.".formatted(leg.money(), other.account(), leg.account())
                    )
                    : null;
            case CREDIT_CARD_INTEREST -> new NotificationContent(
                    "Credit Account Interest",
                    "%s in interest was charged to your %s.".formatted(leg.money(), leg.account())
            );
            case CREDIT_CARD_LATE_FEE -> new NotificationContent(
                    "Late Fee",
                    "A Late Fee of %s was charged to your %s.".formatted(leg.money(), leg.account())
            );
            case LOAN_DISBURSEMENT -> new NotificationContent(
                    "Loan Disbursement",
                    "Your Loan of %s was paid into %s.".formatted(leg.money(), leg.account())
            );
            case LOAN_REPAYMENT -> {
                String installmentPart = loanInstallmentRepository.findByRepaymentTransaction(transaction)
                        .map(LoanInstallment::getInstallmentNumber)
                        .map(number -> " for installment #" + number)
                        .orElse("");
                yield new NotificationContent(
                        "Loan Repayment",
                        "%s was paid%s from %s.".formatted(leg.money(), installmentPart, leg.account())
                );
            }
            case LOAN_PAYOFF -> new NotificationContent(
                    "Loan Payoff",
                    "Your Loan was paid off for %s from %s.".formatted(leg.money(), leg.account())
            );
            case SAVINGS_INTEREST -> new NotificationContent(
                    "Savings Interest",
                    "You earned %s in Savings Interest in %s.".formatted(leg.money(), leg.account())
            );
            case ACCOUNT_CLOSING_PAYOUT, LOAN_INTEREST, LOAN_LATE_FEE, LOAN_PENALTY_INTEREST ->
                    throw new IllegalStateException("Silent transaction type reached textFor: " + transaction.getTransactionType());
        };
    }

    private record Leg(EntryDirection direction, String money, Customer customer, String account) {
    }

    private record NotificationContent(String title, String message) {
    }
}
