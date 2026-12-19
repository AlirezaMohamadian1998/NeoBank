package com.neobank.neobank.ledger;

import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.internalaccount.InternalAccountRepository;
import com.neobank.neobank.outbox.AggregateType;
import com.neobank.neobank.outbox.OutboxService;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class LedgerPostingServiceTest {

    private LedgerPostingService postingService;
    private BankTransaction transaction;
    private LedgerAccount liabilityAccount;
    private InternalAccountRepository internalAccountRepository;
    private OutboxService outboxService;

    @BeforeEach
    void setUp() {
        ReferenceGenerator referenceGenerator = mock(ReferenceGenerator.class);

        given(referenceGenerator.generate()).willReturn(
                "11111111111111111111111111111111",
                "22222222222222222222222222222222",
                "33333333333333333333333333333333"
        );

        internalAccountRepository = mock(InternalAccountRepository.class);

        outboxService = mock(OutboxService.class);

        postingService = new LedgerPostingService(referenceGenerator, internalAccountRepository, outboxService);

        transaction = BankTransaction.createNew(
                new BigDecimal("100.00"),
                CurrencyCode.TRY,
                TransactionType.DEPOSIT,
                "0123456789abcdef0123456789abcdef",
                null
        );

        liabilityAccount = LedgerAccount.createNew(
                "abcdef0123456789abcdef0123456789",
                LedgerAccountType.LIABILITY,
                CurrencyCode.TRY,
                BigDecimal.ZERO,
                null
        );
    }

    @Test
    void postingAddsOneEntryWithThePostingDataAndLeavesTransactionPending() {
        BigDecimal amount = new BigDecimal("125.50");

        LedgerEntry entry = postingService.post(
                transaction,
                liabilityAccount,
                EntryDirection.CREDIT,
                amount
        );

        assertThat(transaction.getEntries())
                .containsExactly(entry);

        assertThat(transaction.getStatus())
                .isEqualTo(TransactionStatus.PENDING);

        assertThat(entry.getAmount())
                .isEqualByComparingTo(new BigDecimal("125.50"));

        assertThat(entry.getDirection())
                .isEqualTo(EntryDirection.CREDIT);

        assertThat(entry.getLedgerAccount())
                .isSameAs(liabilityAccount);

        assertThat(entry.getBankTransaction())
                .isSameAs(transaction);

        assertThat(entry.getCurrency())
                .isEqualTo(CurrencyCode.TRY);

        assertThat(entry.getCurrency())
                .isEqualTo(liabilityAccount.getCurrency());

        assertThat(entry.getBalanceAfter())
                .isEqualByComparingTo(new BigDecimal("125.50"));
    }

    @Test
    void postingADebitFromHoldAddsADebitEntryForTheDebitAmountAndReleasesTheHold() {
        postingService.post(transaction, liabilityAccount, EntryDirection.CREDIT, new BigDecimal("100.00"));
        liabilityAccount.hold(new BigDecimal("80.00"));

        LedgerEntry entry = postingService.postDebitFromHold(
                transaction,
                liabilityAccount,
                new BigDecimal("80.00"),
                new BigDecimal("60.00")
        );

        assertThat(entry.getDirection()).isEqualTo(EntryDirection.DEBIT);
        assertThat(entry.getAmount()).isEqualByComparingTo(new BigDecimal("60.00"));
        assertThat(entry.getBalanceAfter()).isEqualByComparingTo(new BigDecimal("40.00"));
        assertThat(liabilityAccount.getHeldAmount()).isEqualByComparingTo(new BigDecimal("0.00"));
    }

    @Test
    void insufficientFundsLeaveBalanceAndEntriesUnchanged() {
        postingService.post(
                transaction,
                liabilityAccount,
                EntryDirection.CREDIT,
                new BigDecimal("100.00")
        );

        int entriesBefore = transaction.getEntries().size();

        assertThatThrownBy(() -> postingService.post(
                transaction,
                liabilityAccount,
                EntryDirection.DEBIT,
                new BigDecimal("100.01")
        ))
                .isInstanceOf(InsufficientFundsException.class)
                .hasMessage("Insufficient funds");

        assertThat(liabilityAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("100.00"));

        assertThat(transaction.getEntries())
                .hasSize(entriesBefore);
    }

    @Test
    void invalidAmountLeavesBalanceAndEntriesUnchanged() {
        BigDecimal balanceBefore = liabilityAccount.getBalance();

        assertThatThrownBy(() -> postingService.post(
                transaction,
                liabilityAccount,
                EntryDirection.CREDIT,
                BigDecimal.ZERO
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Amount must be greater than zero");

        assertThat(liabilityAccount.getBalance())
                .isEqualByComparingTo(balanceBefore);

        assertThat(transaction.getEntries())
                .isEmpty();
    }

    @Test
    void nullTransactionIsRejected() {
        assertThatThrownBy(() -> postingService.post(
                null,
                liabilityAccount,
                EntryDirection.CREDIT,
                new BigDecimal("100.00")
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("transaction must not be null");

        assertThat(liabilityAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("0.00"));
    }

    @Test
    void nullLedgerAccountIsRejected() {
        assertThatThrownBy(() -> postingService.post(
                transaction,
                null,
                EntryDirection.CREDIT,
                new BigDecimal("100.00")
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("ledgerAccount must not be null");

        assertThat(transaction.getEntries())
                .isEmpty();
    }

    @Test
    void nullDirectionIsRejected() {
        assertThatThrownBy(() -> postingService.post(
                transaction,
                liabilityAccount,
                null,
                new BigDecimal("100.00")
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("direction must not be null");

        assertThat(liabilityAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("0.00"));

        assertThat(transaction.getEntries())
                .isEmpty();
    }

    @Test
    void postingToCompletedTransactionIsRejectedBeforeChangingBalance() {
        LedgerAccount assetAccount = LedgerAccount.createNew(
                "44444444444444444444444444444444",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                BigDecimal.ZERO,
                null
        );

        postingService.post(
                transaction,
                liabilityAccount,
                EntryDirection.CREDIT,
                new BigDecimal("100.00")
        );

        postingService.post(
                transaction,
                assetAccount,
                EntryDirection.DEBIT,
                new BigDecimal("100.00")
        );

        transaction.complete();

        BigDecimal balanceBefore = liabilityAccount.getBalance();
        int entriesBefore = transaction.getEntries().size();

        assertThatThrownBy(() -> postingService.post(
                transaction,
                liabilityAccount,
                EntryDirection.CREDIT,
                new BigDecimal("50.00")
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("transaction must be pending");

        assertThat(liabilityAccount.getBalance())
                .isEqualByComparingTo(balanceBefore);

        assertThat(transaction.getEntries())
                .hasSize(entriesBefore);

        assertThat(transaction.getStatus())
                .isEqualTo(TransactionStatus.COMPLETED);
    }

    @Test
    void multiplePostingsCreateEntriesWithSuccessiveBalanceAfterValues() {
        LedgerEntry firstEntry = postingService.post(
                transaction,
                liabilityAccount,
                EntryDirection.CREDIT,
                new BigDecimal("100.00")
        );

        LedgerEntry secondEntry = postingService.post(
                transaction,
                liabilityAccount,
                EntryDirection.DEBIT,
                new BigDecimal("30.00")
        );

        LedgerEntry thirdEntry = postingService.post(
                transaction,
                liabilityAccount,
                EntryDirection.CREDIT,
                new BigDecimal("20.00")
        );

        assertThat(transaction.getEntries())
                .containsExactly(
                        firstEntry,
                        secondEntry,
                        thirdEntry
                );

        assertThat(firstEntry.getBalanceAfter())
                .isEqualByComparingTo(new BigDecimal("100.00"));

        assertThat(secondEntry.getBalanceAfter())
                .isEqualByComparingTo(new BigDecimal("70.00"));

        assertThat(thirdEntry.getBalanceAfter())
                .isEqualByComparingTo(new BigDecimal("90.00"));

        assertThat(liabilityAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("90.00"));
    }

    @Test
    void fxClearingBalancesEachCurrencyAgainstItsClearingAccountInCurrencyOrder() {
        LedgerAccount tryCustomer = LedgerAccount.createNew("a0000000000000000000000000000001", LedgerAccountType.LIABILITY, CurrencyCode.TRY, null, null);
        LedgerAccount usdCustomer = LedgerAccount.createNew("a0000000000000000000000000000002", LedgerAccountType.LIABILITY, CurrencyCode.USD, null, null);
        LedgerAccount tryClearing = clearingAccount("c0000000000000000000000000000001", CurrencyCode.TRY);
        LedgerAccount usdClearing = clearingAccount("c0000000000000000000000000000002", CurrencyCode.USD);

        postingService.post(transaction, tryCustomer, EntryDirection.DEBIT, new BigDecimal("100.00"));
        postingService.post(transaction, usdCustomer, EntryDirection.CREDIT, new BigDecimal("2.50"));

        postingService.postFxClearing(transaction);

        List<LedgerEntry> entries = transaction.getEntries();

        assertThat(entries).hasSize(4);

        assertThat(entries.get(2).getLedgerAccount()).isSameAs(usdClearing);
        assertThat(entries.get(2).getDirection()).isEqualTo(EntryDirection.DEBIT);
        assertThat(entries.get(2).getAmount()).isEqualByComparingTo(new BigDecimal("2.50"));

        assertThat(entries.get(3).getLedgerAccount()).isSameAs(tryClearing);
        assertThat(entries.get(3).getDirection()).isEqualTo(EntryDirection.CREDIT);
        assertThat(entries.get(3).getAmount()).isEqualByComparingTo(new BigDecimal("100.00"));

        assertThat(entries.get(2).getBalanceAfter()).isNull();
        assertThat(entries.get(3).getBalanceAfter()).isNull();
        assertThat(tryClearing.getBalance()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(usdClearing.getBalance()).isEqualByComparingTo(BigDecimal.ZERO);

        assertThat(transaction.getNetAmountsByCurrency().values())
                .allSatisfy(netAmount -> assertThat(netAmount).isEqualByComparingTo(BigDecimal.ZERO));
    }

    @Test
    void fxClearingForADebitFromHoldUsesTheDebitedAmountNotTheHeldAmount() {
        LedgerAccount tryCustomer = LedgerAccount.createNew("a0000000000000000000000000000001", LedgerAccountType.LIABILITY, CurrencyCode.TRY, null, null);
        LedgerAccount usdMerchant = LedgerAccount.createNew("a0000000000000000000000000000002", LedgerAccountType.LIABILITY, CurrencyCode.USD, null, null);
        LedgerAccount tryClearing = clearingAccount("c0000000000000000000000000000001", CurrencyCode.TRY);
        clearingAccount("c0000000000000000000000000000002", CurrencyCode.USD);

        BankTransaction funding = BankTransaction.createNew(
                new BigDecimal("100.00"),
                CurrencyCode.TRY,
                TransactionType.DEPOSIT,
                "fedcba9876543210fedcba9876543210",
                null
        );
        postingService.post(funding, tryCustomer, EntryDirection.CREDIT, new BigDecimal("100.00"));
        tryCustomer.hold(new BigDecimal("80.00"));

        postingService.postDebitFromHold(transaction, tryCustomer, new BigDecimal("80.00"), new BigDecimal("60.00"));
        postingService.post(transaction, usdMerchant, EntryDirection.CREDIT, new BigDecimal("1.50"));

        postingService.postFxClearing(transaction);

        assertThat(transaction.getEntries().getLast().getLedgerAccount()).isSameAs(tryClearing);
        assertThat(transaction.getEntries().getLast().getAmount()).isEqualByComparingTo(new BigDecimal("60.00"));
    }

    @Test
    void internalPostingLeavesTheBalanceUntouchedAndRecordsAnEventForTheProjection() {
        LedgerAccount settlementLedger = LedgerAccount.createNew(
                "55555555555555555555555555555555",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                null,
                null
        );
        InternalAccount settlementAccount = InternalAccount.createNew(InternalAccountPurpose.SETTLEMENT, settlementLedger);

        LedgerEntry entry = postingService.postInternal(transaction, settlementAccount, EntryDirection.DEBIT, new BigDecimal("100"));

        assertThat(entry.getBalanceAfter()).isNull();
        assertThat(entry.getAmount()).isEqualByComparingTo(new BigDecimal("100.00"));
        assertThat(settlementLedger.getBalance()).isEqualByComparingTo(BigDecimal.ZERO);

        verify(outboxService).record(
                AggregateType.INTERNAL_ACCOUNT,
                "55555555555555555555555555555555",
                InternalEntryPosted.TYPE,
                InternalEntryPosted.VERSION,
                new InternalEntryPosted(
                        "11111111111111111111111111111111",
                        "0123456789abcdef0123456789abcdef",
                        "55555555555555555555555555555555",
                        EntryDirection.DEBIT,
                        new BigDecimal("100.00"),
                        CurrencyCode.TRY
                )
        );
    }

    @Test
    void customerPostingRecordsNoEvent() {
        postingService.post(transaction, liabilityAccount, EntryDirection.CREDIT, new BigDecimal("100.00"));

        verifyNoInteractions(outboxService);
    }

    @Test
    void fxClearingPostsNothingWhenEveryCurrencyAlreadyBalances() {
        LedgerAccount assetAccount = LedgerAccount.createNew(
                "44444444444444444444444444444444",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                null,
                null
        );

        postingService.post(transaction, assetAccount, EntryDirection.DEBIT, new BigDecimal("100.00"));
        postingService.post(transaction, liabilityAccount, EntryDirection.CREDIT, new BigDecimal("100.00"));

        postingService.postFxClearing(transaction);

        assertThat(transaction.getEntries()).hasSize(2);
        verifyNoInteractions(internalAccountRepository);
    }

    @Test
    void fxClearingWithoutAClearingAccountForTheCurrencyIsRejected() {
        LedgerAccount tryCustomer = LedgerAccount.createNew("a0000000000000000000000000000001", LedgerAccountType.LIABILITY, CurrencyCode.TRY, null, null);
        given(internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.FX_CLEARING, CurrencyCode.TRY))
                .willReturn(Optional.empty());

        postingService.post(transaction, tryCustomer, EntryDirection.DEBIT, new BigDecimal("100.00"));

        assertThatThrownBy(() -> postingService.postFxClearing(transaction))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("FX clearing account not found for TRY");
    }

    @Test
    void completingABalancedTransactionMarksItCompleted() {
        LedgerAccount assetAccount = LedgerAccount.createNew(
                "44444444444444444444444444444444",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                BigDecimal.ZERO,
                null
        );

        postingService.post(transaction, assetAccount, EntryDirection.DEBIT, new BigDecimal("100.00"));
        postingService.post(transaction, liabilityAccount, EntryDirection.CREDIT, new BigDecimal("100.00"));

        postingService.complete(transaction);

        assertThat(transaction.getStatus()).isEqualTo(TransactionStatus.COMPLETED);
        verify(outboxService).record(
                AggregateType.TRANSACTION,
                "0123456789abcdef0123456789abcdef",
                TransactionCompleted.TYPE,
                TransactionCompleted.VERSION,
                new TransactionCompleted("0123456789abcdef0123456789abcdef")
        );
    }

    private LedgerAccount clearingAccount(String reference, CurrencyCode currency) {
        LedgerAccount ledgerAccount = LedgerAccount.createNew(reference, LedgerAccountType.LIABILITY, currency, null, null);

        given(internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.FX_CLEARING, currency))
                .willReturn(Optional.of(InternalAccount.createNew(InternalAccountPurpose.FX_CLEARING, ledgerAccount)));

        return ledgerAccount;
    }
}
