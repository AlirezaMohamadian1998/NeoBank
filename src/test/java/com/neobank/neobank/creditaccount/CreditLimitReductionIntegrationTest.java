package com.neobank.neobank.creditaccount;

import com.neobank.neobank.audit.AuditEvent;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.creditaccount.dto.CreditLimitIncreaseRequest;
import com.neobank.neobank.creditaccount.dto.CreditLimitReductionRequest;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CreditLimitReductionIntegrationTest extends CardIntegrationTestSupport {

    private String cardReference;

    private String accountNumber;

    @BeforeEach
    void issueCard() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard(CurrencyCode.TRY, "1".repeat(32));
        cardReference = issued.cardReference();
        accountNumber = issued.creditAccountNumber();
    }

    @Test
    void loweringSetsTheNewLimitAtOnceAndIsAudited() throws Exception {
        purchase(cardReference, account.getAccountNumber(), "1000.00", CurrencyCode.TRY, "2".repeat(32))
                .andExpect(status().isCreated());

        lower("50000.00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountNumber").value(accountNumber))
                .andExpect(jsonPath("$.creditLimit").value(50000.00))
                .andExpect(jsonPath("$.availableCredit").value(49000.00));

        mockMvc.perform(get("/api/credit-accounts/{accountNumber}", accountNumber).with(user(customer.getEmail())))
                .andExpect(jsonPath("$.creditLimit").value(50000.00));
        AuditEvent event = auditEventRepository.findAll(Sort.by("id")).getLast();
        assertThat(event.getEventType()).isEqualTo(AuditEventType.CREDIT_LIMIT_CHANGED);
        assertThat(event.getTargetType()).isEqualTo(AuditTargetType.CREDIT_ACCOUNT);
        assertThat(event.getTargetReference()).isEqualTo(accountNumber);
        assertThat(objectMapper.readTree(event.getDetails())).isEqualTo(objectMapper.readTree("{\"from\": 150000.00, \"to\": 50000.00}"));
    }

    @Test
    void theLimitCanBeLoweredExactlyToWhatIsOnHoldButNotBelow() throws Exception {
        purchase(cardReference, account.getAccountNumber(), "1000.00", CurrencyCode.TRY, "2".repeat(32))
                .andExpect(status().isCreated());

        lower("999.99")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Credit limit below used credit"))
                .andExpect(jsonPath("$.detail").value("The credit limit can't be below the 1000.00 owed and on hold"));
        lower("1000.00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableCredit").value(0.00));
    }

    @ParameterizedTest
    @ValueSource(strings = {"150000.00", "200000.00"})
    void aLimitNotBelowTheCurrentOneIsRejected(String creditLimit) throws Exception {
        lower(creditLimit)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid credit limit reduction"))
                .andExpect(jsonPath("$.detail").value("The credit limit must be below the current limit of 150000.00"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.00", "-1.00", "100.001"})
    void anInvalidLimitIsRejected(String creditLimit) throws Exception {
        lower(creditLimit)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.creditLimit").exists());
    }

    @Test
    void aMissingLimitIsRejected() throws Exception {
        lower(null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.creditLimit").value("Credit limit cannot be null"));
    }

    @Test
    void aPendingIncreaseStaysPending() throws Exception {
        String increase = objectMapper.readTree(mockMvc.perform(post("/api/credit-accounts/{accountNumber}/credit-limit-increases", accountNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreditLimitIncreaseRequest(new BigDecimal("200000.00"))))
                        .header("Idempotency-Key", "3".repeat(32))
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("applicationReference").asString();

        lower("50000.00")
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/applications/{reference}", increase).with(user(customer.getEmail())))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void aClosedCreditAccountsLimitCannotBeLowered() throws Exception {
        transactionTemplate.executeWithoutResult(status ->
                creditAccountRepository.findByAccountNumberAndCustomer_Email(accountNumber, customer.getEmail()).orElseThrow()
                        .close(accountRepository.findByAccountNumber(account.getAccountNumber()).orElseThrow(), Instant.now(clock)));

        lower("50000.00")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Credit account closed"));
    }

    @Test
    void anotherCustomersCreditAccountIsNotFound() throws Exception {
        mockMvc.perform(put("/api/credit-accounts/{accountNumber}/credit-limit", accountNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreditLimitReductionRequest(new BigDecimal("50000.00"))))
                        .with(user("other@example.com")).with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Credit account not found"));
    }

    @Test
    void aPaymentAndALoweringAtTheSameTimeNeverLeaveMoreUsedThanTheLimit() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            List<Future<ResultActions>> results = List.of(
                    executor.submit(() -> {
                        start.await();
                        return purchase(cardReference, account.getAccountNumber(), "100000.00", CurrencyCode.TRY, "2".repeat(32));
                    }),
                    executor.submit(() -> {
                        start.await();
                        return lower("50000.00");
                    })
            );

            start.countDown();

            int succeeded = 0;

            for(Future<ResultActions> result : results) {
                int status = result.get(30, TimeUnit.SECONDS).andReturn().getResponse().getStatus();
                assertThat(status).isIn(200, 201, 409);
                succeeded += status == 409 ? 0 : 1;
            }

            assertThat(succeeded).isOne();
        } finally {
            executor.shutdownNow();
        }

        LedgerAccount ledger = transactionTemplate.execute(status ->
                creditAccountRepository.findByAccountNumberAndCustomer_Email(accountNumber, customer.getEmail()).orElseThrow().getLedgerAccount());
        assertThat(ledger.getBalance().add(ledger.getHeldAmount())).isLessThanOrEqualTo(ledger.getMaxBalance());
    }

    private ResultActions lower(String creditLimit) throws Exception {
        return mockMvc.perform(put("/api/credit-accounts/{accountNumber}/credit-limit", accountNumber)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(
                        new CreditLimitReductionRequest(creditLimit == null ? null : new BigDecimal(creditLimit))))
                .with(user(customer.getEmail())).with(csrf()));
    }
}
