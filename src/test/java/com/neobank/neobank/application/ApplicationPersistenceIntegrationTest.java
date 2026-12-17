package com.neobank.neobank.application;

import com.neobank.neobank.admin.Admin;
import com.neobank.neobank.admin.AdminRepository;
import com.neobank.neobank.card.credit.CreditCard;
import com.neobank.neobank.card.support.TestCardLimits;
import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.shared.TestContainerConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionIntegrationTestSupport;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("integration")
@Import(TestContainerConfiguration.class)
class ApplicationPersistenceIntegrationTest extends TransactionIntegrationTestSupport {

    private static final Instant SUBMITTED_AT = Instant.parse("2026-03-01T10:00:00Z");
    private static final Instant DECIDED_AT = Instant.parse("2026-03-02T09:00:00Z");
    private static final Duration VALIDITY = Duration.ofDays(30);

    @Autowired
    private AdminRepository adminRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void anApprovedLoanApplicationIsPersistedWithItsLoan() {
        Admin admin = adminRepository.findByEmail("admin@neobank.test").orElseThrow();
        Loan loan = loanRepository.save(Loan.createNew(
                "a".repeat(32), "b".repeat(32), customer, account, account,
                new BigDecimal("10000.00"), new BigDecimal("0.0999"), 12, LocalDate.of(2026, 3, 2)
        ));
        LoanApplication application = LoanApplication.createNew(
                "c".repeat(32), customer, account, account, new BigDecimal("10000"), 12, new BigDecimal("0.0999"), SUBMITTED_AT, VALIDITY
        );
        application.approve(admin, loan, DECIDED_AT);
        Long id = applicationRepository.save(application).getId();

        transactionTemplate.executeWithoutResult(status -> {
            LoanApplication reloaded = (LoanApplication) applicationRepository.findById(id).orElseThrow();

            assertThat(reloaded.getApplicationReference()).isEqualTo("c".repeat(32));
            assertThat(reloaded.getCustomer().getId()).isEqualTo(customer.getId());
            assertThat(reloaded.getStatus(DECIDED_AT)).isEqualTo(ApplicationStatus.APPROVED);
            assertThat(reloaded.getSubmittedAt()).isEqualTo(SUBMITTED_AT);
            assertThat(reloaded.getExpiresAt()).isEqualTo(SUBMITTED_AT.plus(VALIDITY));
            assertThat(reloaded.getDecidedAt()).isEqualTo(DECIDED_AT);
            assertThat(reloaded.getDecidedBy().getId()).isEqualTo(admin.getId());
            assertThat(reloaded.getPrincipal()).isEqualTo(new BigDecimal("10000.00"));
            assertThat(reloaded.getTermMonths()).isEqualTo(12);
            assertThat(reloaded.getAnnualInterestRate()).isEqualTo(new BigDecimal("0.0999"));
            assertThat(reloaded.getDisbursementAccount().getId()).isEqualTo(account.getId());
            assertThat(reloaded.getRepaymentAccount().getId()).isEqualTo(account.getId());
            assertThat(reloaded.getLoan().getId()).isEqualTo(loan.getId());
        });
    }

    @Test
    void anAutomaticallyDeclinedCreditCardApplicationKeepsItsReason() {
        Admin admin = adminRepository.findByEmail("admin@neobank.test").orElseThrow();
        CreditCardApplication application = CreditCardApplication.createNew(
                "d".repeat(32), customer, CurrencyCode.TRY, new BigDecimal("0.4999"), SUBMITTED_AT, VALIDITY
        );
        application.decline(admin, "Your account has been closed.", true, DECIDED_AT);
        Long id = applicationRepository.save(application).getId();

        transactionTemplate.executeWithoutResult(status -> {
            CreditCardApplication reloaded = (CreditCardApplication) applicationRepository.findById(id).orElseThrow();

            assertThat(reloaded.getStatus(DECIDED_AT)).isEqualTo(ApplicationStatus.DECLINED);
            assertThat(reloaded.getDeclineReason()).isEqualTo("Your account has been closed.");
            assertThat(reloaded.isDeclinedAutomatically()).isTrue();
            assertThat(reloaded.getCurrency()).isEqualTo(CurrencyCode.TRY);
            assertThat(reloaded.getAnnualInterestRate()).isEqualTo(new BigDecimal("0.4999"));
            assertThat(reloaded.getCreditCard()).isNull();
        });
    }

    @Test
    void anApprovedCreditCardApplicationIsPersistedWithItsCard() {
        Admin admin = adminRepository.findByEmail("admin@neobank.test").orElseThrow();
        CreditCard creditCard = cardRepository.save(CreditCard.createNew(
                "e".repeat(32), "5678", YearMonth.of(2031, 3), YearMonth.of(2026, 3), creditAccount(), TestCardLimits.generous()
        ));
        CreditCardApplication application = CreditCardApplication.createNew(
                "f".repeat(32), customer, CurrencyCode.TRY, new BigDecimal("0.4999"), SUBMITTED_AT, VALIDITY
        );
        application.approve(admin, creditCard, DECIDED_AT);
        Long id = applicationRepository.save(application).getId();

        transactionTemplate.executeWithoutResult(status -> {
            CreditCardApplication reloaded = (CreditCardApplication) applicationRepository.findById(id).orElseThrow();

            assertThat(reloaded.getCreditCard().getId()).isEqualTo(creditCard.getId());
        });
    }

    @Test
    void aPendingCreditLimitIncreaseIsPersistedWithItsCreditAccount() {
        CreditAccount creditAccount = creditAccount();
        Long id = applicationRepository.save(CreditLimitIncrease.createNew(
                "1".repeat(32), creditAccount, new BigDecimal("8000"), SUBMITTED_AT, VALIDITY
        )).getId();

        transactionTemplate.executeWithoutResult(status -> {
            CreditLimitIncrease reloaded = (CreditLimitIncrease) applicationRepository.findById(id).orElseThrow();

            assertThat(reloaded.getStatus(SUBMITTED_AT)).isEqualTo(ApplicationStatus.PENDING);
            assertThat(reloaded.getCustomer().getId()).isEqualTo(customer.getId());
            assertThat(reloaded.getCreditAccount().getId()).isEqualTo(creditAccount.getId());
            assertThat(reloaded.getRequestedCreditLimit()).isEqualTo(new BigDecimal("8000.00"));
            assertThat(reloaded.getApprovedCreditLimit()).isNull();
            assertThat(reloaded.getDecidedAt()).isNull();
            assertThat(reloaded.getDecidedBy()).isNull();
        });
    }

    @Test
    void theQueryRulesAgreeWithTheStatusAtTheExpiryTime() {
        CreditCardApplication application = applicationRepository.save(CreditCardApplication.createNew(
                "3".repeat(32), customer, CurrencyCode.TRY, new BigDecimal("0.4999"), SUBMITTED_AT, VALIDITY
        ));
        Instant expiresAt = application.getExpiresAt();

        assertThat(referencesMatching(ApplicationRepository.IS_PENDING, expiresAt.minusNanos(1000))).containsExactly("3".repeat(32));
        assertThat(referencesMatching(ApplicationRepository.IS_EXPIRED, expiresAt.minusNanos(1000))).isEmpty();
        assertThat(referencesMatching(ApplicationRepository.IS_PENDING, expiresAt)).isEmpty();
        assertThat(referencesMatching(ApplicationRepository.IS_EXPIRED, expiresAt)).containsExactly("3".repeat(32));
    }

    private List<String> referencesMatching(String rule, Instant now) {
        return entityManager
                .createQuery("SELECT application.applicationReference FROM Application application WHERE " + rule, String.class)
                .setParameter("now", now)
                .getResultList();
    }

    private CreditAccount creditAccount() {
        return creditAccountRepository.save(CreditAccount.createNew(
                "23456789012345", "2".repeat(32), customer, CurrencyCode.TRY,
                new BigDecimal("150000.00"), new BigDecimal("0.4999"), LocalDate.of(2026, 1, 15)
        ));
    }
}
