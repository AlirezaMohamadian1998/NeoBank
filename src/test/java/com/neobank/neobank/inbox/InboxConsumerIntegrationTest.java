package com.neobank.neobank.inbox;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountClosingService;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.account.dto.AccountClosingRequest;
import com.neobank.neobank.card.debit.DebitCard;
import com.neobank.neobank.card.payment.CardAuthorizationReversed;
import com.neobank.neobank.card.payment.CardAuthorizationService;
import com.neobank.neobank.card.payment.CardPaymentService;
import com.neobank.neobank.card.payment.CardRefundService;
import com.neobank.neobank.card.payment.dto.CardPurchaseRequest;
import com.neobank.neobank.card.support.TestCardLimits;
import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.creditaccount.CreditAccountPaymentService;
import com.neobank.neobank.creditaccount.dto.CreditAccountPayoutRequest;
import com.neobank.neobank.creditaccount.dto.CreditAccountRepaymentRequest;
import com.neobank.neobank.creditaccount.payoff.CreditAccountClosingService;
import com.neobank.neobank.creditaccount.payoff.dto.CreditAccountClosingRequest;
import com.neobank.neobank.creditaccount.payoff.dto.PayoffQuoteResponse;
import com.neobank.neobank.creditaccount.statement.CreditStatement;
import com.neobank.neobank.creditaccount.statement.CreditStatementService;
import com.neobank.neobank.creditaccount.statement.StatementIssued;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.fx.FxProviderRates;
import com.neobank.neobank.fx.FxRateService;
import com.neobank.neobank.fx.ProviderRateCache;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.ledger.TransactionCompleted;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.loan.collection.CollectionFailed;
import com.neobank.neobank.loan.collection.LoanCollectionService;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.loan.payoff.LoanPayoffService;
import com.neobank.neobank.loan.payoff.dto.LoanPayoffQuoteResponse;
import com.neobank.neobank.loan.payoff.dto.LoanPayoffRequest;
import com.neobank.neobank.outbox.AggregateType;
import com.neobank.neobank.outbox.EventHeaders;
import com.neobank.neobank.outbox.OutboxEvent;
import com.neobank.neobank.outbox.OutboxEventRepository;
import com.neobank.neobank.outbox.OutboxPublisher;
import com.neobank.neobank.shared.KafkaDeadLetterProbe;
import com.neobank.neobank.shared.KafkaTestContainerConfiguration;
import com.neobank.neobank.shared.TestContainerConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.TransactionIntegrationTestSupport;
import com.neobank.neobank.transaction.TransactionType;
import com.neobank.neobank.transaction.deposit.DepositService;
import com.neobank.neobank.transaction.deposit.dto.DepositRequest;
import com.neobank.neobank.transaction.transfer.TransferService;
import com.neobank.neobank.transaction.transfer.dto.TransferRequest;
import com.neobank.neobank.transaction.withdrawal.WithdrawalService;
import com.neobank.neobank.transaction.withdrawal.dto.WithdrawalRequest;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.BDDMockito.given;

@SpringBootTest
@ActiveProfiles("integration")
@Import({TestContainerConfiguration.class, KafkaTestContainerConfiguration.class})
class InboxConsumerIntegrationTest extends TransactionIntegrationTestSupport {

    @Autowired
    private DepositService depositService;

    @Autowired
    private WithdrawalService withdrawalService;

    @Autowired
    private TransferService transferService;

    @Autowired
    private FxRateService fxRateService;

    @MockitoBean
    private ProviderRateCache providerRateCache;

    @Autowired
    private AccountClosingService accountClosingService;

    @Autowired
    private CardPaymentService cardPaymentService;

    @Autowired
    private CardAuthorizationService cardAuthorizationService;

    @Autowired
    private CardRefundService cardRefundService;

    @Autowired
    private CreditAccountPaymentService creditAccountPaymentService;

    @Autowired
    private CreditStatementService creditStatementService;

    @Autowired
    private CreditAccountClosingService creditAccountClosingService;

    @Autowired
    private LoanCollectionService loanCollectionService;

    @Autowired
    private LoanPayoffService loanPayoffService;

    @Autowired
    private LedgerPostingService ledgerPostingService;

    @Autowired
    private OutboxPublisher outboxPublisher;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private KafkaDeadLetterProbe kafkaDeadLetterProbe;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private Clock clock;

    private Customer bob;

    private Account bobAccount;

    @BeforeEach
    void setUpInboxFixture() {
        outboxEventRepository.deleteAll();
        creditAndSave(account, new BigDecimal("40000.00"));

        bob = customerRepository.save(Customer.createNew("bob@example.com", "{bcrypt}encoded-password", "Bob Jones"));
        bobAccount = accountRepository.save(Account.createNew(
                "23456789012345", "b".repeat(32), "Bob's Account", AccountType.CURRENT, bob, CurrencyCode.TRY
        ));

        saveInternalAccount(InternalAccountPurpose.INTEREST_INCOME, "e1".repeat(16), LedgerAccountType.INCOME);
        saveInternalAccount(InternalAccountPurpose.FEE_INCOME, "e2".repeat(16), LedgerAccountType.INCOME);
        saveInternalAccount(InternalAccountPurpose.INTEREST_EXPENSE, "e3".repeat(16), LedgerAccountType.EXPENSE);
    }

    @Test
    void depositAndWithdrawalNotifyTheCustomer() {
        String depositRef = depositService.deposit(
                new DepositRequest(new BigDecimal("150.00"), null, CurrencyCode.TRY, null),
                account.getAccountNumber(), customer.getEmail(), key(1)
        ).transactionReference();
        String withdrawalRef = withdrawalService.withdraw(
                new WithdrawalRequest(new BigDecimal("40.00"), null, CurrencyCode.TRY, null),
                account.getAccountNumber(), customer.getEmail(), key(2)
        ).transactionReference();

        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 2);
        assertThat(notificationsFor(customer.getEmail())).satisfiesExactlyInAnyOrder(
                deposit -> {
                    assertThat(deposit.getTargetReference()).isEqualTo(depositRef);
                    assertThat(deposit.getTitle()).isEqualTo("Deposit");
                    assertThat(deposit.getMessage()).isEqualTo("You deposited 150.00 TRY into Private Account, ending in 0987.");
                },
                withdrawal -> {
                    assertThat(withdrawal.getTargetReference()).isEqualTo(withdrawalRef);
                    assertThat(withdrawal.getTitle()).isEqualTo("Withdrawal");
                    assertThat(withdrawal.getMessage()).isEqualTo("You withdrew 40.00 TRY from Private Account, ending in 0987.");
                }
        );
    }

    @Test
    void aDepositIntoAnUnnamedAccountSaysAccountEndingIn() {
        Account unnamed = accountRepository.save(Account.createNew(
                "99887766554321", "9".repeat(32), null, AccountType.CURRENT, customer, CurrencyCode.TRY
        ));

        String depositRef = depositService.deposit(
                new DepositRequest(new BigDecimal("150.00"), null, CurrencyCode.TRY, null),
                unnamed.getAccountNumber(), customer.getEmail(), key(1)
        ).transactionReference();

        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 1);
        assertThat(notificationsFor(customer.getEmail())).singleElement().satisfies(deposit -> {
            assertThat(deposit.getTargetReference()).isEqualTo(depositRef);
            assertThat(deposit.getTitle()).isEqualTo("Deposit");
            assertThat(deposit.getMessage()).isEqualTo("You deposited 150.00 TRY into account ending in 4321.");
        });
    }

    @Test
    void transferNotifiesBothSidesAndOwnAccountTransferStaysSilent() {
        Account ownSecondAccount = accountRepository.save(Account.createNew(
                "34567890123456", "c".repeat(32), "Second Account", AccountType.CURRENT, customer, CurrencyCode.TRY
        ));

        transferService.transfer(
                new TransferRequest(new BigDecimal("100.00"), ownSecondAccount.getAccountNumber(), null, CurrencyCode.TRY, null),
                account.getAccountNumber(), customer.getEmail(), key(1)
        );
        String crossCustomerRef = transferService.transfer(
                new TransferRequest(new BigDecimal("250.00"), bobAccount.getAccountNumber(), null, CurrencyCode.TRY, null),
                account.getAccountNumber(), customer.getEmail(), key(2)
        ).transactionReference();

        outboxPublisher.publishPendingEvents();

        // Single partition: once the cross-customer transfer arrives, the earlier own-account transfer was already handled
        awaitNotificationsFor(customer.getEmail(), 1);
        awaitNotificationsFor(bob.getEmail(), 1);

        assertThat(notificationsFor(customer.getEmail())).singleElement().satisfies(sent -> {
            assertThat(sent.getTargetReference()).isEqualTo(crossCustomerRef);
            assertThat(sent.getTitle()).isEqualTo("Transfer Sent");
            assertThat(sent.getMessage()).isEqualTo("You sent 250.00 TRY to Bob Jones from Private Account, ending in 0987.");
        });
        assertThat(notificationsFor(bob.getEmail())).singleElement().satisfies(received -> {
            assertThat(received.getTargetReference()).isEqualTo(crossCustomerRef);
            assertThat(received.getTitle()).isEqualTo("Incoming Transfer");
            assertThat(received.getMessage()).isEqualTo("Ada Lovelace sent you 250.00 TRY. It's in Bob's Account, ending in 2345.");
        });
    }

    @Test
    void aCrossCurrencyTransferShowsEachSideItsOwnAmountAndCurrency() {
        Account bobUsdAccount = accountRepository.save(Account.createNew(
                "23456789019876", "e".repeat(32), "Bob's USD Account", AccountType.CURRENT, bob, CurrencyCode.USD
        ));
        given(providerRateCache.getLatestRates()).willReturn(new FxProviderRates(
                "test-provider",
                CurrencyCode.USD,
                Map.of(
                        CurrencyCode.USD, BigDecimal.ONE,
                        CurrencyCode.EUR, new BigDecimal("0.85"),
                        CurrencyCode.GBP, new BigDecimal("0.75"),
                        CurrencyCode.TRY, new BigDecimal("40.00")
                ),
                Instant.now(clock)
        ));
        String lockId = fxRateService.createRateLock(CurrencyCode.TRY, customer.getEmail()).lockId();

        String txRef = transferService.transfer(
                new TransferRequest(new BigDecimal("400.00"), bobUsdAccount.getAccountNumber(), null, CurrencyCode.TRY, lockId),
                account.getAccountNumber(), customer.getEmail(), key(1)
        ).transactionReference();

        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 1);
        awaitNotificationsFor(bob.getEmail(), 1);

        assertThat(notificationsFor(customer.getEmail())).singleElement().satisfies(sent -> {
            assertThat(sent.getTargetReference()).isEqualTo(txRef);
            assertThat(sent.getTitle()).isEqualTo("Transfer Sent");
            assertThat(sent.getMessage()).isEqualTo("You sent 400.00 TRY to Bob Jones from Private Account, ending in 0987.");
        });
        assertThat(notificationsFor(bob.getEmail())).singleElement().satisfies(received -> {
            assertThat(received.getTargetReference()).isEqualTo(txRef);
            assertThat(received.getTitle()).isEqualTo("Incoming Transfer");
            assertThat(received.getMessage()).isEqualTo("Ada Lovelace sent you 10.00 USD. It's in Bob's USD Account, ending in 9876.");
        });
    }

    @Test
    void cardCaptureNotifiesOnlyTheMerchantAndOwnCardIntoOwnMerchantGetsCardSale() {
        DebitCard card = saveActiveDebitCard("2".repeat(32), account);
        Account ownMerchant = accountRepository.save(Account.createNew(
                "45678901234567", "d".repeat(32), "Ada's Shop", AccountType.CURRENT, customer, CurrencyCode.TRY
        ));

        String bobAuthRef = cardPaymentService.authorizePayment(
                card.getCardReference(),
                new CardPurchaseRequest(bobAccount.getAccountNumber(), CurrencyCode.TRY, new BigDecimal("75.00"), null, "Bob Shop"),
                key(1),
                customer.getEmail()
        ).authorizationReference();
        String bobPurchaseRef = cardAuthorizationService.captureForMerchant(
                bobAccount.getAccountNumber(), bobAuthRef, new BigDecimal("75.00"), key(2), bob.getEmail()
        ).purchaseReference();

        String ownAuthRef = cardPaymentService.authorizePayment(
                card.getCardReference(),
                new CardPurchaseRequest(ownMerchant.getAccountNumber(), CurrencyCode.TRY, new BigDecimal("30.00"), null, "Ada Shop"),
                key(3),
                customer.getEmail()
        ).authorizationReference();
        String ownPurchaseRef = cardAuthorizationService.captureForMerchant(
                ownMerchant.getAccountNumber(), ownAuthRef, new BigDecimal("30.00"), key(4), customer.getEmail()
        ).purchaseReference();

        outboxPublisher.publishPendingEvents();

        // Cardholder gets CARD_AUTHORIZATION for each payment and Card Sale only for their own merchant;
        // Bob gets Card Sale only at capture, never at authorization
        awaitNotificationsFor(bob.getEmail(), 1);
        awaitNotificationsFor(customer.getEmail(), 3);

        assertThat(notificationsFor(bob.getEmail())).singleElement().satisfies(sale -> {
            assertThat(sale.getKind()).isEqualTo(NotificationKind.TRANSACTION);
            assertThat(sale.getTargetReference()).isEqualTo(bobPurchaseRef);
            assertThat(sale.getTitle()).isEqualTo("Card Sale");
            assertThat(sale.getMessage()).isEqualTo("You received a Card Sale of 75.00 TRY in Bob's Account, ending in 2345.");
        });
        assertThat(notificationsFor(customer.getEmail())).satisfiesExactlyInAnyOrder(
                bobAuth -> {
                    assertThat(bobAuth.getKind()).isEqualTo(NotificationKind.CARD_AUTHORIZATION);
                    assertThat(bobAuth.getTargetReference()).isEqualTo(bobAuthRef);
                    assertThat(bobAuth.getTitle()).isEqualTo("Card Payment");
                    assertThat(bobAuth.getMessage()).isEqualTo("Card payment: 75.00 TRY at Bob Shop with card ••4242.");
                },
                ownAuth -> {
                    assertThat(ownAuth.getKind()).isEqualTo(NotificationKind.CARD_AUTHORIZATION);
                    assertThat(ownAuth.getTargetReference()).isEqualTo(ownAuthRef);
                    assertThat(ownAuth.getTitle()).isEqualTo("Card Payment");
                    assertThat(ownAuth.getMessage()).isEqualTo("Card payment: 30.00 TRY at Ada Shop with card ••4242.");
                },
                ownSale -> {
                    assertThat(ownSale.getKind()).isEqualTo(NotificationKind.TRANSACTION);
                    assertThat(ownSale.getTargetReference()).isEqualTo(ownPurchaseRef);
                    assertThat(ownSale.getTitle()).isEqualTo("Card Sale");
                    assertThat(ownSale.getMessage()).isEqualTo("You received a Card Sale of 30.00 TRY in Ada's Shop, ending in 4567.");
                }
        );
    }

    @Test
    void cardAuthorizationNotifiesTheCardholderAndNotTheMerchant() {
        DebitCard card = saveActiveDebitCard("2".repeat(32), account);

        String authRef = cardPaymentService.authorizePayment(
                card.getCardReference(),
                new CardPurchaseRequest(bobAccount.getAccountNumber(), CurrencyCode.TRY, new BigDecimal("75.00"), null, "Bob Shop"),
                key(1),
                customer.getEmail()
        ).authorizationReference();

        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 1);
        assertThat(notificationsFor(customer.getEmail())).singleElement().satisfies(auth -> {
            assertThat(auth.getKind()).isEqualTo(NotificationKind.CARD_AUTHORIZATION);
            assertThat(auth.getTargetReference()).isEqualTo(authRef);
            assertThat(auth.getTitle()).isEqualTo("Card Payment");
            assertThat(auth.getMessage()).isEqualTo("Card payment: 75.00 TRY at Bob Shop with card ••4242.");
        });
        assertThat(notificationsFor(bob.getEmail())).isEmpty();
    }

    @Test
    void externalMerchantCardPaymentNotifiesCardholderOnceAtAuthorization() {
        DebitCard card = saveActiveDebitCard("2".repeat(32), account);

        String authRef = cardPaymentService.authorizePayment(
                card.getCardReference(),
                new CardPurchaseRequest(null, CurrencyCode.TRY, new BigDecimal("12.50"), null, "Corner Cafe"),
                key(1),
                customer.getEmail()
        ).authorizationReference();
        // Sentinel on TRANSACTION topic proves the immediate capture's TransactionCompleted event was already consumed and stayed silent
        String sentinelRef = depositService.deposit(
                new DepositRequest(new BigDecimal("5.00"), null, CurrencyCode.TRY, null),
                account.getAccountNumber(), customer.getEmail(), key(2)
        ).transactionReference();

        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 2);
        assertThat(notificationsFor(customer.getEmail())).satisfiesExactlyInAnyOrder(
                auth -> {
                    assertThat(auth.getKind()).isEqualTo(NotificationKind.CARD_AUTHORIZATION);
                    assertThat(auth.getTargetReference()).isEqualTo(authRef);
                    assertThat(auth.getTitle()).isEqualTo("Card Payment");
                    assertThat(auth.getMessage()).isEqualTo("Card payment: 12.50 TRY at Corner Cafe with card ••4242.");
                },
                sentinel -> assertThat(sentinel.getTargetReference()).isEqualTo(sentinelRef)
        );
    }

    @Test
    void crossCurrencyCardAuthorizationShowsTheAmountHeldOnTheCardAccount() {
        DebitCard card = saveActiveDebitCard("2".repeat(32), account);
        given(providerRateCache.getLatestRates()).willReturn(new FxProviderRates(
                "test-provider",
                CurrencyCode.USD,
                Map.of(
                        CurrencyCode.USD, BigDecimal.ONE,
                        CurrencyCode.EUR, new BigDecimal("0.85"),
                        CurrencyCode.GBP, new BigDecimal("0.75"),
                        CurrencyCode.TRY, new BigDecimal("40.00")
                ),
                Instant.now(clock)
        ));

        String authRef = cardPaymentService.authorizePayment(
                card.getCardReference(),
                new CardPurchaseRequest(null, CurrencyCode.USD, new BigDecimal("10.00"), null, "NYC Bakery"),
                key(1),
                customer.getEmail()
        ).authorizationReference();

        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 1);
        assertThat(notificationsFor(customer.getEmail())).singleElement().satisfies(auth -> {
            assertThat(auth.getKind()).isEqualTo(NotificationKind.CARD_AUTHORIZATION);
            assertThat(auth.getTargetReference()).isEqualTo(authRef);
            assertThat(auth.getTitle()).isEqualTo("Card Payment");
            assertThat(auth.getMessage()).isEqualTo("Card payment: 400.00 TRY at NYC Bakery with card ••4242.");
        });
    }

    @Test
    void releasingACardAuthorizationNotifiesOnlyTheCardholder() {
        DebitCard card = saveActiveDebitCard("2".repeat(32), account);

        String authRef = cardPaymentService.authorizePayment(
                card.getCardReference(),
                new CardPurchaseRequest(bobAccount.getAccountNumber(), CurrencyCode.TRY, new BigDecimal("75.00"), null, "Bob Shop"),
                key(1),
                customer.getEmail()
        ).authorizationReference();
        cardAuthorizationService.releaseForMerchant(bobAccount.getAccountNumber(), authRef, bob.getEmail());
        // Repeat release is idempotent and must not record a second event
        cardAuthorizationService.releaseForMerchant(bobAccount.getAccountNumber(), authRef, bob.getEmail());
        assertThat(outboxEventRepository.findAll())
                .filteredOn(event -> event.getType().equals(CardAuthorizationReversed.TYPE))
                .hasSize(1);

        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 2);
        assertThat(notificationsFor(customer.getEmail())).satisfiesExactlyInAnyOrder(
                auth -> {
                    assertThat(auth.getKind()).isEqualTo(NotificationKind.CARD_AUTHORIZATION);
                    assertThat(auth.getTargetReference()).isEqualTo(authRef);
                },
                reversed -> {
                    assertThat(reversed.getKind()).isEqualTo(NotificationKind.CARD_AUTHORIZATION_REVERSED);
                    assertThat(reversed.getTargetReference()).isEqualTo(authRef);
                    assertThat(reversed.getTitle()).isEqualTo("Card Payment Reverted");
                    assertThat(reversed.getMessage()).isEqualTo(
                            "Your 75.00 TRY payment at Bob Shop with card ••4242 was released. The held money is available again."
                    );
                }
        );
        assertThat(notificationsFor(bob.getEmail())).isEmpty();
    }

    @Test
    void expiringACardAuthorizationNotifiesOnlyTheCardholder() {
        DebitCard card = saveActiveDebitCard("2".repeat(32), account);

        String authRef = cardPaymentService.authorizePayment(
                card.getCardReference(),
                new CardPurchaseRequest(bobAccount.getAccountNumber(), CurrencyCode.TRY, new BigDecimal("75.00"), null, "Bob Shop"),
                key(1),
                customer.getEmail()
        ).authorizationReference();
        cardAuthorizationService.expire(authRef, Instant.now(clock).plus(Duration.ofDays(8)));

        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 2);
        assertThat(notificationsFor(customer.getEmail())).satisfiesExactlyInAnyOrder(
                auth -> {
                    assertThat(auth.getKind()).isEqualTo(NotificationKind.CARD_AUTHORIZATION);
                    assertThat(auth.getTargetReference()).isEqualTo(authRef);
                },
                reversed -> {
                    assertThat(reversed.getKind()).isEqualTo(NotificationKind.CARD_AUTHORIZATION_REVERSED);
                    assertThat(reversed.getTargetReference()).isEqualTo(authRef);
                    assertThat(reversed.getTitle()).isEqualTo("Card Payment Reverted");
                    assertThat(reversed.getMessage()).isEqualTo(
                            "Your 75.00 TRY payment at Bob Shop with card ••4242 expired without being captured. The held money is available again."
                    );
                }
        );
        assertThat(notificationsFor(bob.getEmail())).isEmpty();
    }

    @Test
    void cardRefundNotifiesCardholderAndMerchant() {
        DebitCard card = saveActiveDebitCard("2".repeat(32), account);
        String authRef = cardPaymentService.authorizePayment(
                card.getCardReference(),
                new CardPurchaseRequest(bobAccount.getAccountNumber(), CurrencyCode.TRY, new BigDecimal("60.00"), null, "Bob Coffee"),
                key(1),
                customer.getEmail()
        ).authorizationReference();
        String purchaseRef = cardAuthorizationService.captureForMerchant(
                bobAccount.getAccountNumber(), authRef, new BigDecimal("60.00"), key(2), bob.getEmail()
        ).purchaseReference();
        String refundRef = cardRefundService.refundPurchase(
                bobAccount.getAccountNumber(), purchaseRef, key(3), bob.getEmail()
        ).refundReference();

        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 2);
        awaitNotificationsFor(bob.getEmail(), 2);

        assertThat(notificationsFor(customer.getEmail()))
                .filteredOn(n -> n.getTargetReference().equals(refundRef))
                .singleElement().satisfies(refund -> {
                    assertThat(refund.getTitle()).isEqualTo("Card Refund");
                    assertThat(refund.getMessage()).isEqualTo("Bob Coffee refunded 60.00 TRY to Private Account, ending in 0987.");
                });
        assertThat(notificationsFor(bob.getEmail()))
                .filteredOn(n -> n.getTargetReference().equals(refundRef))
                .singleElement().satisfies(saleRefund -> {
                    assertThat(saleRefund.getTitle()).isEqualTo("Sale Refund");
                    assertThat(saleRefund.getMessage()).isEqualTo(
                            "You refunded 60.00 TRY for the Card Sale on %s to card ••%s from Bob's Account, ending in 2345."
                                    .formatted(LocalDate.now(clock), card.getLastFourDigits())
                    );
                });
    }

    @Test
    void refundingAPurchaseMadeWithAnOwnCardIntoAnOwnAccountNotifiesOnlyTheCardholder() {
        DebitCard card = saveActiveDebitCard("2".repeat(32), account);
        Account ownMerchant = accountRepository.save(Account.createNew(
                "45678901234567", "d".repeat(32), "Ada's Shop", AccountType.CURRENT, customer, CurrencyCode.TRY
        ));

        String authRef = cardPaymentService.authorizePayment(
                card.getCardReference(),
                new CardPurchaseRequest(ownMerchant.getAccountNumber(), CurrencyCode.TRY, new BigDecimal("45.00"), null, "Ada's Shop"),
                key(1),
                customer.getEmail()
        ).authorizationReference();
        String purchaseRef = cardAuthorizationService.captureForMerchant(
                ownMerchant.getAccountNumber(), authRef, new BigDecimal("45.00"), key(2), customer.getEmail()
        ).purchaseReference();
        outboxEventRepository.deleteAll();

        String refundRef = cardRefundService.refundPurchase(
                ownMerchant.getAccountNumber(), purchaseRef, key(3), customer.getEmail()
        ).refundReference();

        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 1);
        assertThat(notificationsFor(customer.getEmail())).singleElement().satisfies(refund -> {
            assertThat(refund.getTargetReference()).isEqualTo(refundRef);
            assertThat(refund.getTitle()).isEqualTo("Card Refund");
            assertThat(refund.getMessage()).isEqualTo("Ada's Shop refunded 45.00 TRY to Private Account, ending in 0987.");
        });
    }

    @Test
    void creditAccountRepaymentPayoutInterestAndLateFeeEachWriteOneNotification() {
        CreditAccount creditAccount = CreditAccount.createNew(
                "55556666777788", "a".repeat(32), customer, CurrencyCode.TRY,
                new BigDecimal("5000.00"), new BigDecimal("0.2400"), LocalDate.now(clock)
        );
        creditAccount.getLedgerAccount().debit(new BigDecimal("300.00"));
        creditAccountRepository.save(creditAccount);

        String repaymentRef = creditAccountPaymentService.repay(
                creditAccount.getAccountNumber(),
                new CreditAccountRepaymentRequest(account.getAccountNumber(), new BigDecimal("300.00"), null),
                key(1),
                customer.getEmail()
        ).transactionReference();

        // Simulate a refund leaving a 200.00 TRY credit balance so a Payout can be requested
        transactionTemplate.executeWithoutResult(status -> {
            LedgerAccount creditLedger = ledgerAccountRepository.findById(creditAccount.getLedgerAccount().getId()).orElseThrow();
            creditLedger.credit(new BigDecimal("200.00"));
        });

        String payoutRef = creditAccountPaymentService.payOut(
                creditAccount.getAccountNumber(),
                new CreditAccountPayoutRequest(account.getAccountNumber(), null),
                key(2),
                customer.getEmail()
        ).transactionReference();

        String interestRef = postCreditCharge(creditAccount, TransactionType.CREDIT_CARD_INTEREST, InternalAccountPurpose.INTEREST_INCOME, "15.00");
        String lateFeeRef = postCreditCharge(creditAccount, TransactionType.CREDIT_CARD_LATE_FEE, InternalAccountPurpose.FEE_INCOME, "25.00");

        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 4);
        assertThat(notificationsFor(customer.getEmail())).satisfiesExactlyInAnyOrder(
                repayment -> {
                    assertThat(repayment.getTargetReference()).isEqualTo(repaymentRef);
                    assertThat(repayment.getTitle()).isEqualTo("Credit Account Repayment");
                    assertThat(repayment.getMessage()).isEqualTo("You repaid 300.00 TRY to your Credit Account ending in 7788 from Private Account, ending in 0987.");
                },
                payout -> {
                    assertThat(payout.getTargetReference()).isEqualTo(payoutRef);
                    assertThat(payout.getTitle()).isEqualTo("Credit Account Payout");
                    assertThat(payout.getMessage()).isEqualTo("200.00 TRY was paid out from your Credit Account ending in 7788 to Private Account, ending in 0987.");
                },
                interest -> {
                    assertThat(interest.getTargetReference()).isEqualTo(interestRef);
                    assertThat(interest.getTitle()).isEqualTo("Credit Account Interest");
                    assertThat(interest.getMessage()).isEqualTo("15.00 TRY in interest was charged to your Credit Account ending in 7788.");
                },
                lateFee -> {
                    assertThat(lateFee.getTargetReference()).isEqualTo(lateFeeRef);
                    assertThat(lateFee.getTitle()).isEqualTo("Late Fee");
                    assertThat(lateFee.getMessage()).isEqualTo("A Late Fee of 25.00 TRY was charged to your Credit Account ending in 7788.");
                }
        );
    }

    @Test
    void cycleStatementWithBalanceOwedNotifiesTheCustomer() {
        CreditAccount creditAccount = saveCreditAccount("55556666777701", "a2".repeat(16));
        postCreditActivity(creditAccount, TransactionType.CARD_PURCHASE, EntryDirection.DEBIT, "1000.00");
        outboxEventRepository.deleteAll();

        creditStatementService.closeCyclesAndChargeLateFeesUpTo(creditAccount.getId(), creditAccount.getNextStatementDate());
        CreditStatement statement = creditStatementRepository
                .findFirstByCreditAccountOrderByStatementDateDesc(creditAccount).orElseThrow();

        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 1);
        assertThat(notificationsFor(customer.getEmail())).singleElement().satisfies(issued -> {
            assertThat(issued.getKind()).isEqualTo(NotificationKind.STATEMENT_ISSUED);
            assertThat(issued.getTargetReference()).isEqualTo(statement.getStatementReference());
            assertThat(issued.getDueDate()).isNull();
            assertThat(issued.getTitle()).isEqualTo("Credit Statement Ready");
            assertThat(issued.getMessage()).isEqualTo(
                    "Your statement is ready. Your balance is 1000.00 TRY, with a minimum payment of %s TRY due by %s."
                            .formatted(statement.getMinimumPayment().toPlainString(), statement.getDueDate())
            );
        });
    }

    @Test
    void cycleStatementWithCreditBalanceNotifiesTheCustomer() {
        CreditAccount creditAccount = saveCreditAccount("55556666777702", "a3".repeat(16));
        postCreditActivity(creditAccount, TransactionType.CARD_REFUND, EntryDirection.CREDIT, "200.00");
        outboxEventRepository.deleteAll();

        creditStatementService.closeCyclesAndChargeLateFeesUpTo(creditAccount.getId(), creditAccount.getNextStatementDate());
        CreditStatement statement = creditStatementRepository
                .findFirstByCreditAccountOrderByStatementDateDesc(creditAccount).orElseThrow();

        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 1);
        assertThat(notificationsFor(customer.getEmail())).singleElement().satisfies(issued -> {
            assertThat(issued.getKind()).isEqualTo(NotificationKind.STATEMENT_ISSUED);
            assertThat(issued.getTargetReference()).isEqualTo(statement.getStatementReference());
            assertThat(issued.getTitle()).isEqualTo("Credit Statement Ready");
            assertThat(issued.getMessage()).isEqualTo("Your statement is ready. You have a credit balance of 200.00 TRY. No payment is due.");
        });
    }

    @Test
    void cycleStatementAtZeroWithActivityNotifiesTheCustomer() {
        CreditAccount creditAccount = saveCreditAccount("55556666777703", "a4".repeat(16));
        postCreditActivity(creditAccount, TransactionType.CARD_PURCHASE, EntryDirection.DEBIT, "300.00");
        creditAccountPaymentService.repay(
                creditAccount.getAccountNumber(),
                new CreditAccountRepaymentRequest(account.getAccountNumber(), new BigDecimal("300.00"), null),
                key(1),
                customer.getEmail()
        );
        outboxEventRepository.deleteAll();

        creditStatementService.closeCyclesAndChargeLateFeesUpTo(creditAccount.getId(), creditAccount.getNextStatementDate());
        CreditStatement statement = creditStatementRepository
                .findFirstByCreditAccountOrderByStatementDateDesc(creditAccount).orElseThrow();

        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 1);
        assertThat(notificationsFor(customer.getEmail())).singleElement().satisfies(issued -> {
            assertThat(issued.getKind()).isEqualTo(NotificationKind.STATEMENT_ISSUED);
            assertThat(issued.getTargetReference()).isEqualTo(statement.getStatementReference());
            assertThat(issued.getTitle()).isEqualTo("Credit Statement Ready");
            assertThat(issued.getMessage()).isEqualTo("Your statement is ready. No payment is due.");
        });
    }

    @Test
    void dormantZeroCycleStatementRecordsNoEvent() {
        CreditAccount creditAccount = saveCreditAccount("55556666777704", "a5".repeat(16));

        creditStatementService.closeCyclesAndChargeLateFeesUpTo(creditAccount.getId(), creditAccount.getNextStatementDate());

        assertThat(creditStatementRepository.findFirstByCreditAccountOrderByStatementDateDesc(creditAccount)).isPresent();
        assertThat(outboxEventRepository.findAll())
                .filteredOn(event -> StatementIssued.TYPE.equals(event.getType()))
                .isEmpty();
    }

    @Test
    void closingStatementOnAccountCloseRecordsNoStatementEvent() {
        CreditAccount creditAccount = saveCreditAccount("55556666777705", "a6".repeat(16));
        postCreditActivity(creditAccount, TransactionType.CARD_PURCHASE, EntryDirection.DEBIT, "300.00");
        outboxEventRepository.deleteAll();

        PayoffQuoteResponse quote = creditAccountClosingService.quotePayoff(creditAccount.getAccountNumber(), customer.getEmail());
        creditAccountClosingService.close(
                creditAccount.getAccountNumber(),
                new CreditAccountClosingRequest(quote.quoteId(), account.getAccountNumber(), null),
                key(1),
                customer.getEmail()
        );

        assertThat(creditStatementRepository.findFirstByCreditAccountOrderByStatementDateDesc(creditAccount)).isPresent();
        assertThat(outboxEventRepository.findAll())
                .filteredOn(event -> StatementIssued.TYPE.equals(event.getType()))
                .isEmpty();
    }

    @Test
    void loanDisbursementCollectionAndPayoffNotifyOnceWhileInternalLoanChargesStaySilent() {
        String loanRef = takeLoan(
                new LoanApplicationRequest(
                        new BigDecimal("20000.00"), 6,
                        account.getAccountNumber(), account.getAccountNumber()
                ),
                key(1)
        );
        Loan loan = loanRepository.findByLoanReferenceAndCustomer_Email(loanRef, customer.getEmail()).orElseThrow();
        LocalDate firstDueDate = loan.getInstallments().getFirst().getDueDate();

        loanCollectionService.collectDueInstallments(loan.getId(), firstDueDate);

        LoanPayoffQuoteResponse quote = loanPayoffService.quotePayoff(loanRef, customer.getEmail());
        loanPayoffService.payOff(
                loanRef,
                new LoanPayoffRequest(quote.quoteId(), null),
                customer.getEmail(),
                key(2)
        );

        outboxPublisher.publishPendingEvents();

        // Disbursement + installment #1 Collection + Payoff = 3 (internal LOAN_INTEREST charges stay silent)
        awaitNotificationsFor(customer.getEmail(), 3);
        assertThat(notificationsFor(customer.getEmail()))
                .extracting(Notification::getTitle)
                .containsExactlyInAnyOrder("Loan Disbursement", "Loan Repayment", "Loan Payoff");
        assertThat(notificationsFor(customer.getEmail()))
                .filteredOn(n -> n.getTitle().equals("Loan Repayment"))
                .singleElement().satisfies(repayment ->
                        assertThat(repayment.getMessage()).contains("installment #1").contains("Private Account, ending in 0987"));
    }

    @Test
    void aFailedCollectionNotifiesTheBorrower() {
        Account emptyRepaymentAccount = accountRepository.save(Account.createNew(
                "77778888999900", "7".repeat(32), "Bills Account", AccountType.CURRENT, customer, CurrencyCode.TRY
        ));
        String loanRef = takeLoan(
                new LoanApplicationRequest(
                        new BigDecimal("20000.00"), 6,
                        account.getAccountNumber(), emptyRepaymentAccount.getAccountNumber()
                ),
                key(1)
        );
        outboxEventRepository.deleteAll();

        Loan loan = loanRepository.findByLoanReferenceAndCustomer_Email(loanRef, customer.getEmail()).orElseThrow();
        LocalDate firstDueDate = loan.getInstallments().getFirst().getDueDate();

        loanCollectionService.collectDueInstallments(loan.getId(), firstDueDate);
        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 1);
        assertThat(notificationsFor(customer.getEmail())).singleElement().satisfies(failed -> {
            assertThat(failed.getKind()).isEqualTo(NotificationKind.COLLECTION_FAILED);
            assertThat(failed.getTargetReference()).isEqualTo(loanRef);
            assertThat(failed.getDueDate()).isEqualTo(firstDueDate);
            assertThat(failed.getTitle()).isEqualTo("Failed Collection");
            assertThat(failed.getMessage())
                    .startsWith("We couldn't collect your Loan installment due on %s because Bills Account, ending in 9900 didn't have enough money."
                            .formatted(firstDueDate))
                    .endsWith(" TRY is needed to catch up.");
        });
    }

    @Test
    void twoFailuresForTheSameInstallmentWriteOneNotification() {
        Account emptyRepaymentAccount = accountRepository.save(Account.createNew(
                "77778888999901", "8".repeat(32), "Bills Account", AccountType.CURRENT, customer, CurrencyCode.TRY
        ));
        String loanRef = takeLoan(
                new LoanApplicationRequest(
                        new BigDecimal("20000.00"), 6,
                        account.getAccountNumber(), emptyRepaymentAccount.getAccountNumber()
                ),
                key(1)
        );
        outboxEventRepository.deleteAll();

        Loan loan = loanRepository.findByLoanReferenceAndCustomer_Email(loanRef, customer.getEmail()).orElseThrow();
        LocalDate firstDueDate = loan.getInstallments().getFirst().getDueDate();

        loanCollectionService.collectDueInstallments(loan.getId(), firstDueDate);
        // Second failed attempt on a later day does not record another event
        loanCollectionService.collectDueInstallments(loan.getId(), firstDueDate.plusDays(1));
        List<OutboxEvent> recorded = outboxEventRepository.findAll().stream()
                .filter(event -> CollectionFailed.TYPE.equals(event.getType()))
                .toList();
        assertThat(recorded).hasSize(1);
        OutboxEvent first = recorded.getFirst();

        outboxPublisher.publishPendingEvents();
        awaitNotificationsFor(customer.getEmail(), 1);

        // Even if the same CollectionFailed event is delivered again, dueDate in the dedupe key keeps one row
        ProducerRecord<String, String> redelivery = new ProducerRecord<>(
                AggregateType.LOAN.getTopic(), first.getAggregateId(), first.getPayload()
        );
        redelivery.headers()
                .add(EventHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.TYPE, first.getType().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, String.valueOf(first.getEventVersion()).getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(redelivery);

        // Sentinel on the same single-partition LOAN topic proves the redelivery was already consumed
        LocalDate secondDueDate = loan.getInstallments().get(1).getDueDate();
        loanCollectionService.collectDueInstallments(loan.getId(), secondDueDate);
        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 2);
        assertThat(notificationsFor(customer.getEmail()))
                .filteredOn(n -> n.getKind() == NotificationKind.COLLECTION_FAILED && firstDueDate.equals(n.getDueDate()))
                .singleElement().satisfies(failed -> assertThat(failed.getTargetReference()).isEqualTo(loanRef));
    }

    @Test
    void failedCollectionsForTwoDifferentInstallmentsWriteTwoNotifications() {
        Account emptyRepaymentAccount = accountRepository.save(Account.createNew(
                "77778888999902", "a1".repeat(16), "Bills Account", AccountType.CURRENT, customer, CurrencyCode.TRY
        ));
        String loanRef = takeLoan(
                new LoanApplicationRequest(
                        new BigDecimal("20000.00"), 6,
                        account.getAccountNumber(), emptyRepaymentAccount.getAccountNumber()
                ),
                key(1)
        );
        outboxEventRepository.deleteAll();

        Loan loan = loanRepository.findByLoanReferenceAndCustomer_Email(loanRef, customer.getEmail()).orElseThrow();
        LocalDate firstDueDate = loan.getInstallments().get(0).getDueDate();
        LocalDate secondDueDate = loan.getInstallments().get(1).getDueDate();

        loanCollectionService.collectDueInstallments(loan.getId(), firstDueDate);
        freezeAndSave(emptyRepaymentAccount.getLedgerAccount());
        loanCollectionService.collectDueInstallments(loan.getId(), secondDueDate);

        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 2);
        assertThat(notificationsFor(customer.getEmail())).satisfiesExactlyInAnyOrder(
                first -> {
                    assertThat(first.getKind()).isEqualTo(NotificationKind.COLLECTION_FAILED);
                    assertThat(first.getTargetReference()).isEqualTo(loanRef);
                    assertThat(first.getDueDate()).isEqualTo(firstDueDate);
                    assertThat(first.getMessage()).contains("Bills Account, ending in 9902 didn't have enough money");
                },
                second -> {
                    assertThat(second.getKind()).isEqualTo(NotificationKind.COLLECTION_FAILED);
                    assertThat(second.getTargetReference()).isEqualTo(loanRef);
                    assertThat(second.getDueDate()).isEqualTo(secondDueDate);
                    assertThat(second.getMessage()).contains("Bills Account, ending in 9902 is frozen");
                }
        );
    }

    @Test
    void savingsInterestNotifiesAndAccountClosingPayoutStaysSilent() {
        Account savings = accountRepository.save(Account.createNew(
                "66667777888899", "f".repeat(32), "Rainy Day", AccountType.SAVINGS, customer, CurrencyCode.TRY
        ));
        creditAndSave(savings, new BigDecimal("500.00"));

        String savingsInterestRef = postSavingsInterest(savings, "12.50");
        accountClosingService.close(
                savings.getAccountNumber(),
                new AccountClosingRequest(account.getAccountNumber(), null),
                key(1),
                customer.getEmail()
        );
        // Sentinel after closing payout to prove the silent closing payout was already consumed
        String sentinelRef = depositService.deposit(
                new DepositRequest(new BigDecimal("5.00"), null, CurrencyCode.TRY, null),
                account.getAccountNumber(), customer.getEmail(), key(2)
        ).transactionReference();

        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 2);
        assertThat(notificationsFor(customer.getEmail())).satisfiesExactlyInAnyOrder(
                interest -> {
                    assertThat(interest.getTargetReference()).isEqualTo(savingsInterestRef);
                    assertThat(interest.getTitle()).isEqualTo("Savings Interest");
                    assertThat(interest.getMessage()).isEqualTo("You earned 12.50 TRY in Savings Interest in Rainy Day, ending in 8899.");
                },
                sentinel -> assertThat(sentinel.getTargetReference()).isEqualTo(sentinelRef)
        );
    }

    @Test
    void aRedeliveredTransactionEventWritesOnlyOneNotification() {
        depositService.deposit(
                new DepositRequest(new BigDecimal("100.00"), null, CurrencyCode.TRY, null),
                account.getAccountNumber(), customer.getEmail(), key(1)
        );
        OutboxEvent first = outboxEventRepository.findAll().stream()
                .filter(event -> TransactionCompleted.TYPE.equals(event.getType()))
                .findFirst().orElseThrow();

        outboxPublisher.publishPendingEvents();
        awaitNotificationsFor(customer.getEmail(), 1);

        ProducerRecord<String, String> redelivery = new ProducerRecord<>(
                AggregateType.TRANSACTION.getTopic(), first.getAggregateId(), first.getPayload()
        );
        redelivery.headers()
                .add(EventHeaders.ID, first.getId().toString().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.TYPE, first.getType().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, String.valueOf(first.getEventVersion()).getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(redelivery);

        depositService.deposit(
                new DepositRequest(new BigDecimal("20.00"), null, CurrencyCode.TRY, null),
                account.getAccountNumber(), customer.getEmail(), key(2)
        );
        outboxPublisher.publishPendingEvents();

        awaitNotificationsFor(customer.getEmail(), 2);
        assertThat(notificationsFor(customer.getEmail()))
                .extracting(Notification::getMessage)
                .containsExactlyInAnyOrder(
                        "You deposited 100.00 TRY into Private Account, ending in 0987.",
                        "You deposited 20.00 TRY into Private Account, ending in 0987."
                );
    }

    @Test
    void unknownEventTypeAndVersionAreDeadLetteredWithoutRetries() {
        String unknownTypeKey = UUID.randomUUID().toString();
        ProducerRecord<String, String> unknownType = new ProducerRecord<>(AggregateType.TRANSACTION.getTopic(), unknownTypeKey, "{}");
        unknownType.headers()
                .add(EventHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.TYPE, "UnknownEvent".getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, "1".getBytes(StandardCharsets.UTF_8));

        assertThat(kafkaDeadLetterProbe.sendAndAwaitDeadLetterWithoutRetries(unknownType)).hasSize(1);

        String unknownVersionKey = UUID.randomUUID().toString();
        ProducerRecord<String, String> unknownVersion = new ProducerRecord<>(AggregateType.TRANSACTION.getTopic(), unknownVersionKey, "{}");
        unknownVersion.headers()
                .add(EventHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.TYPE, TransactionCompleted.TYPE.getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, "99".getBytes(StandardCharsets.UTF_8));

        assertThat(kafkaDeadLetterProbe.sendAndAwaitDeadLetterWithoutRetries(unknownVersion)).hasSize(1);
    }

    private DebitCard saveActiveDebitCard(String cardReference, Account fundingAccount) {
        YearMonth now = YearMonth.now(clock);
        DebitCard card = DebitCard.createNew(
                cardReference, "4242", now.plusYears(2), now, fundingAccount, TestCardLimits.generous()
        );
        card.activateCard(now);
        return debitCardRepository.save(card);
    }

    private void saveInternalAccount(InternalAccountPurpose purpose, String ledgerRef, LedgerAccountType type) {
        LedgerAccount ledger = LedgerAccount.createNew(ledgerRef, type, CurrencyCode.TRY, null, null);
        internalAccountRepository.save(InternalAccount.createNew(purpose, ledger));
    }

    private CreditAccount saveCreditAccount(String accountNumber, String ledgerRef) {
        return creditAccountRepository.save(CreditAccount.createNew(
                accountNumber, ledgerRef, customer, CurrencyCode.TRY,
                new BigDecimal("5000.00"), new BigDecimal("0.2400"), LocalDate.now(clock)
        ));
    }

    private void postCreditActivity(CreditAccount creditAccount, TransactionType type, EntryDirection cardDirection, String amount) {
        transactionTemplate.executeWithoutResult(status -> {
            CreditAccount managed = creditAccountRepository.findById(creditAccount.getId()).orElseThrow();
            InternalAccount settlement = internalAccountRepository
                    .findByPurposeAndCurrency(InternalAccountPurpose.SETTLEMENT, CurrencyCode.TRY).orElseThrow();
            BankTransaction tx = BankTransaction.createNew(
                    new BigDecimal(amount), CurrencyCode.TRY, type, UUID.randomUUID().toString().replace("-", ""), null
            );
            EntryDirection settlementDirection = cardDirection == EntryDirection.DEBIT ? EntryDirection.CREDIT : EntryDirection.DEBIT;
            ledgerPostingService.post(tx, managed.getLedgerAccount(), cardDirection, new BigDecimal(amount));
            ledgerPostingService.postInternal(tx, settlement, settlementDirection, new BigDecimal(amount));
            ledgerPostingService.complete(tx);
            bankTransactionRepository.save(tx);
        });
    }

    private String postCreditCharge(CreditAccount creditAccount, TransactionType type, InternalAccountPurpose purpose, String amount) {
        return transactionTemplate.execute(status -> {
            CreditAccount managed = creditAccountRepository.findById(creditAccount.getId()).orElseThrow();
            InternalAccount income = internalAccountRepository.findByPurposeAndCurrency(purpose, CurrencyCode.TRY).orElseThrow();
            BankTransaction tx = BankTransaction.createNew(
                    new BigDecimal(amount), CurrencyCode.TRY, type, UUID.randomUUID().toString().replace("-", ""), null
            );
            ledgerPostingService.post(tx, managed.getLedgerAccount(), EntryDirection.DEBIT, new BigDecimal(amount));
            ledgerPostingService.postInternal(tx, income, EntryDirection.CREDIT, new BigDecimal(amount));
            ledgerPostingService.complete(tx);
            return bankTransactionRepository.save(tx).getReference();
        });
    }

    private String postSavingsInterest(Account savings, String amount) {
        return transactionTemplate.execute(status -> {
            Account managed = accountRepository.findById(savings.getId()).orElseThrow();
            InternalAccount expense = internalAccountRepository
                    .findByPurposeAndCurrency(InternalAccountPurpose.INTEREST_EXPENSE, CurrencyCode.TRY).orElseThrow();
            BankTransaction tx = BankTransaction.createNew(
                    new BigDecimal(amount), CurrencyCode.TRY, TransactionType.SAVINGS_INTEREST,
                    UUID.randomUUID().toString().replace("-", ""), null
            );
            ledgerPostingService.postInternal(tx, expense, EntryDirection.DEBIT, new BigDecimal(amount));
            ledgerPostingService.post(tx, managed.getLedgerAccount(), EntryDirection.CREDIT, new BigDecimal(amount));
            ledgerPostingService.complete(tx);
            return bankTransactionRepository.save(tx).getReference();
        });
    }

    private List<Notification> notificationsFor(String email) {
        return notificationRepository.findByCustomer_Email(email, org.springframework.data.domain.Pageable.unpaged()).getContent();
    }

    private void awaitNotificationsFor(String email, int expected) {
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(notificationsFor(email)).hasSize(expected));
    }

    private static String key(int n) {
        return "%032x".formatted(n);
    }
}
