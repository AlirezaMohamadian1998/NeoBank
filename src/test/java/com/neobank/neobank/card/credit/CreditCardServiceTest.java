package com.neobank.neobank.card.credit;

import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.issuing.CardIssuer;
import com.neobank.neobank.card.limit.CardDailySpendService;
import com.neobank.neobank.card.limit.InvalidCardLimitException;
import com.neobank.neobank.card.limit.TestCardLimitProperties;
import com.neobank.neobank.card.limit.dto.CardSpendingLimitsUpdateRequest;
import com.neobank.neobank.card.support.TestCardLimits;
import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.creditaccount.CreditAccountProperties;
import com.neobank.neobank.creditaccount.CreditAccountRepository;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.idempotency.IdempotencyService;
import com.neobank.neobank.idempotency.RequestHasher;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CreditCardServiceTest {

    private static final String EMAIL = "customer@example.com";

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private CreditCardRepository creditCardRepository;

    @Mock
    private CreditAccountRepository creditAccountRepository;

    @Mock
    private IdempotencyService idempotencyService;

    @Mock
    private ReferenceGenerator referenceGenerator;

    @Mock
    private CardIssuer cardIssuer;

    @Mock
    private CardDailySpendService cardDailySpendService;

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

    private CreditCardService creditCardService;

    @BeforeEach
    void setUp() {
        creditCardService = new CreditCardService(
                creditCardRepository,
                creditAccountRepository,
                idempotencyService,
                requestHasher,
                referenceGenerator,
                cardIssuer,
                TestCardLimitProperties.standard(),
                creditAccountProperties,
                cardDailySpendService,
                clock,
                auditLogService
        );
    }

    @Test
    void getCreditCardReturnsBalanceAvailableCreditAndSpentToday() {
        CreditCard creditCard = createCreditCard();
        creditCard.getCreditAccount().getLedgerAccount().debit(new BigDecimal("400.00"));

        given(creditCardRepository.findByCardReferenceAndCreditAccount_Customer_Email(creditCard.getCardReference(), EMAIL))
                .willReturn(Optional.of(creditCard));
        given(cardDailySpendService.getAmountSpent(creditCard, LocalDate.now(clock))).willReturn(new BigDecimal("400.00"));

        CreditCardRetrieveResponse response = creditCardService.getCreditCard(creditCard.getCardReference(), EMAIL);

        assertThat(response.creditLimit()).isEqualByComparingTo("1000.00");
        assertThat(response.balance()).isEqualByComparingTo("400.00");
        assertThat(response.availableCredit()).isEqualByComparingTo("600.00");
        assertThat(response.annualInterestRate()).isEqualByComparingTo("0.2499");
        assertThat(response.nextStatementDate()).isEqualTo(LocalDate.of(2026, 2, 15));
        assertThat(response.currency()).isEqualTo(CurrencyCode.TRY);
        assertThat(response.creditAccountNumber()).isEqualTo("55".repeat(7));
        assertThat(response.spendingLimits().spentToday()).isEqualByComparingTo("400.00");
    }

    @Test
    void updateSpendingLimitsRejectsLimitsAboveTheMaximum() {
        CreditCard creditCard = createCreditCard();

        given(creditCardRepository.findByCardReferenceAndCreditAccount_Customer_Email(creditCard.getCardReference(), EMAIL))
                .willReturn(Optional.of(creditCard));

        CardSpendingLimitsUpdateRequest request = new CardSpendingLimitsUpdateRequest(new BigDecimal("250000.01"), new BigDecimal("300000.00"));

        assertThatThrownBy(() -> creditCardService.updateSpendingLimits(creditCard.getCardReference(), EMAIL, request))
                .isInstanceOf(InvalidCardLimitException.class);

        verify(creditCardRepository, never()).save(any());
    }

    @Test
    void updateSpendingLimitsChangesLimitsWithinTheMaximum() {
        CreditCard creditCard = createCreditCard();

        given(creditCardRepository.findByCardReferenceAndCreditAccount_Customer_Email(creditCard.getCardReference(), EMAIL))
                .willReturn(Optional.of(creditCard));
        given(creditCardRepository.save(creditCard)).willReturn(creditCard);
        given(cardDailySpendService.getAmountSpent(creditCard, LocalDate.now(clock))).willReturn(new BigDecimal("0.00"));

        CardSpendingLimitsUpdateRequest request = new CardSpendingLimitsUpdateRequest(new BigDecimal("100.00"), new BigDecimal("300.00"));

        CreditCardRetrieveResponse response =
                creditCardService.updateSpendingLimits(creditCard.getCardReference(), EMAIL, request);

        assertThat(response.spendingLimits().perTransactionLimit()).isEqualByComparingTo("100.00");
        assertThat(response.spendingLimits().dailyLimit()).isEqualByComparingTo("300.00");
        assertThat(response.spendingLimits().currency()).isEqualTo(CurrencyCode.TRY);
    }

    private CreditCard createCreditCard() {
        CreditAccount creditAccount = CreditAccount.createNew(
                "55".repeat(7),
                "5".repeat(32),
                customer,
                CurrencyCode.TRY,
                new BigDecimal("1000.00"),
                new BigDecimal("0.2499"),
                LocalDate.of(2026, 1, 15)
        );

        YearMonth now = YearMonth.now(clock);

        return CreditCard.createNew(
                "2".repeat(32),
                "5678",
                now.plusYears(5),
                now,
                creditAccount,
                TestCardLimits.generous()
        );
    }
}
