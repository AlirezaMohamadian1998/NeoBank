package com.neobank.neobank.card.debit;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.debit.dto.DebitCardRetrieveResponse;
import com.neobank.neobank.card.limit.dto.CardSpendingLimitsResponse;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.card.support.TestCardLimits;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.assertj.core.api.recursive.comparison.RecursiveComparisonConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DebitCardQueryIntegrationTest extends CardIntegrationTestSupport {

    private static final RecursiveComparisonConfiguration BIG_DECIMAL_BY_VALUE = RecursiveComparisonConfiguration.builder()
            .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
            .build();

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private DebitCard debitCard;

    @BeforeEach
    void setup() {
        debitCard = DebitCard.createNew(
                "2".repeat(32),
                "1234",
                YearMonth.now(clock).plusYears(5),
                YearMonth.now(clock),
                account,
                TestCardLimits.generous()
        );

        debitCard.activateCard(YearMonth.now(clock));

        debitCard = debitCardRepository.save(debitCard);
    }

    @Test
    void customerCanRetrieveOwnedDebitCard() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/debit-cards/{cardReference}", debitCard.getCardReference())
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.cardReference").isNotEmpty())
                .andExpect(jsonPath("$.lastFourDigits").isNotEmpty())
                .andExpect(jsonPath("$.status").isNotEmpty())
                .andExpect(jsonPath("$.expirationYearMonth").isNotEmpty())
                .andExpect(jsonPath("$.fundingAccountNumber").isNotEmpty())
                .andExpect(jsonPath("$.id").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.fundingAccount").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.customer").doesNotHaveJsonPath())
                .andReturn();

        DebitCardRetrieveResponse response =
                objectMapper.readValue(result.getResponse().getContentAsString(), DebitCardRetrieveResponse.class);

        assertThat(response.cardReference())
                .isEqualTo(debitCard.getCardReference());

        assertThat(response.lastFourDigits())
                .isEqualTo(debitCard.getLastFourDigits());

        assertThat(response.status())
                .isSameAs(debitCard.getStatus());

        assertThat(response.status())
                .isSameAs(CardStatus.ACTIVE);

        assertThat(response.expirationYearMonth())
                .isEqualTo(debitCard.getExpirationYearMonth());

        assertThat(response.fundingAccountNumber())
                .isEqualTo(debitCard.getFundingAccount().getAccountNumber());
    }

    @Test
    void customerCannotRetrieveAnotherCustomersDebitCard() throws Exception {
        Customer secondCustomer = customerRepository.save(
                Customer.createNew(
                        "example@customer.com",
                        "{bcrypt}password-hash",
                        "Lovelace Ada"
                )
        );

        mockMvc.perform(get("/api/debit-cards/{cardReference}", debitCard.getCardReference())
                        .with(user(secondCustomer.getEmail())))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Debit card not found"))
                .andExpect(jsonPath("$.detail").value("Debit card not found"))
                .andExpect(jsonPath("$.instance").value("/api/debit-cards/%s".formatted(debitCard.getCardReference())))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void customerCanRetrieveOnlyOwnedCardsWithStablePagination() throws Exception {
        Account secondAccount = accountRepository.save(
                Account.createNew(
                        "98765432109876",
                        "3".repeat(32),
                        "Test 2",
                        AccountType.CURRENT,
                        customer,
                        CurrencyCode.USD
                )
        );

        DebitCard secondDebitCard = debitCardRepository.save(
                DebitCard.createNew(
                        "4".repeat(32),
                        "4321",
                        YearMonth.now(clock).plusYears(4),
                        YearMonth.now(clock),
                        secondAccount,
                        TestCardLimits.generous()
                )
        );

        Customer secondCustomer = customerRepository.save(
                Customer.createNew(
                        "example@customer.com",
                        "{bcrypt}password-hash",
                        "Lovelace Ada"
                )
        );

        Account secondCustomerAccount = accountRepository.save(
                Account.createNew(
                        "14725836906542",
                        "5".repeat(32),
                        "Customer 2",
                        AccountType.CURRENT,
                        secondCustomer,
                        CurrencyCode.EUR
                )
        );

        DebitCard secondCustomerDebitCard = debitCardRepository.save(
                DebitCard.createNew(
                        "6".repeat(32),
                        "9874",
                        YearMonth.of(2033, 5),
                        YearMonth.now(clock),
                        secondCustomerAccount,
                        TestCardLimits.generous()

                )
        );

        Timestamp sharedTimestamp = Timestamp.from(Instant.parse("2026-09-25T12:00:00Z"));

        int updatedCards = jdbcTemplate.update(
                "UPDATE cards SET created_at = ? WHERE id IN (?, ?)",
                sharedTimestamp,
                debitCard.getId(),
                secondDebitCard.getId()
        );

        assertThat(updatedCards)
                .isEqualTo(2);

        MvcResult firstResult = mockMvc.perform(get("/api/debit-cards")
                        .param("page", "0")
                        .param("size", "1")
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.content[*].id").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.content[*].fundingAccount").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.content[*].customer").doesNotHaveJsonPath())
                .andReturn();

        JsonNode firstRoot = objectMapper.readTree(firstResult.getResponse().getContentAsString());

        List<DebitCardRetrieveResponse> firstPage =
                objectMapper.readerForListOf(DebitCardRetrieveResponse.class)
                        .readValue(firstRoot.get("content"));

        assertThat(firstPage)
                .usingRecursiveFieldByFieldElementComparator(BIG_DECIMAL_BY_VALUE)
                .containsExactly(new DebitCardRetrieveResponse(
                        secondDebitCard.getCardReference(),
                        secondDebitCard.getLastFourDigits(),
                        secondDebitCard.getStatus(),
                        secondDebitCard.getExpirationYearMonth(),
                        secondDebitCard.getFundingAccount().getAccountNumber(),
                        generousLimitsResponse(secondDebitCard.getFundingAccount().getCurrency())
                ));

        assertThat(firstRoot.get("page").get("number").asInt())
                .isEqualTo(0);

        assertThat(firstRoot.get("page").get("size").asInt())
                .isEqualTo(1);

        assertThat(firstRoot.get("page").get("totalElements").asInt())
                .isEqualTo(2);

        assertThat(firstRoot.get("page").get("totalPages").asInt())
                .isEqualTo(2);

        MvcResult secondResult = mockMvc.perform(get("/api/debit-cards")
                        .param("page", "1")
                        .param("size", "1")
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();

        JsonNode secondRoot = objectMapper.readTree(secondResult.getResponse().getContentAsString());

        List<DebitCardRetrieveResponse> secondPage =
                objectMapper.readerForListOf(DebitCardRetrieveResponse.class)
                        .readValue(secondRoot.get("content"));

        assertThat(secondPage)
                .usingRecursiveFieldByFieldElementComparator(BIG_DECIMAL_BY_VALUE)
                .containsExactly(new DebitCardRetrieveResponse(
                        debitCard.getCardReference(),
                        debitCard.getLastFourDigits(),
                        debitCard.getStatus(),
                        debitCard.getExpirationYearMonth(),
                        debitCard.getFundingAccount().getAccountNumber(),
                        generousLimitsResponse(debitCard.getFundingAccount().getCurrency())
                ));

        assertThat(secondRoot.get("page").get("number").asInt())
                .isEqualTo(1);

        assertThat(secondRoot.get("page").get("size").asInt())
                .isEqualTo(1);

        assertThat(secondRoot.get("page").get("totalElements").asInt())
                .isEqualTo(2);

        assertThat(secondRoot.get("page").get("totalPages").asInt())
                .isEqualTo(2);

        assertThat(firstPage.getFirst().cardReference())
                .isNotEqualTo(secondPage.getFirst().cardReference());

        assertThat(List.of(
                        firstPage.getFirst().cardReference(),
                        secondPage.getFirst().cardReference()
                )
        ).doesNotContain(secondCustomerDebitCard.getCardReference());

        assertThat(debitCardRepository.count())
                .isEqualTo(3);
    }

    @Test
    void listCanBeFilteredByOneOrSeveralStatusesAndPaged() throws Exception {
        DebitCard inactive = debitCardRepository.save(newDebitCard("7".repeat(32), account));

        DebitCard frozen = newDebitCard("8".repeat(32), account);
        frozen.activateCard(YearMonth.now(clock));
        frozen.freezeCard(YearMonth.now(clock));
        frozen = debitCardRepository.save(frozen);

        DebitCard closed = newDebitCard("9".repeat(32), account);
        closed.closeCard();
        debitCardRepository.save(closed);

        Customer otherCustomer = customerRepository.save(
                Customer.createNew("example@customer.com", "{bcrypt}password-hash", "Lovelace Ada")
        );
        Account otherAccount = accountRepository.save(
                Account.createNew("14725836906542", "5".repeat(32), "Customer 2", AccountType.CURRENT, otherCustomer, CurrencyCode.EUR)
        );
        DebitCard otherCustomersCard = newDebitCard("6".repeat(32), otherAccount);
        otherCustomersCard.activateCard(YearMonth.now(clock));
        otherCustomersCard.freezeCard(YearMonth.now(clock));
        debitCardRepository.save(otherCustomersCard);

        mockMvc.perform(get("/api/debit-cards")
                        .param("status", "ACTIVE")
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].cardReference").value(debitCard.getCardReference()));

        mockMvc.perform(get("/api/debit-cards")
                        .param("status", "FROZEN", "INACTIVE")
                        .param("page", "0")
                        .param("size", "1")
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.page.totalPages").value(2))
                .andExpect(jsonPath("$.content[0].cardReference").value(frozen.getCardReference()));

        mockMvc.perform(get("/api/debit-cards")
                        .param("status", "FROZEN", "INACTIVE")
                        .param("page", "1")
                        .param("size", "1")
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].cardReference").value(inactive.getCardReference()));

        mockMvc.perform(get("/api/debit-cards")
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(4));
    }

    @Test
    void unknownStatusFilterIsRejected() throws Exception {
        mockMvc.perform(get("/api/debit-cards")
                        .param("status", "LOST")
                        .with(user(customer.getEmail())))
                .andExpect(status().isBadRequest());
    }

    @Test
    void customerWithNoDebitCardsReceivesEmptyPage() throws Exception {
        Customer secondCustomer = customerRepository.save(
                Customer.createNew(
                        "example@customer.com",
                        "{bcrypt}password-hash",
                        "Lovelace Ada"
                )
        );

        MvcResult result = mockMvc.perform(get("/api/debit-cards")
                        .param("page", "0")
                        .param("size", "10")
                        .with(user(secondCustomer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.content").isArray())
                .andReturn();

        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());

        List<DebitCardRetrieveResponse> response =
                objectMapper.readerForListOf(DebitCardRetrieveResponse.class)
                        .readValue(root.get("content"));

        assertThat(response)
                .isEmpty();

        assertThat(debitCardRepository.count())
                .isOne();

        assertThat(root.get("page").get("totalElements").asInt())
                .isEqualTo(0);

        assertThat(root.get("page").get("totalPages").asInt())
                .isEqualTo(0);

    }

    private static CardSpendingLimitsResponse generousLimitsResponse(CurrencyCode currency) {
        return new CardSpendingLimitsResponse(
                new BigDecimal("1000000.00"),
                new BigDecimal("5000000.00"),
                new BigDecimal("0.00"),
                currency
        );
    }

    private DebitCard newDebitCard(String cardReference, Account fundingAccount) {
        return DebitCard.createNew(
                cardReference,
                cardReference.substring(0, 4),
                YearMonth.now(clock).plusYears(5),
                YearMonth.now(clock),
                fundingAccount,
                TestCardLimits.generous()
        );
    }
}
