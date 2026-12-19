package com.neobank.neobank.savings;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.internalaccount.InternalAccountRepository;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.savings.dto.SavingsInterestRateResponse;
import com.neobank.neobank.savings.dto.SavingsInterestResponse;
import com.neobank.neobank.shared.money.CurrencyCode;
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
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class SavingsInterestService {

    private static final int LAST_PAYMENT_DAY = 28;

    private final AccountRepository accountRepository;

    private final InterestPeriodRepository interestPeriodRepository;

    private final InterestRateScheduleRepository interestRateScheduleRepository;

    private final LedgerEntryRepository ledgerEntryRepository;

    private final BankTransactionRepository bankTransactionRepository;

    private final InternalAccountRepository internalAccountRepository;

    private final LedgerPostingService ledgerPostingService;

    private final ReferenceGenerator referenceGenerator;

    private final Clock clock;

    @Transactional
    public void payDueInterest(Long accountId, LocalDate today) {
        Account account = accountRepository.findAndLockById(accountId)
                .orElseThrow(() -> new IllegalArgumentException("Account not found"));

        LocalDate openingDay = LocalDate.ofInstant(account.getCreatedAt(), ZoneOffset.UTC);
        LocalDate periodStart = getNextPeriodStart(account, openingDay);
        LocalDate periodEnd = getNextPaymentDate(openingDay, periodStart);

        while(!periodEnd.isAfter(today)) {
            payPeriod(account, periodStart, periodEnd);
            periodStart = periodEnd;
            periodEnd = getNextPaymentDate(openingDay, periodStart);
        }
    }

    // a closing account is paid every finished period and then the days of the current one, so nothing earned is left behind
    @Transactional
    public void payInterestEarnedUpTo(Account account, LocalDate today) {
        payDueInterest(account.getId(), today);

        LocalDate openingDay = LocalDate.ofInstant(account.getCreatedAt(), ZoneOffset.UTC);
        LocalDate periodStart = getNextPeriodStart(account, openingDay);

        // closing on the opening day or a payment day leaves no days to pay
        if(periodStart.isBefore(today)) {
            payPeriod(account, periodStart, today);
        }
    }

    // the interest earned so far in the current period and when it will be paid; empty while no schedule is in force
    public Optional<SavingsInterestResponse> getSavingsInterest(Account account, LocalDate today) {
        if(!interestRateScheduleRepository.existsByCurrencyAndEffectiveDateLessThanEqual(account.getCurrency(), today)) {
            return Optional.empty();
        }

        LocalDate openingDay = LocalDate.ofInstant(account.getCreatedAt(), ZoneOffset.UTC);
        LocalDate periodStart = getNextPeriodStart(account, openingDay);
        LocalDate nextPaymentDate = getNextPaymentDate(openingDay, periodStart);

        // a finished period the job has not paid yet is left out: the current period is the one today falls in
        while(!nextPaymentDate.isAfter(today)) {
            periodStart = nextPaymentDate;
            nextPaymentDate = getNextPaymentDate(openingDay, periodStart);
        }

        List<InterestRateSchedule> schedules = interestRateScheduleRepository.findApplyingDuring(account.getCurrency(), periodStart, today);

        return Optional.of(SavingsInterestMapper.toResponse(
                calculatePeriodBreakdown(account, periodStart, today, schedules),
                nextPaymentDate
        ));
    }

    // a currency whose first schedule has not taken effect yet is left out
    @Transactional(readOnly = true)
    public List<SavingsInterestRateResponse> getSavingsInterestRatesInForce() {
        LocalDate today = LocalDate.now(clock);

        return Arrays.stream(CurrencyCode.values())
                .map(currency -> interestRateScheduleRepository.findFirstByCurrencyAndEffectiveDateLessThanEqualOrderByEffectiveDateDesc(currency, today))
                .flatMap(Optional::stream)
                .map(SavingsInterestMapper::toSavingsInterestRateResponse)
                .toList();
    }

    private void payPeriod(Account account, LocalDate periodStart, LocalDate periodEnd) {
        List<InterestRateSchedule> schedules = interestRateScheduleRepository.findApplyingDuring(account.getCurrency(), periodStart, periodEnd);

        // no schedule applied during this period, so it is skipped without a record
        if(schedules.isEmpty()) {
            return;
        }

        List<InterestBreakdownLine> lines = calculatePeriodBreakdown(account, periodStart, periodEnd, schedules);

        BigDecimal interest = lines.stream()
                .map(InterestBreakdownLine::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BankTransaction interestTransaction = interest.signum() > 0 ? postInterestTransaction(account, interest) : null;

        interestPeriodRepository.save(InterestPeriod.createNew(account, periodStart, periodEnd, lines, interestTransaction));
    }

    private List<InterestBreakdownLine> calculatePeriodBreakdown(
            Account account,
            LocalDate periodStart,
            LocalDate periodEnd,
            List<InterestRateSchedule> schedules
    ) {
        LedgerAccount ledgerAccount = account.getLedgerAccount();
        Instant from = periodStart.atStartOfDay(ZoneOffset.UTC).toInstant();

        BigDecimal openingBalance = ledgerEntryRepository.findFirstByLedgerAccountAndCreatedAtBeforeOrderByCreatedAtDescIdDesc(ledgerAccount, from)
                .map(LedgerEntry::getBalanceAfter)
                .orElse(BigDecimal.ZERO);

        List<LedgerEntry> entries = ledgerEntryRepository.findEntriesCreatedBetween(
                ledgerAccount,
                from,
                periodEnd.atStartOfDay(ZoneOffset.UTC).toInstant()
        );

        return InterestCalculator.calculateBreakdown(periodStart, periodEnd, openingBalance, entries, schedules);
    }

    private BankTransaction postInterestTransaction(Account account, BigDecimal interest) {
        InternalAccount interestExpenseAccount = internalAccountRepository
                .findByPurposeAndCurrency(InternalAccountPurpose.INTEREST_EXPENSE, account.getCurrency())
                .orElseThrow(() -> new IllegalStateException("Interest expense account not found for " + account.getCurrency()));

        BankTransaction interestTransaction = BankTransaction.createNew(
                interest,
                account.getCurrency(),
                TransactionType.SAVINGS_INTEREST,
                referenceGenerator.generate(),
                null
        );

        ledgerPostingService.postInternal(interestTransaction, interestExpenseAccount, EntryDirection.DEBIT, interest);
        ledgerPostingService.post(interestTransaction, account.getLedgerAccount(), EntryDirection.CREDIT, interest);

        ledgerPostingService.complete(interestTransaction);

        return bankTransactionRepository.save(interestTransaction);
    }

    // periodStart is always the opening day or a payment day, so the next payment day is a month on
    static LocalDate getNextPaymentDate(LocalDate openingDay, LocalDate periodStart) {
        return periodStart.withDayOfMonth(Math.min(openingDay.getDayOfMonth(), LAST_PAYMENT_DAY)).plusMonths(1);
    }

    private LocalDate getNextPeriodStart(Account account, LocalDate openingDay) {
        return interestPeriodRepository.findFirstByAccountOrderByPeriodStartDesc(account)
                .map(InterestPeriod::getPeriodEnd)
                .orElse(openingDay);
    }
}
