package com.neobank.neobank.admin;

import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.admin.dto.LedgerEntryResponse;
import com.neobank.neobank.admin.dto.BankTransactionFilter;
import com.neobank.neobank.admin.dto.BankTransactionResponse;
import com.neobank.neobank.admin.dto.BankTransactionSummaryResponse;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.creditaccount.CreditAccountRepository;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerNotFoundException;
import com.neobank.neobank.customer.CustomerRepository;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.BankTransactionRepository;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.LedgerEntryRepository;
import com.neobank.neobank.transaction.detail.TransactionDetailMapper;
import com.neobank.neobank.transaction.detail.TransactionNotFoundException;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

// The bank as a whole, straight from the ledger: every transaction, the bank's own included.
// Not read-only: the view is recorded in the same transaction as the read
@Service
@RequiredArgsConstructor
public class AdminFinanceService {

    private final BankTransactionRepository bankTransactionRepository;

    private final CustomerRepository customerRepository;

    private final AccountRepository accountRepository;

    private final CreditAccountRepository creditAccountRepository;

    private final LedgerEntryRepository ledgerEntryRepository;

    private final AuditLogService auditLogService;

    @Transactional
    public Page<BankTransactionSummaryResponse> getTransactions(String adminPrincipalName, BankTransactionFilter filter, Pageable pageable) {
        Customer customer = filter.customerReference() == null ? null : customerRepository.findByCustomerReference(filter.customerReference())
                        .orElseThrow(() -> new CustomerNotFoundException("Customer not found"));

        List<Long> customerLedgerAccountIds = customer == null ? List.of() : Stream.concat(
                accountRepository.findAllByCustomer_Email(customer.getEmail()).stream().map(account -> account.getLedgerAccount().getId()),
                creditAccountRepository.findAllByCustomer_Email(customer.getEmail()).stream().map(creditAccount -> creditAccount.getLedgerAccount().getId())
        ).toList();

        Specification<BankTransaction> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (filter.type() != null) {
                predicates.add(cb.equal(root.get("transactionType"), filter.type()));
            }
            if (filter.status() != null) {
                predicates.add(cb.equal(root.get("status"), filter.status()));
            }
            if (filter.requestedCurrency() != null) {
                predicates.add(cb.equal(root.get("requestedCurrency"), filter.requestedCurrency()));
            }
            if (filter.dateFrom() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), filter.dateFrom()));
            }
            if (filter.dateTo() != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), filter.dateTo()));
            }
            if (customer != null) {
                // A transaction is the customer's when any of its legs is on one of their accounts or credit accounts
                Subquery<Long> customerEntries = query.subquery(Long.class);
                Root<LedgerEntry> entry = customerEntries.from(LedgerEntry.class);
                customerEntries.select(entry.get("id")).where(
                        cb.equal(entry.get("bankTransaction"), root),
                        entry.get("ledgerAccount").get("id").in(customerLedgerAccountIds)
                );
                predicates.add(cb.exists(customerEntries));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        // Only page and size are taken from the request, so a client's sort is ignored
        Page<BankTransactionSummaryResponse> transactions = bankTransactionRepository.findAll(
                spec,
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(Sort.Direction.DESC, "createdAt", "id"))
        ).map(this::toSummary);

        auditLogService.recordAdminView(adminPrincipalName, customer, AuditEventType.RECORDS_SEARCHED, AuditTargetType.TRANSACTION, null, filter);
        return transactions;
    }

    @Transactional
    public BankTransactionResponse getTransaction(String adminPrincipalName, String transactionReference) {
        BankTransaction transaction = bankTransactionRepository.findByReference(transactionReference)
                .orElseThrow(() -> new TransactionNotFoundException("Transaction not found"));

        List<LedgerEntryResponse> entries = ledgerEntryRepository.findWithOwnersByBankTransaction(transaction);

        // The bank's own legs have no customer reference
        List<String> customerReferences = entries.stream().map(LedgerEntryResponse::customerReference).filter(Objects::nonNull).distinct().toList();

        List<Customer> customers = new ArrayList<>(customerRepository.findAllByCustomerReferenceIn(customerReferences));

        // One view per customer whose money moved, so it shows under each of them; the bank's own postings get one without a customer
        if (customers.isEmpty()) {
            customers.add(null);
        }
        customers.forEach(customer ->
                auditLogService.recordAdminView(adminPrincipalName, customer, AuditEventType.RECORD_VIEWED, AuditTargetType.TRANSACTION, transactionReference, null));

        return new BankTransactionResponse(
                toSummary(transaction),
                transaction.getNote(),
                TransactionDetailMapper.toFxRates(transaction.getFxInfo()),
                entries
        );
    }

    private BankTransactionSummaryResponse toSummary(BankTransaction transaction) {
        return new BankTransactionSummaryResponse(
                transaction.getReference(),
                transaction.getTransactionType(),
                transaction.getStatus(),
                transaction.getCreatedAt(),
                transaction.getRequestedAmount(),
                transaction.getRequestedCurrency()
        );
    }
}
