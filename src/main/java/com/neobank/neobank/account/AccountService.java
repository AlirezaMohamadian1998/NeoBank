package com.neobank.neobank.account;

import com.neobank.neobank.account.dto.AccountResponse;
import com.neobank.neobank.account.dto.CreateAccountRequest;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerNotFoundException;
import com.neobank.neobank.customer.CustomerRepository;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.savings.SavingsInterestService;
import com.neobank.neobank.savings.dto.SavingsInterestResponse;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
public class AccountService {
    private final AccountNumberGenerator accountNumberGenerator;

    private final AccountRepository accountRepository;

    private final CustomerRepository customerRepository;

    private final ReferenceGenerator referenceGenerator;

    private final SavingsInterestService savingsInterestService;

    private final Clock clock;

    private final AuditLogService auditLogService;

    @Transactional
    public AccountResponse createAccount(CreateAccountRequest request, String customerEmail) {
        Customer customer = customerRepository.findByEmail(customerEmail)
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found"));

        String accountNumber = accountNumberGenerator.generateUnique();

        Account account = AccountMapper.toAccountEntity(
                request,
                accountNumber,
                referenceGenerator.generate(),
                customer
        );

        return toResponse(accountRepository.save(account));
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> getCurrentCustomerAccounts(String email) {
        return accountRepository
                .findAllByCustomer_EmailOrderByCreatedAtDesc(email)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public AccountResponse getCurrentCustomerAccount(String accountNumber, String email) {
        return toResponse(accountRepository.findByAccountNumberAndCustomer_Email(accountNumber, email)
                .orElseThrow(() -> new AccountNotFoundException()));
    }

    @Transactional
    @Retryable(
            maxRetries = 4,
            delay = 200,
            multiplier = 2,
            maxDelay = 4000,
            jitter = 50,
            includes = ConcurrencyFailureException.class
    )
    public AccountResponse freeze(String accountNumber, String email) {
        Account account = accountRepository.findByAccountNumberAndCustomer_Email(accountNumber, email)
                .orElseThrow(AccountNotFoundException::new);

        account.freeze();
        auditLogService.record(email, AuditEventType.ACCOUNT_FROZEN, AuditTargetType.ACCOUNT, accountNumber);

        return toResponse(account);
    }

    @Transactional
    @Retryable(
            maxRetries = 4,
            delay = 200,
            multiplier = 2,
            maxDelay = 4000,
            jitter = 50,
            includes = ConcurrencyFailureException.class
    )
    public AccountResponse unfreeze(String accountNumber, String email) {
        Account account = accountRepository.findByAccountNumberAndCustomer_Email(accountNumber, email)
                .orElseThrow(AccountNotFoundException::new);

        account.unfreeze();
        auditLogService.record(email, AuditEventType.ACCOUNT_UNFROZEN, AuditTargetType.ACCOUNT, accountNumber);

        return toResponse(account);
    }

    private AccountResponse toResponse(Account account) {
        SavingsInterestResponse savingsInterest = account.getAccountType() == AccountType.SAVINGS && account.getStatus() != LedgerAccountStatus.CLOSED
                ? savingsInterestService.getSavingsInterest(account, LocalDate.now(clock)).orElse(null)
                : null;

        return AccountMapper.toResponse(account, savingsInterest);
    }
}
