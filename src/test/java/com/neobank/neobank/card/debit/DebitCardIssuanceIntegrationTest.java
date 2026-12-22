package com.neobank.neobank.card.debit;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.debit.dto.DebitCardIssueResponse;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.idempotency.IdempotencyRecord;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.time.YearMonth;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DebitCardIssuanceIntegrationTest extends CardIntegrationTestSupport {

    @Test
    void authenticatedCustomerCanIssueDebitCardForOwnedCurrentAccount() throws Exception {
        String idempotencyKey = "11111111111111111111111111111111";

        MvcResult mvcResult = mockMvc.perform(post("/api/accounts/{accountNumber}/debit-cards", account.getAccountNumber())
                        .header("Idempotency-Key", idempotencyKey)
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.cardReference").isNotEmpty())
                .andExpect(jsonPath("$.expirationYearMonth").isNotEmpty())
                .andExpect(jsonPath("$.fundingAccountNumber").isNotEmpty())
                .andExpect(jsonPath("$.lastFourDigits").isNotEmpty())
                .andExpect(jsonPath("$.id").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.version").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.customer").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.fundingAccount").doesNotHaveJsonPath())
                .andReturn();

        DebitCardIssueResponse response = objectMapper.readValue(mvcResult.getResponse().getContentAsString(), DebitCardIssueResponse.class);

        assertThat(debitCardRepository.count())
                .isOne();

        assertThat(idempotencyRecordRepository.count())
                .isOne();

        transactionTemplate.executeWithoutResult(status -> {
            DebitCard debitCard = debitCardRepository.findByCardReference(response.cardReference())
                    .orElseThrow();

            IdempotencyRecord idempotencyRecord =
                    idempotencyRecordRepository.findByIdempotencyKeyAndCustomer_Email(idempotencyKey, customer.getEmail())
                            .orElseThrow();

            assertThat(response.lastFourDigits())
                    .isEqualTo(debitCard.getLastFourDigits());

            assertThat(response.fundingAccountNumber())
                    .isEqualTo(debitCard.getFundingAccount().getAccountNumber());

            assertThat(response.expirationYearMonth())
                    .isEqualTo(debitCard.getExpirationYearMonth());

            assertThat(response.cardReference())
                    .isEqualTo(debitCard.getCardReference());

            assertThat(debitCard.getStatus())
                    .isSameAs(CardStatus.INACTIVE);

            assertThat(debitCard.getFundingAccount().getId())
                    .isEqualTo(account.getId());

            assertThat(debitCard.getCardReference())
                    .matches("[0-9a-f]{32}");

            assertThat(debitCard.getLastFourDigits())
                    .matches("\\d{4}");

            assertThat(debitCard.getId())
                    .isNotNull();

            assertThat(debitCard.getCreatedAt())
                    .isNotNull();

            assertThat(debitCard.getUpdatedAt())
                    .isNotNull();

            assertThat(debitCard.getExpirationYearMonth())
                    .isEqualTo(YearMonth.now(clock).plusYears(5));

            assertThat(idempotencyRecord.getResultReference())
                    .isEqualTo(debitCard.getCardReference());

            assertThat(idempotencyRecord.getCustomer().getId())
                    .isEqualTo(customer.getId());

            assertThat(idempotencyRecord.getIdempotencyKey())
                    .isEqualTo(idempotencyKey);

            assertThat(idempotencyRecord.getRequestHash())
                    .matches("[a-f0-9]{64}");

            assertThat(idempotencyRecord.getId())
                    .isNotNull();

            assertThat(idempotencyRecord.getCreatedAt())
                    .isNotNull();

            assertThat(idempotencyRecord.getUpdatedAt())
                    .isNotNull();
        });
    }

    @Test
    void savingsAccountCannotFundADebitCard() throws Exception {
        Account savingsAccount = accountRepository.save(
                Account.createNew("12345678998746", "2".repeat(32), "savings", AccountType.SAVINGS, customer, CurrencyCode.TRY)
        );

        mockMvc.perform(post("/api/accounts/{accountNumber}/debit-cards", savingsAccount.getAccountNumber())
                        .header("Idempotency-Key", "11111111111111111111111111111111")
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Invalid funding account"))
                .andExpect(jsonPath("$.detail").value("Debit cards can only be funded by a current account"));

        assertThat(debitCardRepository.count()).isZero();
        assertThat(idempotencyRecordRepository.count()).isZero();
    }

    @Test
    void customerCannotIssueDebitCardForAnotherCustomersAccount() throws Exception {
        String idempotencyKey = "11111111111111111111111111111111";

        Customer secondCustomer = customerRepository.save(
                Customer.createNew(
                        "customer2@example.com",
                        "{bcrypt}password",
                        "Lovelace Ada"
                )
        );

        mockMvc.perform(post("/api/accounts/{accountNumber}/debit-cards", account.getAccountNumber())
                        .header("Idempotency-Key", idempotencyKey)
                        .with(user(secondCustomer.getEmail())).with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Account not found"))
                .andExpect(jsonPath("$.detail").value("Account not found"))
                .andExpect(jsonPath("$.instance").value("/api/accounts/%s/debit-cards".formatted(account.getAccountNumber())))
                .andExpect(jsonPath("$.status").value(404));

        assertThat(debitCardRepository.count())
                .isZero();

        assertThat(customerRepository.count())
                .isEqualTo(2);

        assertThat(idempotencyRecordRepository.count())
                .isZero();
    }

    @Test
    void repeatingDebitCardIssuanceWithSameKeyReturnsSameCardExactlyOnce() throws Exception {
        String idempotencyKey = "11111111111111111111111111111111";

        MvcResult firstMvcResult = mockMvc.perform(post("/api/accounts/{accountNumber}/debit-cards", account.getAccountNumber())
                        .header("Idempotency-Key", idempotencyKey)
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.cardReference").isNotEmpty())
                .andExpect(jsonPath("$.expirationYearMonth").isNotEmpty())
                .andExpect(jsonPath("$.fundingAccountNumber").isNotEmpty())
                .andExpect(jsonPath("$.lastFourDigits").isNotEmpty())
                .andExpect(jsonPath("$.id").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.version").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.customer").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.fundingAccount").doesNotHaveJsonPath())
                .andReturn();

        DebitCardIssueResponse firstResponse =
                objectMapper.readValue(firstMvcResult.getResponse().getContentAsString(), DebitCardIssueResponse.class);

        assertThat(debitCardRepository.count())
                .isOne();

        assertThat(idempotencyRecordRepository.count())
                .isOne();

        MvcResult secondMvcResult = mockMvc.perform(post("/api/accounts/{accountNumber}/debit-cards", account.getAccountNumber())
                        .header("Idempotency-Key", idempotencyKey)
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.cardReference").isNotEmpty())
                .andExpect(jsonPath("$.expirationYearMonth").isNotEmpty())
                .andExpect(jsonPath("$.fundingAccountNumber").isNotEmpty())
                .andExpect(jsonPath("$.lastFourDigits").isNotEmpty())
                .andExpect(jsonPath("$.id").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.version").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.customer").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.fundingAccount").doesNotHaveJsonPath())
                .andReturn();

        DebitCardIssueResponse secondResponse =
                objectMapper.readValue(secondMvcResult.getResponse().getContentAsString(), DebitCardIssueResponse.class);

        assertThat(debitCardRepository.count())
                .isOne();

        assertThat(idempotencyRecordRepository.count())
                .isOne();

        assertThat(firstResponse)
                .isEqualTo(secondResponse);
    }

    @Test
    void reusingIdempotencyKeyForDifferentAccountReturnsConflict() throws Exception {
        String idempotencyKey = "11111111111111111111111111111111";

        MvcResult result = mockMvc.perform(post("/api/accounts/{accountNumber}/debit-cards", account.getAccountNumber())
                        .header("Idempotency-Key", idempotencyKey)
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();

        Account secondAccount = accountRepository.save(
                Account.createNew(
                        "98765432101234",
                        "2".repeat(32),
                        "test2",
                        AccountType.CURRENT,
                        customer,
                        CurrencyCode.USD
                )
        );

        mockMvc.perform(post("/api/accounts/{accountNumber}/debit-cards", secondAccount.getAccountNumber())
                        .header("Idempotency-Key", idempotencyKey)
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("request hash mismatch"))
                .andExpect(jsonPath("$.title").value("Idempotency Conflict"))
                .andExpect(jsonPath("$.instance").value("/api/accounts/%s/debit-cards".formatted(secondAccount.getAccountNumber())))
                .andExpect(jsonPath("$.status").value(409));

        DebitCardIssueResponse response =
                objectMapper.readValue(result.getResponse().getContentAsString(), DebitCardIssueResponse.class);

        assertThat(debitCardRepository.count())
                .isOne();

        assertThat(idempotencyRecordRepository.count())
                .isOne();

        transactionTemplate.executeWithoutResult(status -> {
            DebitCard debitCard = debitCardRepository.findByCardReference(response.cardReference())
                    .orElseThrow();

            IdempotencyRecord idempotencyRecord =
                    idempotencyRecordRepository.findByIdempotencyKeyAndCustomer_Email(idempotencyKey, customer.getEmail())
                            .orElseThrow();

            assertThat(debitCard.getFundingAccount().getAccountNumber())
                    .isEqualTo(account.getAccountNumber());

            assertThat(idempotencyRecord.getResultReference())
                    .isEqualTo(debitCard.getCardReference());
        });
    }
}
