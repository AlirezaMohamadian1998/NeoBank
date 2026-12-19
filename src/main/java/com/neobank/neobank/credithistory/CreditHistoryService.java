package com.neobank.neobank.credithistory;

import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.creditaccount.CreditAccountRepository;
import com.neobank.neobank.creditaccount.statement.CreditStatementRepository;
import com.neobank.neobank.creditaccount.statement.CreditStatementService;
import com.neobank.neobank.credithistory.dto.CreditHistoryResponse;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerNotFoundException;
import com.neobank.neobank.customer.CustomerRepository;
import com.neobank.neobank.loan.LoanRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;

@Service
@RequiredArgsConstructor
public class CreditHistoryService {

    private final CustomerRepository customerRepository;

    private final LoanRepository loanRepository;

    private final CreditAccountRepository creditAccountRepository;

    private final CreditStatementRepository creditStatementRepository;

    private final CreditStatementService creditStatementService;

    private final AuditLogService auditLogService;

    private final Clock clock;

    @Transactional
    public CreditHistoryResponse getCreditHistory(String adminPrincipalName, String customerReference) {
        Customer customer = customerRepository.findByCustomerReference(customerReference)
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found"));
        LocalDate today = LocalDate.now(clock);

        CreditHistoryResponse creditHistory = new CreditHistoryResponse(
                loanRepository.findAllByCustomerOrderByCreatedAtDescIdDesc(customer).stream()
                        .map(loan -> CreditHistoryMapper.toLoanHistory(loan, today))
                        .toList(),
                creditAccountRepository.findAllByCustomerOrderByCreatedAtDescIdDesc(customer).stream()
                        .map(creditAccount -> CreditHistoryMapper.toCreditAccountHistory(
                                creditAccount,
                                creditStatementRepository.findAllByCreditAccount(creditAccount).stream()
                                        .map(statement -> statement.getPaymentOutcome(creditStatementService.getPaymentsTowardStatement(statement), today))
                                        .toList()
                        ))
                        .toList()
        );

        auditLogService.recordAdminView(adminPrincipalName, customer, AuditEventType.RECORD_VIEWED, AuditTargetType.CREDIT_HISTORY, customerReference, null);
        return creditHistory;
    }
}
