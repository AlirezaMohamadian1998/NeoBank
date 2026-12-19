package com.neobank.neobank.creditaccount;

import com.neobank.neobank.account.AccountNumberGenerator;
import com.neobank.neobank.application.ApplicationProperties;
import com.neobank.neobank.application.ApplicationRepository;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.card.credit.CreditCardRepository;
import com.neobank.neobank.card.credit.CreditCardService;
import com.neobank.neobank.creditaccount.statement.CreditStatement;
import com.neobank.neobank.creditaccount.statement.CreditStatementRepository;
import com.neobank.neobank.creditaccount.statement.CreditStatementService;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerRepository;
import com.neobank.neobank.idempotency.IdempotencyService;
import com.neobank.neobank.idempotency.RequestHasher;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.LedgerEntryRepository;
import com.neobank.neobank.transaction.TransactionType;
import com.neobank.neobank.transaction.history.TransactionHistoryItemAssembler;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class CreditAccountServiceTest {

    private static final String EMAIL = "customer@example.com";

    private static final String ACCOUNT_NUMBER = "55".repeat(7);

    @Mock
    private CreditAccountRepository creditAccountRepository;

    @Mock
    private CreditCardRepository creditCardRepository;

    @Mock
    private CreditCardService creditCardService;

    @Mock
    private CreditStatementRepository creditStatementRepository;

    @Mock
    private CreditStatementService creditStatementService;

    @Mock
    private LedgerEntryRepository ledgerEntryRepository;

    @Mock
    private TransactionHistoryItemAssembler transactionHistoryItemAssembler;

    @Mock
    private CustomerRepository customerRepository;

    @Mock
    private AccountNumberGenerator accountNumberGenerator;

    @Mock
    private ApplicationRepository applicationRepository;

    @Mock
    private IdempotencyService idempotencyService;

    @Mock
    private ReferenceGenerator referenceGenerator;

    @Mock
    private AuditLogService auditLogService;

    private final RequestHasher requestHasher = new RequestHasher();

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-23T12:00:00Z"), Clock.systemUTC().getZone());

    private final CreditAccountProperties creditAccountProperties = new CreditAccountProperties(
            Map.of(
                    CurrencyCode.USD, new BigDecimal("5000.00"),
                    CurrencyCode.EUR, new BigDecimal("5000.00"),
                    CurrencyCode.GBP, new BigDecimal("5000.00"),
                    CurrencyCode.TRY, new BigDecimal("150000.00")
            ),
            Map.of(
                    CurrencyCode.USD, new BigDecimal("0.2499"),
                    CurrencyCode.EUR, new BigDecimal("0.2499"),
                    CurrencyCode.GBP, new BigDecimal("0.2499"),
                    CurrencyCode.TRY, new BigDecimal("0.5100")
            ),
            Map.of(
                    CurrencyCode.USD, new BigDecimal("25.00"),
                    CurrencyCode.EUR, new BigDecimal("25.00"),
                    CurrencyCode.GBP, new BigDecimal("25.00"),
                    CurrencyCode.TRY, new BigDecimal("750.00")
            ),
            new BigDecimal("0.03"),
            25,
            Map.of(
                    CurrencyCode.USD, new BigDecimal("25.00"),
                    CurrencyCode.EUR, new BigDecimal("25.00"),
                    CurrencyCode.GBP, new BigDecimal("25.00"),
                    CurrencyCode.TRY, new BigDecimal("750.00")
            )
    );

    private final Customer customer = Customer.createNew(EMAIL, "{bcrypt}encoded-password", "Ada Lovelace");

    private CreditAccountService creditAccountService;

    @BeforeEach
    void setUp() {
        creditAccountService = new CreditAccountService(
                creditAccountRepository,
                creditCardRepository,
                creditCardService,
                creditStatementRepository,
                creditStatementService,
                ledgerEntryRepository,
                transactionHistoryItemAssembler,
                customerRepository,
                creditAccountProperties,
                accountNumberGenerator,
                applicationRepository,
                new ApplicationProperties(Duration.ofDays(30)),
                idempotencyService,
                requestHasher,
                referenceGenerator,
                auditLogService,
                clock
        );
    }

    @Test
    void getStatementLinesQueriesTheStatementWindowAndItsOwnInterest() {
        CreditAccount creditAccount = CreditAccount.createNew(
                ACCOUNT_NUMBER,
                "5".repeat(32),
                customer,
                CurrencyCode.TRY,
                new BigDecimal("1000.00"),
                new BigDecimal("0.2499"),
                LocalDate.of(2026, 1, 15)
        );
        String statementReference = "3".repeat(32);
        BankTransaction interestTransaction = BankTransaction.createNew(
                new BigDecimal("10.27"),
                CurrencyCode.TRY,
                TransactionType.CREDIT_CARD_INTEREST,
                "4".repeat(32),
                null
        );
        ReflectionTestUtils.setField(interestTransaction, "id", 42L);
        CreditStatement statement = CreditStatement.createNew(
                statementReference,
                creditAccount,
                LocalDate.of(2026, 8, 15),
                LocalDate.of(2026, 9, 15),
                LocalDate.of(2026, 10, 10),
                new BigDecimal("600.00"),
                new BigDecimal("510.27"),
                new BigDecimal("535.71"),
                new BigDecimal("10.27"),
                new BigDecimal("25.00"),
                interestTransaction
        );
        Page<LedgerEntry> entries = Page.empty();
        Page<TransactionHistoryItem> items = Page.empty();

        given(creditStatementRepository.findByStatementReferenceAndCreditAccount_Customer_Email(statementReference, EMAIL))
                .willReturn(Optional.of(statement));
        given(ledgerEntryRepository.findStatementLines(
                creditAccount.getLedgerAccount(),
                Instant.parse("2026-08-15T00:00:00Z"),
                Instant.parse("2026-09-15T00:00:00Z"),
                42L,
                PageRequest.of(0, 20, Sort.by(Sort.Order.asc("createdAt"), Sort.Order.asc("id")))
        )).willReturn(entries);
        given(transactionHistoryItemAssembler.toItems(eq(entries), any())).willReturn(items);

        Page<TransactionHistoryItem> result = creditAccountService.getStatementLines(
                statementReference,
                EMAIL,
                PageRequest.of(0, 20, Sort.by(Sort.Order.asc("createdAt")))
        );

        assertThat(result).isSameAs(items);
    }
}
