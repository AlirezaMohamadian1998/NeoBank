package com.neobank.neobank.loan;

import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.shared.PostgresTestContainerConfiguration;
import com.neobank.neobank.transaction.TransactionIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("integration")
@Import(PostgresTestContainerConfiguration.class)
class LoanPersistenceIntegrationTest extends TransactionIntegrationTestSupport {

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void loanIsPersistedWithItsLedgerAndRepaymentSchedule() {
        Loan saved = loanRepository.save(Loan.createNew(
                "a".repeat(32),
                "b".repeat(32),
                customer,
                account,
                account,
                new BigDecimal("10000.00"),
                new BigDecimal("0.12"),
                12,
                LocalDate.of(2026, 1, 15)
        ));

        transactionTemplate.executeWithoutResult(status -> {
            Loan reloaded = loanRepository.findById(saved.getId()).orElseThrow();

            assertThat(reloaded.getLoanReference()).isEqualTo("a".repeat(32));
            assertThat(reloaded.getCustomer().getId()).isEqualTo(customer.getId());
            assertThat(reloaded.getDisbursementAccount().getId()).isEqualTo(account.getId());
            assertThat(reloaded.getRepaymentAccount().getId()).isEqualTo(account.getId());
            assertThat(reloaded.getPrincipal()).isEqualTo(new BigDecimal("10000.00"));
            assertThat(reloaded.getAnnualInterestRate()).isEqualTo(new BigDecimal("0.1200"));
            assertThat(reloaded.getTermMonths()).isEqualTo(12);
            assertThat(reloaded.getLedgerAccount().getType()).isEqualTo(LedgerAccountType.ASSET);
            assertThat(reloaded.getLedgerAccount().getCurrency()).isEqualTo(account.getCurrency());

            assertThat(reloaded.getInstallments()).hasSize(12);
            assertThat(reloaded.getInstallments())
                    .extracting(LoanInstallment::getInstallmentNumber)
                    .isSorted();
            assertThat(reloaded.getInstallments().getFirst().getDueDate()).isEqualTo(LocalDate.of(2026, 2, 15));
            assertThat(reloaded.getInstallments().getFirst().getInterestAmount()).isEqualTo(new BigDecimal("100.00"));
            assertThat(reloaded.getInstallments().getFirst().getPrincipalAmount()).isEqualTo(new BigDecimal("788.49"));
        });
    }
}
