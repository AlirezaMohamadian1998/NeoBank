package com.neobank.neobank.creditaccount;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountNotFoundException;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.creditaccount.dto.CreditAccountPayoutRequest;
import com.neobank.neobank.creditaccount.dto.CreditAccountPayoutResponse;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.fx.FxRateLockUnavailableException;
import com.neobank.neobank.fx.FxRateService;
import com.neobank.neobank.fx.dto.FxRateLockResponse;
import com.neobank.neobank.idempotency.IdempotencyService;
import com.neobank.neobank.idempotency.InvalidIdempotencyKeyException;
import com.neobank.neobank.idempotency.RequestHasher;
import com.neobank.neobank.internalaccount.FxClearingAccountFixtures;
import com.neobank.neobank.internalaccount.InternalAccountRepository;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.outbox.OutboxService;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.BankTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class CreditAccountPaymentServicePayoutTest {

    @Mock
    private InternalAccountRepository internalAccountRepository;

    private static final String EMAIL = "customer@example.com";

    private static final String ACCOUNT_NUMBER = "55".repeat(7);

    private static final String DESTINATION_ACCOUNT_NUMBER = "12345678900987";

    private static final String IDEMPOTENCY_KEY = "1".repeat(32);

    private static final String LOCK_ID = "3f2b8c1e-7a4d-4e9b-9c2f-1d5e6a7b8c9d";

    @Mock
    private CreditAccountRepository creditAccountRepository;

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private BankTransactionRepository bankTransactionRepository;

    @Mock
    private IdempotencyService idempotencyService;

    @Mock
    private ReferenceGenerator referenceGenerator;

    @Mock
    private FxRateService fxRateService;

    private final RequestHasher requestHasher = new RequestHasher();

    private final Customer customer = Customer.createNew(EMAIL, "{bcrypt}encoded-password", "Ada Lovelace");

    private CreditAccountPaymentService creditAccountPaymentService;

    @BeforeEach
    void setUp() {
        creditAccountPaymentService = new CreditAccountPaymentService(
                creditAccountRepository,
                accountRepository,
                bankTransactionRepository,
                new LedgerPostingService(referenceGenerator, internalAccountRepository, mock(OutboxService.class)),
                idempotencyService,
                requestHasher,
                referenceGenerator,
                fxRateService
        );
    }

    @Test
    void payOutRejectsInvalidIdempotencyKey() {
        assertThatThrownBy(() -> creditAccountPaymentService.payOut(ACCOUNT_NUMBER, request(null), "not-a-key", EMAIL))
                .isInstanceOf(InvalidIdempotencyKeyException.class)
                .hasMessage("Invalid idempotency key");

        verifyNoInteractions(creditAccountRepository, accountRepository, idempotencyService);
    }

    @Test
    void payOutRejectsCreditAccountOfAnotherCustomer() {
        given(creditAccountRepository.findByAccountNumberAndCustomer_Email(ACCOUNT_NUMBER, EMAIL))
                .willReturn(Optional.empty());

        assertThatThrownBy(() -> creditAccountPaymentService.payOut(ACCOUNT_NUMBER, request(null), IDEMPOTENCY_KEY, EMAIL))
                .isInstanceOf(CreditAccountNotFoundException.class)
                .hasMessage("Credit account not found");

        verifyNoInteractions(accountRepository, idempotencyService);
    }

    @Test
    void payOutRejectsDestinationAccountOfAnotherCustomer() {
        CreditAccount creditAccount = createCreditAccountWithBalance(CurrencyCode.TRY, "-150.00");

        given(creditAccountRepository.findByAccountNumberAndCustomer_Email(ACCOUNT_NUMBER, EMAIL))
                .willReturn(Optional.of(creditAccount));
        given(accountRepository.findByAccountNumberAndCustomer_Email(DESTINATION_ACCOUNT_NUMBER, EMAIL))
                .willReturn(Optional.empty());

        assertThatThrownBy(() -> creditAccountPaymentService.payOut(ACCOUNT_NUMBER, request(null), IDEMPOTENCY_KEY, EMAIL))
                .isInstanceOf(AccountNotFoundException.class);

        verifyNoInteractions(idempotencyService);
    }

    @Test
    void payOutRejectsSavingsAccount() {
        CreditAccount creditAccount = createCreditAccountWithBalance(CurrencyCode.TRY, "-150.00");
        Account destinationAccount = createDestinationAccount(AccountType.SAVINGS, CurrencyCode.TRY, "1000.00");

        givenCreditAndDestinationAccount(creditAccount, destinationAccount);
        given(idempotencyService.findAndValidateRecord(eq(IDEMPOTENCY_KEY), eq(EMAIL), any())).willReturn(Optional.empty());

        assertThatThrownBy(() -> creditAccountPaymentService.payOut(ACCOUNT_NUMBER, request(null), IDEMPOTENCY_KEY, EMAIL))
                .isInstanceOf(InvalidCreditAccountPayoutException.class)
                .hasMessage("Credit balances can only be paid out to a current account");

        assertThat(destinationAccount.getBalance()).isEqualByComparingTo("1000.00");
    }

    @Test
    void payOutToAnotherCurrencyCreditsConvertedAmountUsingTheLockedRate() {
        FxClearingAccountFixtures.stubFxClearingAccounts(internalAccountRepository);

        CreditAccount creditAccount = createCreditAccountWithBalance(CurrencyCode.USD, "-100.00");
        Account destinationAccount = createDestinationAccount(AccountType.CURRENT, CurrencyCode.TRY, "1000.00");

        givenCreditAndDestinationAccount(creditAccount, destinationAccount);
        given(idempotencyService.findAndValidateRecord(eq(IDEMPOTENCY_KEY), eq(EMAIL), any())).willReturn(Optional.empty());
        given(fxRateService.getCachedRate(EMAIL, LOCK_ID)).willReturn(rateLock(CurrencyCode.USD));
        given(fxRateService.getLockedFxInfo(any(), any(), any(), any(), any())).willCallRealMethod();
        given(referenceGenerator.generate()).willReturn("a".repeat(32), "b".repeat(32), "c".repeat(32));
        given(bankTransactionRepository.save(any(BankTransaction.class))).willAnswer(invocation -> invocation.getArgument(0));

        CreditAccountPayoutResponse response =
                creditAccountPaymentService.payOut(ACCOUNT_NUMBER, request(LOCK_ID), IDEMPOTENCY_KEY, EMAIL);

        assertThat(response.debitedAmount()).isEqualByComparingTo("100.00");
        assertThat(response.debitedCurrency()).isEqualTo(CurrencyCode.USD);
        assertThat(response.creditedAmount()).isEqualByComparingTo("3418.30");
        assertThat(response.creditedCurrency()).isEqualTo(CurrencyCode.TRY);
        assertThat(response.destinationAccountBalanceAfter()).isEqualByComparingTo("4418.30");
        assertThat(response.creditAccountBalanceAfter()).isEqualByComparingTo("0.00");
    }

    @Test
    void payOutToAnotherCurrencyRequiresALock() {
        CreditAccount creditAccount = createCreditAccountWithBalance(CurrencyCode.USD, "-100.00");
        Account destinationAccount = createDestinationAccount(AccountType.CURRENT, CurrencyCode.TRY, "1000.00");

        givenCreditAndDestinationAccount(creditAccount, destinationAccount);

        assertThatThrownBy(() -> creditAccountPaymentService.payOut(ACCOUNT_NUMBER, request(null), IDEMPOTENCY_KEY, EMAIL))
                .isInstanceOf(FxRateLockUnavailableException.class)
                .hasMessage("Lock ID is required for cross-currency payout");

        verifyNoInteractions(idempotencyService, fxRateService);
    }

    @Test
    void payOutInSameCurrencyRejectsALock() {
        CreditAccount creditAccount = createCreditAccountWithBalance(CurrencyCode.TRY, "-150.00");
        Account destinationAccount = createDestinationAccount(AccountType.CURRENT, CurrencyCode.TRY, "1000.00");

        givenCreditAndDestinationAccount(creditAccount, destinationAccount);

        assertThatThrownBy(() -> creditAccountPaymentService.payOut(ACCOUNT_NUMBER, request(LOCK_ID), IDEMPOTENCY_KEY, EMAIL))
                .isInstanceOf(InvalidCreditAccountPayoutException.class)
                .hasMessage("Lock ID is not required for same currency payout");

        verifyNoInteractions(idempotencyService, fxRateService);
    }

    @Test
    void payOutRejectsLockWithAnotherBaseCurrency() {
        CreditAccount creditAccount = createCreditAccountWithBalance(CurrencyCode.USD, "-100.00");
        Account destinationAccount = createDestinationAccount(AccountType.CURRENT, CurrencyCode.TRY, "1000.00");

        givenCreditAndDestinationAccount(creditAccount, destinationAccount);
        given(idempotencyService.findAndValidateRecord(eq(IDEMPOTENCY_KEY), eq(EMAIL), any())).willReturn(Optional.empty());
        given(fxRateService.getCachedRate(EMAIL, LOCK_ID)).willReturn(rateLock(CurrencyCode.TRY));
        given(fxRateService.getLockedFxInfo(any(), any(), any(), any(), any())).willCallRealMethod();
        given(referenceGenerator.generate()).willReturn("a".repeat(32));

        assertThatThrownBy(() -> creditAccountPaymentService.payOut(ACCOUNT_NUMBER, request(LOCK_ID), IDEMPOTENCY_KEY, EMAIL))
                .isInstanceOf(FxRateLockUnavailableException.class)
                .hasMessage("The base currency in the cached fx rate must be the same as the requested currency");

        assertThat(destinationAccount.getBalance()).isEqualByComparingTo("1000.00");
    }

    private void givenCreditAndDestinationAccount(CreditAccount creditAccount, Account destinationAccount) {
        given(creditAccountRepository.findByAccountNumberAndCustomer_Email(ACCOUNT_NUMBER, EMAIL))
                .willReturn(Optional.of(creditAccount));
        given(accountRepository.findByAccountNumberAndCustomer_Email(DESTINATION_ACCOUNT_NUMBER, EMAIL))
                .willReturn(Optional.of(destinationAccount));
    }

    private CreditAccount createCreditAccountWithBalance(CurrencyCode currency, String balance) {
        CreditAccount creditAccount = CreditAccount.createNew(
                ACCOUNT_NUMBER,
                "5".repeat(32),
                customer,
                currency,
                new BigDecimal("1000.00"),
                new BigDecimal("0.2499"),
                LocalDate.of(2026, 1, 15)
        );

        BigDecimal amount = new BigDecimal(balance);

        if(amount.signum() > 0) {
            creditAccount.getLedgerAccount().debit(amount);
        } else if(amount.signum() < 0) {
            creditAccount.getLedgerAccount().credit(amount.negate());
        }

        return creditAccount;
    }

    private Account createDestinationAccount(AccountType type, CurrencyCode currency, String balance) {
        Account account = Account.createNew(DESTINATION_ACCOUNT_NUMBER, "7".repeat(32), "Main", type, customer, currency);
        account.getLedgerAccount().credit(new BigDecimal(balance));

        return account;
    }

    private static CreditAccountPayoutRequest request(String lockId) {
        return new CreditAccountPayoutRequest(DESTINATION_ACCOUNT_NUMBER, lockId);
    }

    private static FxRateLockResponse rateLock(CurrencyCode baseCurrency) {
        return new FxRateLockResponse(
                LOCK_ID,
                Instant.parse("2026-09-23T12:05:00Z"),
                baseCurrency,
                Map.of(
                        CurrencyCode.USD, BigDecimal.ONE,
                        CurrencyCode.TRY, new BigDecimal("34.18300000")
                )
        );
    }
}
