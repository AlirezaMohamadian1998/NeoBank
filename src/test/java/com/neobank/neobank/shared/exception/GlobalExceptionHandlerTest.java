package com.neobank.neobank.shared.exception;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import java.sql.SQLException;
import com.neobank.neobank.account.AccountNotFoundException;
import com.neobank.neobank.auth.InvalidResetLinkException;
import com.neobank.neobank.auth.SessionNotFoundException;
import com.neobank.neobank.auth.TooManyRequestsException;
import com.neobank.neobank.card.CardExpiredException;
import com.neobank.neobank.card.CardNotFoundException;
import com.neobank.neobank.card.InvalidCardStatusTransitionException;
import com.neobank.neobank.card.UnsupportedCardStatusException;
import com.neobank.neobank.card.credit.CreditCardNotFoundException;
import com.neobank.neobank.card.credit.CreditCardNotReplaceableException;
import com.neobank.neobank.creditaccount.CreditAccountNotFoundException;
import com.neobank.neobank.creditaccount.InvalidCreditAccountPayoutException;
import com.neobank.neobank.creditaccount.InvalidCreditAccountRepaymentException;
import com.neobank.neobank.creditaccount.InvalidCreditLimitIncreaseException;
import com.neobank.neobank.creditaccount.payoff.InvalidCreditAccountClosingException;
import com.neobank.neobank.creditaccount.payoff.PayoffQuoteExpiredException;
import com.neobank.neobank.card.debit.DebitCardNotFoundException;
import com.neobank.neobank.card.limit.CardDailySpendRaceException;
import com.neobank.neobank.card.limit.CardLimitExceededException;
import com.neobank.neobank.card.limit.CardSpendingLimitsNotChangeableException;
import com.neobank.neobank.card.limit.InvalidCardLimitException;
import com.neobank.neobank.card.payment.CardNotActiveException;
import com.neobank.neobank.card.payment.CardAuthorizationNotFoundException;
import com.neobank.neobank.card.payment.CardPurchaseNotFoundException;
import com.neobank.neobank.card.payment.CardPurchaseNotRefundableException;
import com.neobank.neobank.card.debit.InvalidFundingAccountException;
import com.neobank.neobank.card.payment.InvalidCardPaymentException;
import com.neobank.neobank.creditaccount.CreditAccountClosedException;
import com.neobank.neobank.creditaccount.CreditAccountHasHoldsException;
import com.neobank.neobank.card.payment.InvalidCardAuthorizationStatusException;
import com.neobank.neobank.card.payment.InvalidCardCaptureException;
import com.neobank.neobank.ledger.CreditLimitExceededException;
import com.neobank.neobank.creditaccount.statement.CreditStatementNotFoundException;
import com.neobank.neobank.creditaccount.NothingToPayOutException;
import com.neobank.neobank.creditaccount.RepaymentExceedsBalanceException;
import com.neobank.neobank.customer.CustomerNotFoundException;
import com.neobank.neobank.customer.IncorrectCurrentPasswordException;
import com.neobank.neobank.customer.InvalidSignupLinkException;
import com.neobank.neobank.customer.SamePasswordException;
import com.neobank.neobank.customer.TooManyPasswordAttemptsException;
import com.neobank.neobank.customer.EmailAlreadyRegisteredException;
import com.neobank.neobank.fx.AmountTooSmallException;
import com.neobank.neobank.fx.FxProviderUnavailableException;
import com.neobank.neobank.fx.FxRateLockUnavailableException;
import com.neobank.neobank.idempotency.IdempotencyConflictException;
import com.neobank.neobank.idempotency.IdempotencyKeyRaceException;
import com.neobank.neobank.idempotency.IdempotencyResultNotFoundException;
import com.neobank.neobank.idempotency.InvalidIdempotencyKeyException;
import com.neobank.neobank.inbox.NotificationNotFoundException;
import com.neobank.neobank.account.AccountNotClosableException;
import com.neobank.neobank.account.InvalidAccountClosingException;
import com.neobank.neobank.application.ApplicationAlreadyPendingException;
import com.neobank.neobank.application.ApplicationNotFoundException;
import com.neobank.neobank.application.ApplicationNotPendingException;
import com.neobank.neobank.application.InvalidApplicationApprovalException;
import com.neobank.neobank.creditaccount.CreditLimitBelowUsedCreditException;
import com.neobank.neobank.creditaccount.InvalidCreditLimitReductionException;
import com.neobank.neobank.ledger.AccountClosedException;
import com.neobank.neobank.ledger.AccountFrozenException;
import com.neobank.neobank.ledger.InsufficientFundsException;
import com.neobank.neobank.ledger.InvalidAccountStatusTransitionException;
import com.neobank.neobank.outbox.KafkaUnavailableException;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.loan.InvalidLoanApplicationException;
import com.neobank.neobank.loan.LoanNotFoundException;
import com.neobank.neobank.loan.InvalidRepaymentAccountException;
import com.neobank.neobank.loan.LoanPaidOffException;
import com.neobank.neobank.loan.collection.NothingToRepayException;
import com.neobank.neobank.loan.payoff.LoanPayoffQuoteExpiredException;
import com.neobank.neobank.transaction.deposit.InvalidDepositException;
import com.neobank.neobank.transaction.detail.TransactionNotFoundException;
import com.neobank.neobank.transaction.history.InvalidHistorySortException;
import com.neobank.neobank.transaction.transfer.InvalidTransferException;
import com.neobank.neobank.transaction.withdrawal.InvalidWithdrawalException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class GlobalExceptionHandlerTest {

    private final ThrowingController controller = new ThrowingController();

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    static Stream<Arguments> apiExceptions() {
        return Stream.of(
                Arguments.of(new AccountNotFoundException("detail"), HttpStatus.NOT_FOUND, "Account not found"),
                Arguments.of(new SessionNotFoundException("detail"), HttpStatus.NOT_FOUND, "Session not found"),
                Arguments.of(new InvalidResetLinkException("detail"), HttpStatus.BAD_REQUEST, "Invalid reset link"),
                Arguments.of(new CardExpiredException("detail"), HttpStatus.CONFLICT, "Card expired"),
                Arguments.of(new CardNotFoundException("detail"), HttpStatus.NOT_FOUND, "Card not found"),
                Arguments.of(new InvalidCardStatusTransitionException("detail"), HttpStatus.CONFLICT, "Invalid card status transition"),
                Arguments.of(new UnsupportedCardStatusException("detail"), HttpStatus.BAD_REQUEST, "Unsupported card status"),
                Arguments.of(new CreditCardNotFoundException("detail"), HttpStatus.NOT_FOUND, "Credit card not found"),
                Arguments.of(new CreditAccountNotFoundException("detail"), HttpStatus.NOT_FOUND, "Credit account not found"),
                Arguments.of(new InvalidCreditAccountClosingException("detail"), HttpStatus.BAD_REQUEST, "Invalid credit account closing"),
                Arguments.of(new InvalidCreditAccountPayoutException("detail"), HttpStatus.BAD_REQUEST, "Invalid credit account payout"),
                Arguments.of(new InvalidCreditAccountRepaymentException("detail"), HttpStatus.BAD_REQUEST, "Invalid credit account repayment"),
                Arguments.of(new InvalidCreditLimitIncreaseException("detail"), HttpStatus.BAD_REQUEST, "Invalid credit limit increase"),
                Arguments.of(new CreditCardNotReplaceableException("detail"), HttpStatus.CONFLICT, "Credit card not replaceable"),
                Arguments.of(new InvalidCreditLimitReductionException("detail"), HttpStatus.BAD_REQUEST, "Invalid credit limit reduction"),
                Arguments.of(new CreditLimitBelowUsedCreditException("detail"), HttpStatus.CONFLICT, "Credit limit below used credit"),
                Arguments.of(new InvalidApplicationApprovalException("detail"), HttpStatus.BAD_REQUEST, "Invalid application approval"),
                Arguments.of(new PayoffQuoteExpiredException("detail"), HttpStatus.CONFLICT, "Payoff quote expired"),
                Arguments.of(new DebitCardNotFoundException("detail"), HttpStatus.NOT_FOUND, "Debit card not found"),
                Arguments.of(new CardLimitExceededException("detail"), HttpStatus.CONFLICT, "Card limit exceeded"),
                Arguments.of(new CardSpendingLimitsNotChangeableException("detail"), HttpStatus.CONFLICT, "Card limits not changeable"),
                Arguments.of(new InvalidCardLimitException("detail"), HttpStatus.BAD_REQUEST, "Invalid card limit"),
                Arguments.of(new CardNotActiveException("detail"), HttpStatus.CONFLICT, "Card not active"),
                Arguments.of(new CardPurchaseNotFoundException("detail"), HttpStatus.NOT_FOUND, "Card purchase not found"),
                Arguments.of(new CardAuthorizationNotFoundException("detail"), HttpStatus.NOT_FOUND, "Card authorization not found"),
                Arguments.of(new CardPurchaseNotRefundableException("detail"), HttpStatus.CONFLICT, "Card purchase not refundable"),
                Arguments.of(new InvalidCardPaymentException("detail"), HttpStatus.BAD_REQUEST, "Invalid card payment"),
                Arguments.of(new InvalidFundingAccountException("detail"), HttpStatus.BAD_REQUEST, "Invalid funding account"),
                Arguments.of(new CreditAccountClosedException("detail"), HttpStatus.CONFLICT, "Credit account closed"),
                Arguments.of(new CreditAccountHasHoldsException("detail"), HttpStatus.CONFLICT, "Credit account has holds"),
                Arguments.of(new InvalidCardAuthorizationStatusException("detail"), HttpStatus.CONFLICT, "Invalid card authorization status"),
                Arguments.of(new InvalidCardCaptureException("detail"), HttpStatus.BAD_REQUEST, "Invalid card capture"),
                Arguments.of(new CreditLimitExceededException("detail"), HttpStatus.CONFLICT, "Credit limit exceeded"),
                Arguments.of(new CreditStatementNotFoundException("detail"), HttpStatus.NOT_FOUND, "Credit statement not found"),
                Arguments.of(new NothingToPayOutException("detail"), HttpStatus.CONFLICT, "Nothing to pay out"),
                Arguments.of(new RepaymentExceedsBalanceException("detail"), HttpStatus.CONFLICT, "Repayment exceeds balance"),
                Arguments.of(new CustomerNotFoundException("detail"), HttpStatus.NOT_FOUND, "Customer not found"),
                Arguments.of(new IncorrectCurrentPasswordException("detail"), HttpStatus.BAD_REQUEST, "Incorrect current password"),
                Arguments.of(new InvalidSignupLinkException("detail"), HttpStatus.BAD_REQUEST, "Invalid signup link"),
                Arguments.of(new SamePasswordException("detail"), HttpStatus.BAD_REQUEST, "Same password"),
                Arguments.of(new TooManyPasswordAttemptsException("detail", 30), HttpStatus.TOO_MANY_REQUESTS, "Too many password attempts"),
                Arguments.of(new TooManyRequestsException(30), HttpStatus.TOO_MANY_REQUESTS, "Too many requests"),
                Arguments.of(new EmailAlreadyRegisteredException("detail"), HttpStatus.CONFLICT, "Email already registered"),
                Arguments.of(new FxProviderUnavailableException("detail"), HttpStatus.SERVICE_UNAVAILABLE, "Fx provider unavailable"),
                Arguments.of(new KafkaUnavailableException("detail", null), HttpStatus.SERVICE_UNAVAILABLE, "Kafka unavailable"),
                Arguments.of(new FxRateLockUnavailableException("detail"), HttpStatus.CONFLICT, "Fx rate lock unavailable"),
                Arguments.of(new IdempotencyConflictException("detail"), HttpStatus.CONFLICT, "Idempotency Conflict"),
                Arguments.of(new IdempotencyResultNotFoundException("detail"), HttpStatus.INTERNAL_SERVER_ERROR, "Idempotency result not found"),
                Arguments.of(new InvalidIdempotencyKeyException("detail"), HttpStatus.BAD_REQUEST, "Invalid idempotency key"),
                Arguments.of(new ApplicationNotPendingException("detail"), HttpStatus.CONFLICT, "Application not pending"),
                Arguments.of(new ApplicationNotFoundException("detail"), HttpStatus.NOT_FOUND, "Application not found"),
                Arguments.of(new ApplicationAlreadyPendingException("detail"), HttpStatus.CONFLICT, "Application already pending"),
                Arguments.of(new LoanNotFoundException("detail"), HttpStatus.NOT_FOUND, "Loan not found"),
                Arguments.of(new InvalidLoanApplicationException("detail"), HttpStatus.BAD_REQUEST, "Invalid loan application"),
                Arguments.of(new LoanPaidOffException("detail"), HttpStatus.CONFLICT, "Loan paid off"),
                Arguments.of(new LoanPayoffQuoteExpiredException("detail"), HttpStatus.CONFLICT, "Payoff quote expired"),
                Arguments.of(new NothingToRepayException("detail"), HttpStatus.CONFLICT, "Nothing to repay"),
                Arguments.of(new InvalidRepaymentAccountException("detail"), HttpStatus.BAD_REQUEST, "Invalid repayment account"),
                Arguments.of(new InsufficientFundsException(), HttpStatus.CONFLICT, "Insufficient funds"),
                Arguments.of(new AccountClosedException("detail"), HttpStatus.CONFLICT, "Account closed"),
                Arguments.of(new AccountNotClosableException("detail"), HttpStatus.CONFLICT, "Account cannot be closed"),
                Arguments.of(new InvalidAccountClosingException("detail"), HttpStatus.BAD_REQUEST, "Invalid account closing"),
                Arguments.of(new AccountFrozenException(), HttpStatus.CONFLICT, "Account frozen"),
                Arguments.of(new InvalidAccountStatusTransitionException("detail"), HttpStatus.CONFLICT, "Invalid account status transition"),
                Arguments.of(new InvalidDepositException("detail"), HttpStatus.BAD_REQUEST, "Invalid deposit"),
                Arguments.of(new InvalidHistorySortException("detail"), HttpStatus.BAD_REQUEST, "Invalid history sort"),
                Arguments.of(new TransactionNotFoundException("detail"), HttpStatus.NOT_FOUND, "Transaction not found"),
                Arguments.of(new InvalidTransferException("detail"), HttpStatus.BAD_REQUEST, "Invalid transfer"),
                Arguments.of(new InvalidWithdrawalException("detail"), HttpStatus.BAD_REQUEST, "Invalid withdrawal"),
                Arguments.of(new AmountTooSmallException(CurrencyCode.USD), HttpStatus.BAD_REQUEST, "Amount too small"),
                Arguments.of(new NotificationNotFoundException("detail"), HttpStatus.NOT_FOUND, "Notification not found")
        );
    }

    @ParameterizedTest
    @MethodSource("apiExceptions")
    void apiExceptionReturnsItsStatusAndTitle(ApiException exception, HttpStatus status, String title) throws Exception {
        controller.toThrow = exception;

        mockMvc.perform(get("/test/errors"))
                .andExpect(status().is(status.value()))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status.value()))
                .andExpect(jsonPath("$.title").value(title))
                .andExpect(jsonPath("$.detail").value(exception.getMessage()))
                .andExpect(jsonPath("$.instance").value("/test/errors"));
    }

    @Test
    void everyApiExceptionHasAnEntryInTheTable() {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(ApiException.class));

        Set<String> apiExceptions = scanner.findCandidateComponents("com.neobank.neobank").stream()
                .map(BeanDefinition::getBeanClassName)
                .collect(Collectors.toSet());

        Set<String> inTable = apiExceptions()
                .map(arguments -> arguments.get()[0].getClass().getName())
                .collect(Collectors.toSet());

        assertThat(inTable).isEqualTo(apiExceptions);
    }

    @Test
    void authenticationExceptionReturnsUnauthorized() throws Exception {
        controller.toThrow = new BadCredentialsException("Bad credentials");

        mockMvc.perform(get("/test/errors"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Authentication failed"))
                .andExpect(jsonPath("$.detail").value("Invalid email or password."))
                .andExpect(jsonPath("$.instance").value("/test/errors"));
    }

    static Stream<Arguments> retryableExceptions() {
        return Stream.of(
                Arguments.of(
                        new IdempotencyKeyRaceException(new RuntimeException()),
                        "Idempotency request in progress",
                        "The idempotency key is currently being processed. Retry the same request using the same key."
                ),
                Arguments.of(
                        new ConcurrencyFailureException("Optimistic lock failed"),
                        "Temporary concurrency failure",
                        "The request could not be completed because of a temporary database concurrency conflict. Please retry."
                ),
                Arguments.of(
                        new CardDailySpendRaceException(new RuntimeException()),
                        "Card purchase in progress",
                        "Another purchase on this card is being processed. Retry the same request using the same key."
                )
        );
    }

    @ParameterizedTest
    @MethodSource("retryableExceptions")
    void retryableExceptionReturnsServiceUnavailableWithRetryAfter(
            RuntimeException exception,
            String title,
            String detail
    ) throws Exception {
        controller.toThrow = exception;

        mockMvc.perform(get("/test/errors"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "1"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value(title))
                .andExpect(jsonPath("$.detail").value(detail))
                .andExpect(jsonPath("$.instance").value("/test/errors"));
    }

    @Test
    void unexpectedExceptionReturnsGenericInternalServerErrorWithoutItsMessage() throws Exception {
        controller.toThrow = new IllegalStateException("secret detail");

        mockMvc.perform(get("/test/errors"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Internal server error"))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."))
                .andExpect(jsonPath("$.instance").value("/test/errors"))
                .andExpect(content().string(not(containsString("secret detail"))));
    }

    @Test
    void reusedFxRateLockViolationReturnsConflict() throws Exception {
        controller.toThrow = violationOf("uk_fx_info_lock_id");

        mockMvc.perform(get("/test/errors"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Fx rate lock unavailable"))
                .andExpect(jsonPath("$.detail").value("FX rate lock already used"));
    }

    @Test
    void otherConstraintViolationReturnsGenericInternalServerError() throws Exception {
        controller.toThrow = violationOf("uk_some_other_constraint");

        mockMvc.perform(get("/test/errors"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."));
    }

    private static DataIntegrityViolationException violationOf(String constraintName) {
        return new DataIntegrityViolationException(
                "constraint violated",
                new ConstraintViolationException("constraint violated", new SQLException("duplicate"), constraintName)
        );
    }

    @RestController
    static class ThrowingController {
        private RuntimeException toThrow;

        @GetMapping("/test/errors")
        void fail() {
            throw toThrow;
        }
    }
}
