package com.neobank.neobank.card.support;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.application.ApplicationRepository;
import com.neobank.neobank.application.ApplicationService;
import com.neobank.neobank.audit.AuditEventRepository;
import com.neobank.neobank.card.CardRepository;
import com.neobank.neobank.card.credit.CreditCardRepository;
import com.neobank.neobank.card.credit.CreditCardService;
import com.neobank.neobank.card.credit.dto.CreditCardApplicationRequest;
import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.creditaccount.dto.CreditAccountRepaymentRequest;
import com.neobank.neobank.card.debit.DebitCard;
import com.neobank.neobank.card.debit.DebitCardRepository;
import com.neobank.neobank.card.limit.CardDailySpendRepository;
import com.neobank.neobank.card.limit.CardSpendingLimits;
import com.neobank.neobank.card.payment.CardAuthorizationRepository;
import com.neobank.neobank.card.payment.CardPurchaseDetailsRepository;
import com.neobank.neobank.card.payment.CardRefundDetailsRepository;
import com.neobank.neobank.card.payment.dto.CardAuthorizationResponse;
import com.neobank.neobank.card.payment.dto.CardCaptureRequest;
import com.neobank.neobank.card.payment.dto.CardCaptureResponse;
import com.neobank.neobank.card.payment.dto.CardPurchaseRequest;
import com.neobank.neobank.creditaccount.CreditAccountProperties;
import com.neobank.neobank.creditaccount.CreditAccountRepository;
import com.neobank.neobank.creditaccount.statement.CreditStatementRepository;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerRepository;
import com.neobank.neobank.fx.FxProviderRates;
import com.neobank.neobank.idempotency.IdempotencyRecordRepository;
import com.neobank.neobank.internalaccount.FxClearingAccountFixtures;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.internalaccount.InternalAccountRepository;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountRepository;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.loan.LoanRepository;
import com.neobank.neobank.savings.InterestPeriodRepository;
import com.neobank.neobank.shared.TestContainerConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.BankTransactionRepository;
import com.neobank.neobank.transaction.LedgerEntryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.Map;
import java.util.UUID;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import(TestContainerConfiguration.class)
public abstract class CardIntegrationTestSupport {

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected AccountRepository accountRepository;

    @Autowired
    protected CustomerRepository customerRepository;

    @Autowired
    protected ApplicationRepository applicationRepository;

    @Autowired
    protected AuditEventRepository auditEventRepository;

    @Autowired
    protected DebitCardRepository debitCardRepository;

    @Autowired
    protected CardRepository cardRepository;

    @Autowired
    protected CreditCardRepository creditCardRepository;

    @Autowired
    protected CreditAccountRepository creditAccountRepository;

    @Autowired
    protected CreditStatementRepository creditStatementRepository;

    @Autowired
    protected LedgerAccountRepository ledgerAccountRepository;

    @Autowired
    protected IdempotencyRecordRepository idempotencyRecordRepository;

    @Autowired
    protected InternalAccountRepository internalAccountRepository;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    protected CardAuthorizationRepository cardAuthorizationRepository;

    @Autowired
    protected CardPurchaseDetailsRepository cardPurchaseDetailsRepository;

    @Autowired
    protected CardRefundDetailsRepository cardRefundDetailsRepository;

    @Autowired
    protected CardDailySpendRepository cardDailySpendRepository;

    @Autowired
    protected LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    protected BankTransactionRepository bankTransactionRepository;

    @Autowired
    protected LoanRepository loanRepository;

    @Autowired
    protected InterestPeriodRepository interestPeriodRepository;

    @Autowired
    protected TransactionTemplate transactionTemplate;

    @Autowired
    private ApplicationService applicationService;

    @Autowired
    private CreditCardService creditCardService;

    @Autowired
    private CreditAccountProperties creditAccountProperties;

    @Autowired
    protected Clock clock;

    protected Customer customer;
    protected Account account;

    @BeforeEach
    protected void setUpCardIntegrationFixture() {
        applicationRepository.deleteAll();
        auditEventRepository.deleteAll();
        idempotencyRecordRepository.deleteAll();
        creditStatementRepository.deleteAll();
        cardRefundDetailsRepository.deleteAll();
        cardAuthorizationRepository.deleteAll();
        cardPurchaseDetailsRepository.deleteAll();
        cardDailySpendRepository.deleteAll();
        cardRepository.deleteAll();
        loanRepository.deleteAll();
        interestPeriodRepository.deleteAll();
        jdbcTemplate.update("DELETE FROM notifications");
        ledgerEntryRepository.deleteAll();
        bankTransactionRepository.deleteAll();
        creditAccountRepository.deleteAll();
        accountRepository.deleteAll();
        internalAccountRepository.deleteAll();
        ledgerAccountRepository.deleteAll();
        customerRepository.deleteAll();

        FxClearingAccountFixtures.createFxClearingAccounts(internalAccountRepository);

        customer = customerRepository.save(
                Customer.createNew(
                        "customer@example.com",
                        "{bcrypt}password-hash",
                        "Ada Lovelace"
                )
        );

        account = accountRepository.save(
                Account.createNew(
                        "12345678998745",
                        "1".repeat(32),
                        "test",
                        AccountType.CURRENT,
                        customer,
                        CurrencyCode.TRY
                )
        );
    }

    // Applies for the card and has an Admin approve it at the bank's default limit, the only way a customer gets one
    protected CreditCardRetrieveResponse issueCreditCard(CurrencyCode currency, String idempotencyKey) throws Exception {
        String body = mockMvc.perform(post("/api/credit-card-applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreditCardApplicationRequest(currency)))
                        .header("Idempotency-Key", idempotencyKey)
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String cardReference = applicationService.approveApplication(
                "admin:admin@neobank.test",
                objectMapper.readTree(body).get("applicationReference").asString(),
                creditAccountProperties.getDefaultCreditLimit(currency)
        ).application().creditCard().cardReference();

        return creditCardService.getCreditCard(cardReference, customer.getEmail());
    }

    protected CreditCardRetrieveResponse issueAndActivateCreditCard(CurrencyCode currency, String idempotencyKey) throws Exception {
        CreditCardRetrieveResponse issued = issueCreditCard(currency, idempotencyKey);

        mockMvc.perform(patch("/api/credit-cards/{cardReference}/status/{status}", issued.cardReference(), "ACTIVE")
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isOk());

        return issued;
    }

    protected BigDecimal balanceOf(String accountNumber) {
        return accountRepository.findByAccountNumber(accountNumber).orElseThrow().getBalance();
    }

    protected ResultActions purchase(
            String cardReference,
            String merchantAccountNumber,
            String amount,
            CurrencyCode currency,
            String idempotencyKey
    ) throws Exception {
        CardPurchaseRequest request = new CardPurchaseRequest(
                merchantAccountNumber,
                currency,
                new BigDecimal(amount),
                null,
                "Test merchant"
        );

        return purchase(cardReference, request, idempotencyKey, customer.getEmail());
    }

    protected ResultActions purchase(
            String cardReference,
            CardPurchaseRequest request,
            String idempotencyKey,
            String email
    ) throws Exception {
        return mockMvc.perform(post("/api/cards/{cardReference}/payments", cardReference)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
                .header("Idempotency-Key", idempotencyKey)
                .with(user(email)).with(csrf()));
    }

    // Captures an internal merchant's authorization in full, as its owner, so the purchase is completed.
    protected String transactionReferenceOf(ResultActions purchase) throws Exception {
        CardAuthorizationResponse authorization = authorizationOf(purchase);

        if(authorization.purchaseReference() != null) {
            return authorization.purchaseReference();
        }

        Account merchantAccount = transactionTemplate.execute(status -> {
            Account found = accountRepository.findByLedgerAccount_Id(
                    cardAuthorizationRepository.findByReference(authorization.authorizationReference())
                            .orElseThrow().getMerchantLedgerAccount().getId()
            ).orElseThrow();
            found.getCustomer().getEmail();
            return found;
        });

        String body = capture(
                merchantAccount.getAccountNumber(),
                authorization.authorizationReference(),
                authorization.amount().toPlainString(),
                UUID.randomUUID().toString().replace("-", ""),
                merchantAccount.getCustomer().getEmail()
        )
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return objectMapper.readValue(body, CardCaptureResponse.class).purchaseReference();
    }

    protected CardAuthorizationResponse authorizationOf(ResultActions purchase) throws Exception {
        String body = purchase
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return objectMapper.readValue(body, CardAuthorizationResponse.class);
    }

    protected ResultActions capture(
            String merchantAccountNumber,
            String authorizationReference,
            String amount,
            String idempotencyKey,
            String email
    ) throws Exception {
        return mockMvc.perform(post("/api/accounts/{merchantAccountNumber}/card-authorizations/{authorizationReference}/capture",
                        merchantAccountNumber, authorizationReference)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new CardCaptureRequest(new BigDecimal(amount))))
                .header("Idempotency-Key", idempotencyKey)
                .with(user(email)).with(csrf()));
    }

    protected ResultActions refund(
            String merchantAccountNumber,
            String purchaseReference,
            String idempotencyKey,
            String email
    ) throws Exception {
        return mockMvc.perform(post("/api/accounts/{merchantAccountNumber}/card-refunds/{purchaseReference}", merchantAccountNumber, purchaseReference)
                .header("Idempotency-Key", idempotencyKey)
                .with(user(email)).with(csrf()));
    }

    protected ResultActions repay(String creditAccountNumber, String amount, String lockId, String idempotencyKey) throws Exception {
        return mockMvc.perform(post("/api/credit-accounts/{accountNumber}/repayments", creditAccountNumber)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(
                        new CreditAccountRepaymentRequest(account.getAccountNumber(), new BigDecimal(amount), lockId)
                ))
                .header("Idempotency-Key", idempotencyKey)
                .with(user(customer.getEmail())).with(csrf()));
    }

    protected void giveCreditBalance(String cardReference, String amount) {
        transactionTemplate.executeWithoutResult(status ->
                creditCardRepository.findByCardReference(cardReference).orElseThrow()
                        .getCreditAccount().getLedgerAccount().credit(new BigDecimal(amount))
        );
    }

    protected DebitCard savedActiveDebitCard(String cardReference, CardSpendingLimits limits) {
        DebitCard debitCard = DebitCard.createNew(
                cardReference,
                "1234",
                YearMonth.now(clock).plusYears(5),
                YearMonth.now(clock),
                account,
                limits
        );
        debitCard.activateCard(YearMonth.now(clock));

        return debitCardRepository.save(debitCard);
    }

    protected Account savedMerchantAccount(String email, String accountNumber, String ledgerReference, CurrencyCode currency) {
        Customer merchantCustomer = customerRepository.save(
                Customer.createNew(email, "{bcrypt}password-hash", "Merchant Owner")
        );

        return accountRepository.save(
                Account.createNew(accountNumber, ledgerReference, "merchant", AccountType.CURRENT, merchantCustomer, currency)
        );
    }

    protected FxProviderRates usdBasedRates(String tryPerUsd) {
        return new FxProviderRates(
                "test-provider",
                CurrencyCode.USD,
                Map.of(
                        CurrencyCode.USD, BigDecimal.ONE,
                        CurrencyCode.EUR, new BigDecimal("0.85"),
                        CurrencyCode.GBP, new BigDecimal("0.75"),
                        CurrencyCode.TRY, new BigDecimal(tryPerUsd)
                ),
                Instant.now()
        );
    }

    protected InternalAccount createSettlementAccount(String ledgerReference, CurrencyCode currency) {
        LedgerAccount ledgerAccount = LedgerAccount.createNew(ledgerReference, LedgerAccountType.ASSET, currency, null, null);
        ledgerAccount.debit(new BigDecimal("10000.00"));

        return InternalAccount.createNew(InternalAccountPurpose.SETTLEMENT, ledgerAccount);
    }

    protected void holdAndSave(LedgerAccount ledgerAccount, BigDecimal amount) {
        LedgerAccount current = ledgerAccountRepository.findById(ledgerAccount.getId()).orElseThrow();
        current.hold(amount);
        ledgerAccountRepository.save(current);
    }

    protected void freezeAndSave(LedgerAccount ledgerAccount) {
        LedgerAccount current = ledgerAccountRepository.findById(ledgerAccount.getId()).orElseThrow();
        current.freeze();
        ledgerAccountRepository.save(current);
    }

    protected void closeAndSave(Account target, Account payoutAccount) {
        transactionTemplate.executeWithoutResult(status ->
                accountRepository.findById(target.getId()).orElseThrow()
                        .close(accountRepository.findById(payoutAccount.getId()).orElseThrow(), clock.instant()));
    }
}
