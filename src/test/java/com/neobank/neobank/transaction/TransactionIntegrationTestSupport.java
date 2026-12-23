package com.neobank.neobank.transaction;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.application.ApplicationRepository;
import com.neobank.neobank.application.ApplicationService;
import com.neobank.neobank.audit.AuditEventRepository;
import com.neobank.neobank.card.CardRepository;
import com.neobank.neobank.card.debit.DebitCardRepository;
import com.neobank.neobank.card.limit.CardDailySpendRepository;
import com.neobank.neobank.card.payment.CardAuthorizationRepository;
import com.neobank.neobank.card.payment.CardPurchaseDetailsRepository;
import com.neobank.neobank.card.payment.CardRefundDetailsRepository;
import com.neobank.neobank.creditaccount.CreditAccountRepository;
import com.neobank.neobank.creditaccount.statement.CreditStatementRepository;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerRepository;
import com.neobank.neobank.idempotency.IdempotencyRecordRepository;
import com.neobank.neobank.idempotency.IdempotencyService;
import com.neobank.neobank.internalaccount.FxClearingAccountFixtures;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.internalaccount.InternalAccountRepository;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountRepository;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.loan.LoanRepository;
import com.neobank.neobank.loan.LoanService;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.savings.InterestPeriodRepository;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicInteger;

import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

public abstract class TransactionIntegrationTestSupport {

    protected static final String IDEMPOTENCY_KEY = "11111111111111111111111111111111";

    @Autowired
    private LoanService loanService;

    @Autowired
    private ApplicationService applicationService;

    @Autowired
    protected BankTransactionRepository bankTransactionRepository;

    @Autowired
    protected LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    protected CustomerRepository customerRepository;

    @Autowired
    protected ApplicationRepository applicationRepository;

    @Autowired
    protected AuditEventRepository auditEventRepository;

    @Autowired
    protected AccountRepository accountRepository;

    @Autowired
    protected LedgerAccountRepository ledgerAccountRepository;

    @Autowired
    protected IdempotencyRecordRepository idempotencyRecordRepository;

    @Autowired
    protected InternalAccountRepository internalAccountRepository;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    protected DebitCardRepository debitCardRepository;

    @Autowired
    protected CardRepository cardRepository;

    @Autowired
    protected CreditAccountRepository creditAccountRepository;

    @Autowired
    protected CreditStatementRepository creditStatementRepository;

    @Autowired
    protected CardDailySpendRepository cardDailySpendRepository;

    @Autowired
    protected CardAuthorizationRepository cardAuthorizationRepository;

    @Autowired
    protected CardPurchaseDetailsRepository cardPurchaseDetailsRepository;

    @Autowired
    protected CardRefundDetailsRepository cardRefundDetailsRepository;

    @Autowired
    protected LoanRepository loanRepository;

    @Autowired
    protected InterestPeriodRepository interestPeriodRepository;

    protected Account account;
    protected Customer customer;
    protected InternalAccount internalAccountTRY;
    protected InternalAccount internalAccountUSD;

    @BeforeEach
    protected void setUpTransactionIntegrationFixture() {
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
        jdbcTemplate.update("DELETE FROM projected_internal_entries");
        ledgerEntryRepository.deleteAll();
        bankTransactionRepository.deleteAll();
        creditAccountRepository.deleteAll();
        accountRepository.deleteAll();
        internalAccountRepository.deleteAll();
        ledgerAccountRepository.deleteAll();
        customerRepository.deleteAll();

        customer = customerRepository.save(Customer.createNew(
                "customer@example.com",
                "{bcrypt}encoded-password",
                "Ada Lovelace"
                )
        );

        account = accountRepository.save(Account.createNew(
                "12345678900987",
                "7f3c8a21d9e64b5fa2c17e9084bd6a31",
                "Private Account",
                AccountType.CURRENT,
                customer,
                CurrencyCode.TRY
                )
        );

        LedgerAccount internalLedgerAccountTRY = LedgerAccount.createNew(
                "9f3c8a21d9e64b5fa2c17e9084bd6a33",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                null,
                null
        );

        internalLedgerAccountTRY.debit(new BigDecimal("10000.00"));

        internalAccountTRY = internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.SETTLEMENT,
                internalLedgerAccountTRY
        ));

        LedgerAccount internalLedgerAccountUSD = LedgerAccount.createNew(
                "9c3c8a21d9e64b5fa2c17e9084bd6d33",
                LedgerAccountType.ASSET,
                CurrencyCode.USD,
                null,
                null
        );

        internalLedgerAccountUSD.debit(new BigDecimal("10000.00"));

        internalAccountUSD = internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.SETTLEMENT,
                internalLedgerAccountUSD
        ));

        FxClearingAccountFixtures.createFxClearingAccounts(internalAccountRepository);
    }

    // The first request stops while it holds the account's lock, until PostgreSQL shows another one waiting. Returns how often
    // a request looked up its Idempotency Key, which is once per attempt.
    protected AtomicInteger holdTheFirstRequestUntilASecondWaits(IdempotencyService idempotencyServiceSpy) {
        AtomicInteger lookups = new AtomicInteger();

        doAnswer(invocation -> {
            if (lookups.incrementAndGet() == 1) {
                await().until(() -> jdbcTemplate.queryForObject("SELECT count(*) FROM pg_locks WHERE NOT granted", Integer.class) > 0);
            }
            return invocation.callRealMethod();
        }).when(AopTestUtils.<IdempotencyService>getUltimateTargetObject(idempotencyServiceSpy))
                .findAndValidateRecord(anyString(), anyString(), anyString());

        return lookups;
    }

    // Applies for the Loan and has an Admin approve it, the only way a customer gets one
    protected String takeLoan(LoanApplicationRequest request, String idempotencyKey) {
        String applicationReference = loanService.submitLoanApplication(request, customer.getEmail(), idempotencyKey).applicationReference();

        return applicationService.approveApplication("admin:admin@neobank.test", applicationReference, null).application().loan().loanReference();
    }

    protected void creditAndSave(Account account, BigDecimal amount) {
        account.getLedgerAccount().credit(amount);
        ledgerAccountRepository.save(account.getLedgerAccount());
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
}
