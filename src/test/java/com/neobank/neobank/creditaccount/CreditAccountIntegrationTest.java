package com.neobank.neobank.creditaccount;

import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.creditaccount.statement.CreditStatementService;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CreditAccountIntegrationTest extends CardIntegrationTestSupport {

    @Autowired
    private CreditStatementService creditStatementService;

    @Test
    void aCustomerGetsTheirCreditAccountWithItsFiguresAndCards() throws Exception {
        CreditCardRetrieveResponse original = issueAndActivateCreditCard(CurrencyCode.TRY, "1".repeat(32));
        String authorizationReference = authorizationOf(
                purchase(original.cardReference(), account.getAccountNumber(), "1000.00", CurrencyCode.TRY, "2".repeat(32))
        ).authorizationReference();
        capture(account.getAccountNumber(), authorizationReference, "1000.00", "3".repeat(32), customer.getEmail())
                .andExpect(status().isCreated());
        purchase(original.cardReference(), account.getAccountNumber(), "500.00", CurrencyCode.TRY, "4".repeat(32))
                .andExpect(status().isCreated());

        mockMvc.perform(patch("/api/credit-cards/{cardReference}/status/BLOCKED", original.cardReference())
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isOk());

        String replacementBody = mockMvc.perform(post("/api/credit-cards/{cardReference}/replacement", original.cardReference())
                        .header("Idempotency-Key", "5".repeat(32))
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        CreditCardRetrieveResponse replacement = objectMapper.readValue(replacementBody, CreditCardRetrieveResponse.class);

        String expectedNextStatementDate = creditAccountRepository
                .findByAccountNumberAndCustomer_Email(original.creditAccountNumber(), customer.getEmail())
                .orElseThrow()
                .getNextStatementDate()
                .toString();

        mockMvc.perform(get("/api/credit-accounts/{accountNumber}", original.creditAccountNumber())
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountNumber").value(original.creditAccountNumber()))
                .andExpect(jsonPath("$.creditLimit").value(150000.00))
                .andExpect(jsonPath("$.balance").value(1000.00))
                .andExpect(jsonPath("$.availableCredit").value(148500.00))
                .andExpect(jsonPath("$.annualInterestRate").value(0.51))
                .andExpect(jsonPath("$.nextStatementDate").value(expectedNextStatementDate))
                .andExpect(jsonPath("$.currency").value("TRY"))
                .andExpect(jsonPath("$.closedAt").doesNotExist())
                .andExpect(jsonPath("$.cards.length()").value(2))
                .andExpect(jsonPath("$.cards[0].cardReference").value(replacement.cardReference()))
                .andExpect(jsonPath("$.cards[0].lastFourDigits").value(replacement.lastFourDigits()))
                .andExpect(jsonPath("$.cards[0].status").value("INACTIVE"))
                .andExpect(jsonPath("$.cards[1].cardReference").value(original.cardReference()))
                .andExpect(jsonPath("$.cards[1].lastFourDigits").value(original.lastFourDigits()))
                .andExpect(jsonPath("$.cards[1].status").value("BLOCKED"));
    }

    @Test
    void aClosedCreditAccountShowsClosedAt() throws Exception {
        CreditCardRetrieveResponse issued = issueCreditCard(CurrencyCode.TRY, "1".repeat(32));
        Instant closedAt = Instant.parse("2026-06-15T14:30:00Z");
        transactionTemplate.executeWithoutResult(status ->
                creditCardRepository.findByCardReference(issued.cardReference()).orElseThrow().getCreditAccount()
                        .close(accountRepository.findByAccountNumber(account.getAccountNumber()).orElseThrow(), closedAt));

        mockMvc.perform(get("/api/credit-accounts/{accountNumber}", issued.creditAccountNumber())
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountNumber").value(issued.creditAccountNumber()))
                .andExpect(jsonPath("$.closedAt").value(closedAt.toString()))
                .andExpect(jsonPath("$.nextStatementDate").doesNotExist());
    }

    @Test
    void creditAccountsAreListedNewestFirstAndPaged() throws Exception {
        CreditCardRetrieveResponse first = issueCreditCard(CurrencyCode.TRY, "1".repeat(32));
        CreditCardRetrieveResponse second = issueCreditCard(CurrencyCode.USD, "2".repeat(32));
        CreditCardRetrieveResponse third = issueCreditCard(CurrencyCode.EUR, "3".repeat(32));

        mockMvc.perform(get("/api/credit-accounts")
                        .param("page", "0")
                        .param("size", "2")
                        .param("sort", "accountNumber,asc")
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.page.totalPages").value(2))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].accountNumber").value(third.creditAccountNumber()))
                .andExpect(jsonPath("$.content[0].currency").value("EUR"))
                .andExpect(jsonPath("$.content[0].cards[0].cardReference").value(third.cardReference()))
                .andExpect(jsonPath("$.content[1].accountNumber").value(second.creditAccountNumber()))
                .andExpect(jsonPath("$.content[1].currency").value("USD"))
                .andExpect(jsonPath("$.content[1].cards[0].cardReference").value(second.cardReference()));

        mockMvc.perform(get("/api/credit-accounts")
                        .param("page", "1")
                        .param("size", "2")
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].accountNumber").value(first.creditAccountNumber()))
                .andExpect(jsonPath("$.content[0].cards[0].cardReference").value(first.cardReference()));

        mockMvc.perform(get("/api/credit-accounts")
                        .with(user("other@example.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));
    }

    @Test
    void anotherCustomersOrUnknownCreditAccountIsNotFound() throws Exception {
        CreditCardRetrieveResponse issued = issueCreditCard(CurrencyCode.TRY, "1".repeat(32));

        mockMvc.perform(get("/api/credit-accounts/{accountNumber}", issued.creditAccountNumber())
                        .with(user("other@example.com")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Credit account not found"));

        mockMvc.perform(get("/api/credit-accounts/{accountNumber}", "99999999999999")
                        .with(user(customer.getEmail())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Credit account not found"));
    }

    @Test
    void aMalformedAccountNumberIsRejected() throws Exception {
        mockMvc.perform(get("/api/credit-accounts/{accountNumber}", "1234")
                        .with(user(customer.getEmail())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors.accountNumber").value("Account number must be exactly 14 digits"));
    }

    @Test
    void anAdminCannotReadCustomerCreditAccounts() throws Exception {
        mockMvc.perform(get("/api/credit-accounts")
                        .with(user("admin:admin@neobank.test").roles("ADMIN")))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownerCanListAndGetTheStatementsOfTheirCreditAccount() throws Exception {
        CreditCardRetrieveResponse issued = issueCreditCard(CurrencyCode.TRY, "1".repeat(32));

        mockMvc.perform(get("/api/credit-accounts/{accountNumber}/statements", issued.creditAccountNumber())
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));

        CreditAccount creditAccount = generateFirstStatement(issued.creditAccountNumber());
        String statementReference = creditStatementRepository.findAll().getFirst().getStatementReference();

        mockMvc.perform(get("/api/credit-accounts/{accountNumber}/statements", issued.creditAccountNumber())
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].statementReference").value(statementReference));

        mockMvc.perform(get("/api/credit-statements/{statementReference}", statementReference)
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statementReference").value(statementReference))
                .andExpect(jsonPath("$.statementDate").value(creditAccount.getNextStatementDate().toString()))
                .andExpect(jsonPath("$.closingBalance").value(0.00))
                .andExpect(jsonPath("$.interestCharged").value(0.00))
                .andExpect(jsonPath("$.lateFeeCharged").value(0.00))
                .andExpect(jsonPath("$.currency").value("TRY"));
    }

    @Test
    void customerCannotSeeAnotherCustomersStatements() throws Exception {
        CreditCardRetrieveResponse issued = issueCreditCard(CurrencyCode.TRY, "1".repeat(32));
        generateFirstStatement(issued.creditAccountNumber());
        String statementReference = creditStatementRepository.findAll().getFirst().getStatementReference();

        mockMvc.perform(get("/api/credit-accounts/{accountNumber}/statements", issued.creditAccountNumber())
                        .with(user("other@example.com")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Credit account not found"));

        mockMvc.perform(get("/api/credit-statements/{statementReference}", statementReference)
                        .with(user("other@example.com")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Credit statement not found"));

        mockMvc.perform(get("/api/credit-statements/{statementReference}", "f".repeat(32))
                        .with(user(customer.getEmail())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Credit statement not found"));
    }

    private CreditAccount generateFirstStatement(String accountNumber) {
        CreditAccount creditAccount = creditAccountRepository.findByAccountNumberAndCustomer_Email(accountNumber, customer.getEmail())
                .orElseThrow();
        creditStatementService.closeCyclesAndChargeLateFeesUpTo(creditAccount.getId(), creditAccount.getNextStatementDate());

        return creditAccount;
    }
}
