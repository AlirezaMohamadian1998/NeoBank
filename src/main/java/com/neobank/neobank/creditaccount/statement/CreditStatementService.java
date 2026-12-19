package com.neobank.neobank.creditaccount.statement;

import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.creditaccount.CreditAccountProperties;
import com.neobank.neobank.creditaccount.CreditAccountRepository;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.internalaccount.InternalAccountRepository;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.outbox.AggregateType;
import com.neobank.neobank.outbox.OutboxService;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.BankTransactionRepository;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.LedgerEntryRepository;
import com.neobank.neobank.transaction.TransactionType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CreditStatementService {

    private static final BigDecimal DAYS_PER_YEAR = BigDecimal.valueOf(365);

    private final CreditAccountRepository creditAccountRepository;

    private final CreditStatementRepository creditStatementRepository;

    private final LedgerEntryRepository ledgerEntryRepository;

    private final BankTransactionRepository bankTransactionRepository;

    private final InternalAccountRepository internalAccountRepository;

    private final LedgerPostingService ledgerPostingService;

    private final ReferenceGenerator referenceGenerator;

    private final CreditAccountProperties creditAccountProperties;

    private final OutboxService outboxService;

    @Transactional
    public void closeCyclesAndChargeLateFeesUpTo(Long creditAccountId, LocalDate today) {
        CreditAccount creditAccount = creditAccountRepository.findAndLockById(creditAccountId)
                .orElseThrow(() -> new IllegalArgumentException("Credit account not found"));

        while(!creditAccount.getNextStatementDate().isAfter(today)) {
            LocalDate statementDate = creditAccount.getNextStatementDate();

            chargeLateFeeIfMinimumMissed(creditAccount, statementDate);

            StatementFigures figures = calculateStatementFigures(creditAccount, statementDate, statementDate);

            BigDecimal interest = figures.interest();

            BankTransaction interestTransaction = postInterestTransaction(creditAccount, interest);

            BigDecimal closingBalance = figures.balanceBeforeInterest().add(interest);

            BigDecimal minimumPayment = closingBalance.signum() <= 0
                    ? BigDecimal.ZERO
                    : closingBalance
                            .multiply(creditAccountProperties.minimumPaymentPercent())
                            .setScale(2, RoundingMode.HALF_UP)
                            .max(creditAccountProperties.getMinimumPaymentFloor(creditAccount.getCurrency()))
                            .min(closingBalance);

            CreditStatement statement = creditStatementRepository.save(CreditStatement.createNew(
                    referenceGenerator.generate(),
                    creditAccount,
                    figures.periodStart(),
                    statementDate,
                    statementDate.plusDays(creditAccountProperties.paymentDueDays()),
                    figures.openingBalance(),
                    closingBalance,
                    figures.averageDailyBalance(),
                    interest,
                    minimumPayment,
                    interestTransaction
            ));

            // Dormant accounts at zero with no activity in the cycle don't get a notification
            if(closingBalance.signum() != 0 || figures.hasActivity()) {
                outboxService.record(
                        AggregateType.CREDIT_ACCOUNT,
                        creditAccount.getAccountNumber(),
                        StatementIssued.TYPE,
                        StatementIssued.VERSION,
                        new StatementIssued(
                                statement.getStatementReference(),
                                creditAccount.getCustomer().getId(),
                                closingBalance,
                                minimumPayment,
                                statement.getDueDate(),
                                creditAccount.getCurrency()
                        )
                );
            }

            creditAccount.advanceStatementDate();
        }

        chargeLateFeeIfMinimumMissed(creditAccount, today);
    }

    private void chargeLateFeeIfMinimumMissed(CreditAccount creditAccount, LocalDate today) {
        CreditStatement statement = creditStatementRepository.findFirstByCreditAccountOrderByStatementDateDesc(creditAccount)
                .orElse(null);

        if(statement == null
                || statement.getLateFeeTransaction() != null
                || statement.getMinimumPayment().signum() == 0
                || !statement.getDueDate().isBefore(today)) {
            return;
        }

        if(getPaymentsTowardStatement(statement).compareTo(statement.getMinimumPayment()) >= 0) {
            return;
        }

        BigDecimal lateFee = creditAccountProperties.getLateFee(creditAccount.getCurrency()).min(statement.getMinimumPayment());

        InternalAccount feeIncomeAccount = internalAccountRepository
                .findByPurposeAndCurrency(InternalAccountPurpose.FEE_INCOME, creditAccount.getCurrency())
                .orElseThrow(() -> new IllegalStateException("Fee income account not found for " + creditAccount.getCurrency()));

        BankTransaction lateFeeTransaction = BankTransaction.createNew(
                lateFee,
                creditAccount.getCurrency(),
                TransactionType.CREDIT_CARD_LATE_FEE,
                referenceGenerator.generate(),
                null
        );

        ledgerPostingService.post(lateFeeTransaction, creditAccount.getLedgerAccount(), EntryDirection.DEBIT, lateFee);
        ledgerPostingService.postInternal(lateFeeTransaction, feeIncomeAccount, EntryDirection.CREDIT, lateFee);

        ledgerPostingService.complete(lateFeeTransaction);

        statement.chargeLateFee(bankTransactionRepository.save(lateFeeTransaction));
    }

    public CreditStatement writeClosingStatement(CreditAccount creditAccount, LocalDate today) {
        LocalDate statementDate = today.plusDays(1);

        StatementFigures figures = calculateStatementFigures(creditAccount, statementDate, today);

        BankTransaction interestTransaction = postInterestTransaction(creditAccount, figures.interest());

        return creditStatementRepository.save(CreditStatement.createNew(
                referenceGenerator.generate(),
                creditAccount,
                figures.periodStart(),
                statementDate,
                statementDate.plusDays(creditAccountProperties.paymentDueDays()),
                figures.openingBalance(),
                BigDecimal.ZERO,
                figures.averageDailyBalance(),
                figures.interest(),
                BigDecimal.ZERO,
                interestTransaction
        ));
    }

    public BigDecimal calculatePayoffInterest(CreditAccount creditAccount, LocalDate today) {
        return calculateStatementFigures(creditAccount, today.plusDays(1), today).interest();
    }

    // Repayments and refunds from the statement date through the due date; later payments don't count toward this statement
    public BigDecimal getPaymentsTowardStatement(CreditStatement statement) {
        return ledgerEntryRepository.sumRepaymentsAndRefunds(
                statement.getCreditAccount().getLedgerAccount(),
                statement.getStatementDate().atStartOfDay(ZoneOffset.UTC).toInstant(),
                statement.getDueDate().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()
        );
    }

    private StatementFigures calculateStatementFigures(CreditAccount creditAccount, LocalDate periodEnd, LocalDate calculatedOn) {
        LedgerAccount cardLedger = creditAccount.getLedgerAccount();

        List<CreditStatement> lastTwoStatements =
                creditStatementRepository.findTop2ByCreditAccountOrderByStatementDateDesc(creditAccount);

        CreditStatement previousStatement = lastTwoStatements.isEmpty() ? null : lastTwoStatements.get(0);
        CreditStatement statementBeforePrevious = lastTwoStatements.size() < 2 ? null : lastTwoStatements.get(1);

        LocalDate periodStart = previousStatement == null
                ? LocalDate.ofInstant(creditAccount.getCreatedAt(), ZoneOffset.UTC)
                : previousStatement.getStatementDate();

        BigDecimal openingBalance = previousStatement == null ? BigDecimal.ZERO : previousStatement.getClosingBalance();

        List<LedgerEntry> entries = ledgerEntryRepository.findNonInterestEntries(
                cardLedger,
                periodStart.atStartOfDay(ZoneOffset.UTC).toInstant(),
                periodEnd.atStartOfDay(ZoneOffset.UTC).toInstant()
        );

        BigDecimal balance = openingBalance;
        BigDecimal dailyBalanceSum = BigDecimal.ZERO;
        LocalDate balanceSince = periodStart;

        for(LedgerEntry entry : entries) {
            LocalDate entryDay = LocalDate.ofInstant(entry.getCreatedAt(), ZoneOffset.UTC);

            dailyBalanceSum = dailyBalanceSum.add(
                    balance.max(BigDecimal.ZERO).multiply(BigDecimal.valueOf(ChronoUnit.DAYS.between(balanceSince, entryDay)))
            );

            balance = entry.getDirection() == EntryDirection.DEBIT
                    ? balance.add(entry.getAmount())
                    : balance.subtract(entry.getAmount());

            balanceSince = entryDay;
        }

        dailyBalanceSum = dailyBalanceSum.add(
                balance.max(BigDecimal.ZERO).multiply(BigDecimal.valueOf(ChronoUnit.DAYS.between(balanceSince, periodEnd)))
        );

        boolean gracePeriodAtCycleStart = isPaidInFull(statementBeforePrevious);
        boolean previousStatementSettled = isPaidInFull(previousStatement)
                || !previousStatement.getDueDate().isBefore(calculatedOn);

        BigDecimal interest = gracePeriodAtCycleStart && previousStatementSettled
                ? BigDecimal.ZERO
                : dailyBalanceSum.multiply(creditAccount.getAnnualInterestRate()).divide(DAYS_PER_YEAR, 2, RoundingMode.HALF_UP);

            long days = ChronoUnit.DAYS.between(periodStart, periodEnd);

        return new StatementFigures(
                periodStart,
                openingBalance,
                balance,
                dailyBalanceSum.divide(BigDecimal.valueOf(days), 2, RoundingMode.HALF_UP),
                interest,
                !entries.isEmpty()
        );
    }

    private BankTransaction postInterestTransaction(CreditAccount creditAccount, BigDecimal interest) {
        if(interest.signum() == 0) {
            return null;
        }

        InternalAccount interestIncomeAccount = internalAccountRepository
                .findByPurposeAndCurrency(InternalAccountPurpose.INTEREST_INCOME, creditAccount.getCurrency())
                .orElseThrow(() -> new IllegalStateException("Interest income account not found for " + creditAccount.getCurrency()));

        BankTransaction interestTransaction = BankTransaction.createNew(
                interest,
                creditAccount.getCurrency(),
                TransactionType.CREDIT_CARD_INTEREST,
                referenceGenerator.generate(),
                null
        );

        ledgerPostingService.post(interestTransaction, creditAccount.getLedgerAccount(), EntryDirection.DEBIT, interest);
        ledgerPostingService.postInternal(interestTransaction, interestIncomeAccount, EntryDirection.CREDIT, interest);

        ledgerPostingService.complete(interestTransaction);

        return bankTransactionRepository.save(interestTransaction);
    }

    private boolean isPaidInFull(CreditStatement statement) {
        if(statement == null || statement.getClosingBalance().signum() <= 0) {
            return true;
        }

        return getPaymentsTowardStatement(statement).compareTo(statement.getClosingBalance()) >= 0;
    }

    private record StatementFigures(
            LocalDate periodStart,
            BigDecimal openingBalance,
            BigDecimal balanceBeforeInterest,
            BigDecimal averageDailyBalance,
            BigDecimal interest,
            boolean hasActivity
    ) {
    }
}
