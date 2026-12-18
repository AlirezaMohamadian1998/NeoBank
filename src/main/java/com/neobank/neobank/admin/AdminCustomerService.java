package com.neobank.neobank.admin;

import com.neobank.neobank.account.AccountService;
import com.neobank.neobank.account.dto.AccountResponse;
import com.neobank.neobank.admin.dto.AdminCustomerResponse;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.credit.CreditCardService;
import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.debit.DebitCardService;
import com.neobank.neobank.card.debit.dto.DebitCardRetrieveResponse;
import com.neobank.neobank.creditaccount.CreditAccountService;
import com.neobank.neobank.creditaccount.dto.CreditAccountResponse;
import com.neobank.neobank.creditaccount.statement.dto.CreditStatementResponse;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerNotFoundException;
import com.neobank.neobank.customer.CustomerRepository;
import com.neobank.neobank.loan.LoanService;
import com.neobank.neobank.loan.dto.LoanInstallmentResponse;
import com.neobank.neobank.loan.dto.LoanResponse;
import com.neobank.neobank.loan.dto.LoanSummaryResponse;
import com.neobank.neobank.transaction.history.TransactionHistoryService;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryFilter;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryItem;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

// Reuses the customer-facing services with the customer's email, so an Admin sees exactly what the customer sees.
// Each method reads first and records the view after, so a failed read records nothing.
// No transaction here: the reads are read-only, and the view is written in its own transaction.
@Service
@RequiredArgsConstructor
public class AdminCustomerService {

    private final CustomerRepository customerRepository;

    private final AccountService accountService;

    private final DebitCardService debitCardService;

    private final CreditCardService creditCardService;

    private final CreditAccountService creditAccountService;

    private final LoanService loanService;

    private final TransactionHistoryService transactionHistoryService;

    private final AuditLogService auditLogService;

    public Page<AdminCustomerResponse> searchCustomers(String adminPrincipalName, @Nullable String query, Pageable pageable) {
        String searchText = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        // Escapes \, % and _, so a search for "a_b" finds "a_b" and not "axb"
        String pattern = "%" + searchText.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";

        // The order is fixed, so a client's sort is dropped instead of added to it
        Page<AdminCustomerResponse> customers = customerRepository.search(pattern, PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()))
                .map(customer -> new AdminCustomerResponse(customer.getCustomerReference(), customer.getEmail(), customer.getFullName(), customer.getCreatedAt()));
        auditLogService.recordAdminView(adminPrincipalName, null, AuditEventType.RECORDS_SEARCHED, AuditTargetType.CUSTOMER, null, Map.of("query", searchText));
        return customers;
    }

    public AdminCustomerResponse getCustomer(String adminPrincipalName, String customerReference) {
        Customer customer = findCustomer(customerReference);
        auditLogService.recordAdminView(adminPrincipalName, customer, AuditEventType.RECORD_VIEWED, AuditTargetType.CUSTOMER, customerReference, null);
        return new AdminCustomerResponse(customer.getCustomerReference(), customer.getEmail(), customer.getFullName(), customer.getCreatedAt());
    }

    public List<AccountResponse> getAccounts(String adminPrincipalName, String customerReference) {
        Customer customer = findCustomer(customerReference);
        List<AccountResponse> accounts = accountService.getCurrentCustomerAccounts(customer.getEmail());
        auditLogService.recordAdminView(adminPrincipalName, customer, AuditEventType.RECORDS_SEARCHED, AuditTargetType.ACCOUNT, null, null);
        return accounts;
    }

    public AccountResponse getAccount(String adminPrincipalName, String customerReference, String accountNumber) {
        Customer customer = findCustomer(customerReference);
        AccountResponse account = accountService.getCurrentCustomerAccount(accountNumber, customer.getEmail());
        auditLogService.recordAdminView(adminPrincipalName, customer, AuditEventType.RECORD_VIEWED, AuditTargetType.ACCOUNT, accountNumber, null);
        return account;
    }

    public Page<TransactionHistoryItem> getTransactions(
            String adminPrincipalName,
            String customerReference,
            TransactionHistoryFilter filter,
            Pageable pageable
    ) {
        Customer customer = findCustomer(customerReference);
        Page<TransactionHistoryItem> transactions = transactionHistoryService.getHistoryByAccount(filter, customer.getEmail(), pageable);
        auditLogService.recordAdminView(adminPrincipalName, customer, AuditEventType.RECORDS_SEARCHED, AuditTargetType.TRANSACTION, null, filter);
        return transactions;
    }

    public Page<DebitCardRetrieveResponse> getDebitCards(String adminPrincipalName, String customerReference, Pageable pageable) {
        Customer customer = findCustomer(customerReference);
        Page<DebitCardRetrieveResponse> debitCards = debitCardService.getDebitCards(customer.getEmail(), Set.of(), pageable);
        auditLogService.recordAdminView(adminPrincipalName, customer, AuditEventType.RECORDS_SEARCHED, AuditTargetType.DEBIT_CARD, null, null);
        return debitCards;
    }

    public DebitCardRetrieveResponse getDebitCard(String adminPrincipalName, String customerReference, String cardReference) {
        Customer customer = findCustomer(customerReference);
        DebitCardRetrieveResponse debitCard = debitCardService.getDebitCard(cardReference, customer.getEmail());
        auditLogService.recordAdminView(adminPrincipalName, customer, AuditEventType.RECORD_VIEWED, AuditTargetType.DEBIT_CARD, cardReference, null);
        return debitCard;
    }

    public Page<CreditCardRetrieveResponse> getCreditCards(String adminPrincipalName, String customerReference, Pageable pageable) {
        Customer customer = findCustomer(customerReference);
        Page<CreditCardRetrieveResponse> creditCards = creditCardService.getCreditCards(customer.getEmail(), Set.of(), pageable);
        auditLogService.recordAdminView(adminPrincipalName, customer, AuditEventType.RECORDS_SEARCHED, AuditTargetType.CREDIT_CARD, null, null);
        return creditCards;
    }

    public CreditCardRetrieveResponse getCreditCard(String adminPrincipalName, String customerReference, String cardReference) {
        Customer customer = findCustomer(customerReference);
        CreditCardRetrieveResponse creditCard = creditCardService.getCreditCard(cardReference, customer.getEmail());
        auditLogService.recordAdminView(adminPrincipalName, customer, AuditEventType.RECORD_VIEWED, AuditTargetType.CREDIT_CARD, cardReference, null);
        return creditCard;
    }

    public Page<CreditAccountResponse> getCreditAccounts(String adminPrincipalName, String customerReference, Pageable pageable) {
        Customer customer = findCustomer(customerReference);
        Page<CreditAccountResponse> creditAccounts = creditAccountService.getCreditAccounts(customer.getEmail(), pageable);
        auditLogService.recordAdminView(adminPrincipalName, customer, AuditEventType.RECORDS_SEARCHED, AuditTargetType.CREDIT_ACCOUNT, null, null);
        return creditAccounts;
    }

    public CreditAccountResponse getCreditAccount(String adminPrincipalName, String customerReference, String accountNumber) {
        Customer customer = findCustomer(customerReference);
        CreditAccountResponse creditAccount = creditAccountService.getCreditAccount(accountNumber, customer.getEmail());
        auditLogService.recordAdminView(adminPrincipalName, customer, AuditEventType.RECORD_VIEWED, AuditTargetType.CREDIT_ACCOUNT, accountNumber, null);
        return creditAccount;
    }

    public Page<CreditStatementResponse> getCreditStatements(
            String adminPrincipalName,
            String customerReference,
            String accountNumber,
            Pageable pageable
    ) {
        Customer customer = findCustomer(customerReference);
        Page<CreditStatementResponse> statements = creditAccountService.getStatements(accountNumber, customer.getEmail(), pageable);
        auditLogService.recordAdminView(
                adminPrincipalName, customer, AuditEventType.RECORDS_SEARCHED, AuditTargetType.CREDIT_STATEMENT, null,
                Map.of("accountNumber", accountNumber)
        );
        return statements;
    }

    public CreditStatementResponse getCreditStatement(
            String adminPrincipalName,
            String customerReference,
            String statementReference
    ) {
        Customer customer = findCustomer(customerReference);
        CreditStatementResponse statement = creditAccountService.getStatement(statementReference, customer.getEmail());
        auditLogService.recordAdminView(
                adminPrincipalName, customer, AuditEventType.RECORD_VIEWED, AuditTargetType.CREDIT_STATEMENT, statementReference,
                null
        );
        return statement;
    }

    public Page<TransactionHistoryItem> getCreditStatementLines(
            String adminPrincipalName,
            String customerReference,
            String statementReference,
            Pageable pageable
    ) {
        Customer customer = findCustomer(customerReference);
        Page<TransactionHistoryItem> lines = creditAccountService.getStatementLines(statementReference, customer.getEmail(), pageable);
        auditLogService.recordAdminView(
                adminPrincipalName, customer, AuditEventType.RECORDS_SEARCHED, AuditTargetType.TRANSACTION, null,
                Map.of("statementReference", statementReference)
        );
        return lines;
    }

    public Page<LoanSummaryResponse> getLoans(String adminPrincipalName, String customerReference, Pageable pageable) {
        Customer customer = findCustomer(customerReference);
        Page<LoanSummaryResponse> loans = loanService.getLoans(customer.getEmail(), pageable);
        auditLogService.recordAdminView(adminPrincipalName, customer, AuditEventType.RECORDS_SEARCHED, AuditTargetType.LOAN, null, null);
        return loans;
    }

    public LoanResponse getLoan(String adminPrincipalName, String customerReference, String loanReference) {
        Customer customer = findCustomer(customerReference);
        LoanResponse loan = loanService.getLoan(loanReference, customer.getEmail());
        auditLogService.recordAdminView(adminPrincipalName, customer, AuditEventType.RECORD_VIEWED, AuditTargetType.LOAN, loanReference, null);
        return loan;
    }

    public Page<LoanInstallmentResponse> getLoanInstallments(
            String adminPrincipalName,
            String customerReference,
            String loanReference,
            Pageable pageable
    ) {
        Customer customer = findCustomer(customerReference);
        Page<LoanInstallmentResponse> installments = loanService.getInstallments(loanReference, customer.getEmail(), pageable);
        auditLogService.recordAdminView(
                adminPrincipalName, customer, AuditEventType.RECORDS_SEARCHED, AuditTargetType.LOAN_INSTALLMENT, null,
                Map.of("loanReference", loanReference)
        );
        return installments;
    }

    private Customer findCustomer(String customerReference) {
        return customerRepository.findByCustomerReference(customerReference)
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found"));
    }
}
