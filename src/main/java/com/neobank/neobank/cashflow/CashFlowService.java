package com.neobank.neobank.cashflow;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.account.MonthlyAccountTotals;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.cashflow.dto.AccountCashFlowResponse;
import com.neobank.neobank.cashflow.dto.MonthlyCashFlowResponse;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerNotFoundException;
import com.neobank.neobank.customer.CustomerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CashFlowService {

    private static final int PAST_MONTHS = 12;

    private final CustomerRepository customerRepository;

    private final AccountRepository accountRepository;

    private final AuditLogService auditLogService;

    private final Clock clock;

    @Transactional
    public List<AccountCashFlowResponse> getCashFlow(String adminPrincipalName, String customerReference) {
        Customer customer = customerRepository.findByCustomerReference(customerReference)
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found"));
        YearMonth thisMonth = YearMonth.now(clock);
        YearMonth firstMonth = thisMonth.minusMonths(PAST_MONTHS);

        Instant from = firstMonth.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();

        // Monthly sums, looked up by account id, then by month
        Map<Long, Map<String, MonthlyAccountTotals>> totalsByAccount = new HashMap<>();
        for(MonthlyAccountTotals row : accountRepository.findMonthlyTotals(customer.getId(), from)) {
            totalsByAccount.computeIfAbsent(row.getAccountId(), id -> new HashMap<>()).put(row.getMonth(), row);
        }

        List<AccountCashFlowResponse> cashFlow = new ArrayList<>();
        for(Account account : accountRepository.findAllByCustomer_EmailOrderByCreatedAtDesc(customer.getEmail())) {
            Map<String, MonthlyAccountTotals> totals = totalsByAccount.getOrDefault(account.getId(), Map.of());

            // Months before the account existed are left out: a 0.00 there would look like a month without income
            YearMonth openingMonth = YearMonth.from(account.getCreatedAt().atOffset(ZoneOffset.UTC));
            List<MonthlyCashFlowResponse> months = new ArrayList<>();
            for(YearMonth month = openingMonth.isAfter(firstMonth) ? openingMonth : firstMonth; !month.isAfter(thisMonth); month = month.plusMonths(1)) {
                MonthlyAccountTotals row = totals.get(month.toString());
                months.add(row == null
                        ? new MonthlyCashFlowResponse(month, new BigDecimal("0.00"), new BigDecimal("0.00"))
                        : new MonthlyCashFlowResponse(month, row.getMoneyIn(), row.getMoneyOut()));
            }

            cashFlow.add(new AccountCashFlowResponse(
                    account.getAccountNumber(),
                    account.getAccountType(),
                    account.getStatus(),
                    account.getCurrency(),
                    account.getBalance(),
                    months
            ));
        }

        auditLogService.recordAdminView(adminPrincipalName, customer, AuditEventType.RECORD_VIEWED, AuditTargetType.CASH_FLOW, customerReference, null);
        return cashFlow;
    }
}
