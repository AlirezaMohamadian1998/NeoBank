package com.neobank.neobank.creditaccount;

import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.internalaccount.InternalAccountRepository;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.BankTransactionRepository;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.LedgerEntryRepository;
import com.neobank.neobank.transaction.TransactionType;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.resilience.annotation.Retryable;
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

    @Transactional
    @Retryable(
            delay = 200,
            maxDelay = 4000,
            maxRetries = 4,
            multiplier = 2,
            jitter = 50,
            includes = ConcurrencyFailureException.class
    )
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

            creditStatementRepository.save(CreditStatement.createNew(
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

        BigDecimal repaidUntilDueDate = ledgerEntryRepository.sumRepaymentsAndRefunds(
                creditAccount.getLedgerAccount(),
                statement.getStatementDate().atStartOfDay(ZoneOffset.UTC).toInstant(),
                statement.getDueDate().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()
        );

        if(repaidUntilDueDate.compareTo(statement.getMinimumPayment()) >= 0) {
            return;
        }

        BigDecimal lateFee = creditAccountProperties.getLateFee(creditAccount.getCurrency()).min(statement.getMinimumPayment());

        LedgerAccount feeIncomeLedger = internalAccountRepository
                .findByPurposeAndCurrency(InternalAccountPurpose.FEE_INCOME, creditAccount.getCurrency())
                .orElseThrow(() -> new IllegalStateException("Fee income account not found for " + creditAccount.getCurrency()))
                .getLedgerAccount();

        BankTransaction lateFeeTransaction = BankTransaction.createNew(
                lateFee,
                creditAccount.getCurrency(),
                TransactionType.CREDIT_CARD_LATE_FEE,
                referenceGenerator.generate(),
                null
        );

        ledgerPostingService.post(lateFeeTransaction, creditAccount.getLedgerAccount(), EntryDirection.DEBIT, lateFee);
        ledgerPostingService.post(lateFeeTransaction, feeIncomeLedger, EntryDirection.CREDIT, lateFee);

        lateFeeTransaction.complete();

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

        boolean gracePeriodAtCycleStart = isPaidInFull(statementBeforePrevious, cardLedger);
        boolean previousStatementSettled = isPaidInFull(previousStatement, cardLedger)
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
                interest
        );
    }

    private BankTransaction postInterestTransaction(CreditAccount creditAccount, BigDecimal interest) {
        if(interest.signum() == 0) {
            return null;
        }

        LedgerAccount interestIncomeLedger = internalAccountRepository
                .findByPurposeAndCurrency(InternalAccountPurpose.INTEREST_INCOME, creditAccount.getCurrency())
                .orElseThrow(() -> new IllegalStateException("Interest income account not found for " + creditAccount.getCurrency()))
                .getLedgerAccount();

        BankTransaction interestTransaction = BankTransaction.createNew(
                interest,
                creditAccount.getCurrency(),
                TransactionType.CREDIT_CARD_INTEREST,
                referenceGenerator.generate(),
                null
        );

        ledgerPostingService.post(interestTransaction, creditAccount.getLedgerAccount(), EntryDirection.DEBIT, interest);
        ledgerPostingService.post(interestTransaction, interestIncomeLedger, EntryDirection.CREDIT, interest);

        interestTransaction.complete();

        return bankTransactionRepository.save(interestTransaction);
    }

    private boolean isPaidInFull(CreditStatement statement, LedgerAccount cardLedger) {
        if(statement == null || statement.getClosingBalance().signum() <= 0) {
            return true;
        }

        BigDecimal repaidUntilDueDate = ledgerEntryRepository.sumRepaymentsAndRefunds(
                cardLedger,
                statement.getStatementDate().atStartOfDay(ZoneOffset.UTC).toInstant(),
                statement.getDueDate().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()
        );

        return repaidUntilDueDate.compareTo(statement.getClosingBalance()) >= 0;
    }

    private record StatementFigures(
            LocalDate periodStart,
            BigDecimal openingBalance,
            BigDecimal balanceBeforeInterest,
            BigDecimal averageDailyBalance,
            BigDecimal interest
    ) {
    }
}
