package com.neobank.neobank.creditaccount;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountNotFoundException;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.creditaccount.dto.CreditAccountRepaymentRequest;
import com.neobank.neobank.creditaccount.dto.CreditAccountRepaymentResponse;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.fx.FxRateLockUnavailableException;
import com.neobank.neobank.fx.FxRateService;
import com.neobank.neobank.fx.dto.FxRateLockResponse;
import com.neobank.neobank.idempotency.IdempotencyService;
import com.neobank.neobank.idempotency.InvalidIdempotencyKeyException;
import com.neobank.neobank.idempotency.RequestHasher;
import com.neobank.neobank.internalaccount.FxClearingAccountFixtures;
import com.neobank.neobank.internalaccount.InternalAccountRepository;
import com.neobank.neobank.ledger.InsufficientFundsException;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class CreditAccountPaymentServiceRepaymentTest {

    @Mock
    private InternalAccountRepository internalAccountRepository;

    private static final String EMAIL = "customer@example.com";

    private static final String ACCOUNT_NUMBER = "55".repeat(7);

    private static final String SOURCE_ACCOUNT_NUMBER = "12345678900987";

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
    void repayAllowsRepayingTheFullBalance() {
        CreditAccount creditAccount = createCreditAccount(CurrencyCode.TRY, "600.00");
        Account sourceAccount = createSourceAccount(AccountType.CURRENT, CurrencyCode.TRY, "1000.00");

        givenCreditAndSourceAccount(creditAccount, sourceAccount);
        given(idempotencyService.findAndValidateRecord(eq(IDEMPOTENCY_KEY), eq(EMAIL), any())).willReturn(Optional.empty());
        given(referenceGenerator.generate()).willReturn("a".repeat(32), "b".repeat(32), "c".repeat(32));
        given(bankTransactionRepository.save(any(BankTransaction.class))).willAnswer(invocation -> invocation.getArgument(0));

        CreditAccountRepaymentResponse response =
                creditAccountPaymentService.repay(ACCOUNT_NUMBER, request("600.00"), IDEMPOTENCY_KEY, EMAIL);

        assertThat(response.creditAccountBalanceAfter()).isEqualByComparingTo("0.00");
    }

    @Test
    void repayRejectsInvalidIdempotencyKey() {
        assertThatThrownBy(() -> creditAccountPaymentService.repay(ACCOUNT_NUMBER, request("250.00"), "invalid", EMAIL))
                .isInstanceOf(InvalidIdempotencyKeyException.class);

        verifyNoInteractions(creditAccountRepository, accountRepository, idempotencyService);
    }

    @Test
    void repayRejectsCreditAccountOfAnotherCustomer() {
        given(creditAccountRepository.findByAccountNumberAndCustomer_Email(ACCOUNT_NUMBER, EMAIL))
                .willReturn(Optional.empty());

        assertThatThrownBy(() -> creditAccountPaymentService.repay(ACCOUNT_NUMBER, request("250.00"), IDEMPOTENCY_KEY, EMAIL))
                .isInstanceOf(CreditAccountNotFoundException.class)
                .hasMessage("Credit account not found");
    }

    @Test
    void repayRejectsSourceAccountOfAnotherCustomer() {
        CreditAccount creditAccount = createCreditAccount(CurrencyCode.TRY, "600.00");

        given(creditAccountRepository.findByAccountNumberAndCustomer_Email(ACCOUNT_NUMBER, EMAIL))
                .willReturn(Optional.of(creditAccount));
        given(accountRepository.findByAccountNumberAndCustomer_Email(SOURCE_ACCOUNT_NUMBER, EMAIL))
                .willReturn(Optional.empty());

        assertThatThrownBy(() -> creditAccountPaymentService.repay(ACCOUNT_NUMBER, request("250.00"), IDEMPOTENCY_KEY, EMAIL))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    void repayRejectsSavingsAccount() {
        CreditAccount creditAccount = createCreditAccount(CurrencyCode.TRY, "600.00");
        Account sourceAccount = createSourceAccount(AccountType.SAVINGS, CurrencyCode.TRY, "1000.00");

        givenCreditAndSourceAccount(creditAccount, sourceAccount);
        given(idempotencyService.findAndValidateRecord(eq(IDEMPOTENCY_KEY), eq(EMAIL), any())).willReturn(Optional.empty());

        assertThatThrownBy(() -> creditAccountPaymentService.repay(ACCOUNT_NUMBER, request("250.00"), IDEMPOTENCY_KEY, EMAIL))
                .isInstanceOf(InvalidCreditAccountRepaymentException.class)
                .hasMessage("Credit accounts can only be repaid from a current account");

        assertThat(sourceAccount.getBalance()).isEqualByComparingTo("1000.00");
    }

    @Test
    void repayFromAnotherCurrencyDebitsConvertedAmountUsingTheLockedRate() {
        FxClearingAccountFixtures.stubFxClearingAccounts(internalAccountRepository);

        CreditAccount creditAccount = createCreditAccount(CurrencyCode.USD, "600.00");
        Account sourceAccount = createSourceAccount(AccountType.CURRENT, CurrencyCode.TRY, "20000.00");

        givenCreditAndSourceAccount(creditAccount, sourceAccount);
        given(idempotencyService.findAndValidateRecord(eq(IDEMPOTENCY_KEY), eq(EMAIL), any())).willReturn(Optional.empty());
        given(fxRateService.getCachedRate(EMAIL, LOCK_ID)).willReturn(rateLock(CurrencyCode.USD));
        given(fxRateService.getLockedFxInfo(any(), any(), any(), any(), any())).willCallRealMethod();
        given(referenceGenerator.generate()).willReturn("a".repeat(32), "b".repeat(32), "c".repeat(32));
        given(bankTransactionRepository.save(any(BankTransaction.class))).willAnswer(invocation -> invocation.getArgument(0));

        CreditAccountRepaymentResponse response =
                creditAccountPaymentService.repay(ACCOUNT_NUMBER, request("250.00", LOCK_ID), IDEMPOTENCY_KEY, EMAIL);

        assertThat(response.debitedAmount()).isEqualByComparingTo("8545.75");
        assertThat(response.debitedCurrency()).isEqualTo(CurrencyCode.TRY);
        assertThat(response.creditedAmount()).isEqualByComparingTo("250.00");
        assertThat(response.creditedCurrency()).isEqualTo(CurrencyCode.USD);
        assertThat(response.sourceAccountBalanceAfter()).isEqualByComparingTo("11454.25");
        assertThat(response.creditAccountBalanceAfter()).isEqualByComparingTo("350.00");
    }

    @Test
    void repayInSameCurrencyRejectsALock() {
        CreditAccount creditAccount = createCreditAccount(CurrencyCode.TRY, "600.00");
        Account sourceAccount = createSourceAccount(AccountType.CURRENT, CurrencyCode.TRY, "1000.00");

        givenCreditAndSourceAccount(creditAccount, sourceAccount);

        assertThatThrownBy(() -> creditAccountPaymentService.repay(ACCOUNT_NUMBER, request("250.00", LOCK_ID), IDEMPOTENCY_KEY, EMAIL))
                .isInstanceOf(InvalidCreditAccountRepaymentException.class)
                .hasMessage("Lock ID is not required for same currency repayment");

        verifyNoInteractions(idempotencyService, fxRateService);
    }

    @Test
    void repayRejectsLockWithAnotherBaseCurrency() {
        CreditAccount creditAccount = createCreditAccount(CurrencyCode.USD, "600.00");
        Account sourceAccount = createSourceAccount(AccountType.CURRENT, CurrencyCode.TRY, "20000.00");

        givenCreditAndSourceAccount(creditAccount, sourceAccount);
        given(idempotencyService.findAndValidateRecord(eq(IDEMPOTENCY_KEY), eq(EMAIL), any())).willReturn(Optional.empty());
        given(fxRateService.getCachedRate(EMAIL, LOCK_ID)).willReturn(rateLock(CurrencyCode.TRY));
        given(fxRateService.getLockedFxInfo(any(), any(), any(), any(), any())).willCallRealMethod();
        given(referenceGenerator.generate()).willReturn("a".repeat(32));

        assertThatThrownBy(() -> creditAccountPaymentService.repay(ACCOUNT_NUMBER, request("250.00", LOCK_ID), IDEMPOTENCY_KEY, EMAIL))
                .isInstanceOf(FxRateLockUnavailableException.class)
                .hasMessage("The base currency in the cached fx rate must be the same as the requested currency");

        assertThat(sourceAccount.getBalance()).isEqualByComparingTo("20000.00");
    }

    @Test
    void repayRejectsAmountOverTheSourceAccountBalance() {
        CreditAccount creditAccount = createCreditAccount(CurrencyCode.TRY, "600.00");
        Account sourceAccount = createSourceAccount(AccountType.CURRENT, CurrencyCode.TRY, "100.00");

        givenCreditAndSourceAccount(creditAccount, sourceAccount);
        given(idempotencyService.findAndValidateRecord(eq(IDEMPOTENCY_KEY), eq(EMAIL), any())).willReturn(Optional.empty());
        given(referenceGenerator.generate()).willReturn("a".repeat(32), "b".repeat(32));

        assertThatThrownBy(() -> creditAccountPaymentService.repay(ACCOUNT_NUMBER, request("250.00"), IDEMPOTENCY_KEY, EMAIL))
                .isInstanceOf(InsufficientFundsException.class);

        verify(bankTransactionRepository, never()).save(any());
    }

    private void givenCreditAndSourceAccount(CreditAccount creditAccount, Account sourceAccount) {
        given(creditAccountRepository.findByAccountNumberAndCustomer_Email(ACCOUNT_NUMBER, EMAIL))
                .willReturn(Optional.of(creditAccount));
        given(accountRepository.findByAccountNumberAndCustomer_Email(SOURCE_ACCOUNT_NUMBER, EMAIL))
                .willReturn(Optional.of(sourceAccount));
    }

    private CreditAccount createCreditAccount(CurrencyCode currency, String owed) {
        CreditAccount creditAccount = CreditAccount.createNew(
                ACCOUNT_NUMBER,
                "5".repeat(32),
                customer,
                currency,
                new BigDecimal("1000.00"),
                new BigDecimal("0.2499"),
                LocalDate.of(2026, 1, 15)
        );

        creditAccount.getLedgerAccount().debit(new BigDecimal(owed));

        return creditAccount;
    }

    private Account createSourceAccount(AccountType type, CurrencyCode currency, String balance) {
        Account account = Account.createNew(SOURCE_ACCOUNT_NUMBER, "7".repeat(32), "Main", type, customer, currency);
        account.getLedgerAccount().credit(new BigDecimal(balance));

        return account;
    }

    private static CreditAccountRepaymentRequest request(String amount) {
        return request(amount, null);
    }

    private static CreditAccountRepaymentRequest request(String amount, String lockId) {
        return new CreditAccountRepaymentRequest(SOURCE_ACCOUNT_NUMBER, new BigDecimal(amount), lockId);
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
