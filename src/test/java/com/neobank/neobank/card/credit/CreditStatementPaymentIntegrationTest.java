package com.neobank.neobank.card.credit;

import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.creditaccount.CreditStatementJob;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class CreditStatementPaymentIntegrationTest extends CardIntegrationTestSupport {

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private CreditStatementJob creditStatementJob;

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void aStatementShowsWhatWasPaidTowardItAndItsOutcomeOnceItsDue() throws Exception {
        at("2026-01-15T10:00:00Z");
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard(CurrencyCode.TRY, "1".repeat(32));
        at("2026-01-20T10:00:00Z");
        transactionReferenceOf(purchase(issued.cardReference(), account.getAccountNumber(), "2000.00", CurrencyCode.TRY, "2".repeat(32)));
        at("2026-02-15T00:15:00Z");
        creditStatementJob.generateDueStatementsAndChargeLateFees();
        at("2026-02-20T10:00:00Z");
        repay(issued.creditAccountNumber(), "800.00", null, "3".repeat(32)).andExpect(status().isCreated());

        at("2026-03-12T10:00:00Z");
        statements(issued.cardReference())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].dueDate").value("2026-03-12"))
                .andExpect(jsonPath("$.content[0].paymentsTowardStatement").value(800.00))
                .andExpect(jsonPath("$.content[0].paymentOutcome").value("OPEN"));

        at("2026-03-13T10:00:00Z");
        statements(issued.cardReference())
                .andExpect(jsonPath("$.content[0].paymentsTowardStatement").value(800.00))
                .andExpect(jsonPath("$.content[0].paymentOutcome").value("PARTIALLY_PAID"));
    }

    private ResultActions statements(String cardReference) throws Exception {
        return mockMvc.perform(get("/api/credit-cards/{cardReference}/statements", cardReference).with(user(customer.getEmail())));
    }

    private void at(String instant) {
        mutableClock.setInstant(Instant.parse(instant));
    }
}
