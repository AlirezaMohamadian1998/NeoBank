package com.neobank.neobank.loan;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountNotFoundException;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.application.Application;
import com.neobank.neobank.application.ApplicationAlreadyPendingException;
import com.neobank.neobank.application.ApplicationMapper;
import com.neobank.neobank.application.ApplicationProperties;
import com.neobank.neobank.application.ApplicationRepository;
import com.neobank.neobank.application.LoanApplication;
import com.neobank.neobank.application.dto.ApplicationResponse;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerNotFoundException;
import com.neobank.neobank.customer.CustomerRepository;
import com.neobank.neobank.idempotency.IdempotencyKeyRaceException;
import com.neobank.neobank.idempotency.IdempotencyRecord;
import com.neobank.neobank.idempotency.IdempotencyResultNotFoundException;
import com.neobank.neobank.idempotency.IdempotencyService;
import com.neobank.neobank.idempotency.RequestHasher;
import com.neobank.neobank.ledger.LedgerAccountRepository;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.loan.dto.LoanInstallmentResponse;
import com.neobank.neobank.loan.dto.LoanPreviewResponse;
import com.neobank.neobank.loan.dto.LoanRepaymentAccountChangeRequest;
import com.neobank.neobank.loan.dto.LoanResponse;
import com.neobank.neobank.loan.dto.LoanSummaryResponse;
import com.neobank.neobank.loan.dto.LoanTermsResponse;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.BankTransactionRepository;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.TransactionType;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class LoanService {

    private final LoanRepository loanRepository;

    private final LoanInstallmentRepository loanInstallmentRepository;

    private final CustomerRepository customerRepository;

    private final AccountRepository accountRepository;

    private final LedgerAccountRepository ledgerAccountRepository;

    private final BankTransactionRepository bankTransactionRepository;

    private final LedgerPostingService ledgerPostingService;

    private final IdempotencyService idempotencyService;

    private final RequestHasher requestHasher;

    private final ReferenceGenerator referenceGenerator;

    private final LoanProperties loanProperties;

    private final Clock clock;

    private final AuditLogService auditLogService;

    private final ApplicationRepository applicationRepository;

    private final ApplicationProperties applicationProperties;

    @Transactional
    @Retryable(
            maxRetries = 4,
            delay = 200,
            multiplier = 2,
            maxDelay = 4000,
            jitter = 50,
            includes = {
                    ConcurrencyFailureException.class,
                    IdempotencyKeyRaceException.class
            }
    )
    public LoanResponse applyForLoan(LoanApplicationRequest request, String customerEmail, String idempotencyKey) {
        IdempotencyService.requireValidKey(idempotencyKey);

        // The lock must be the first query, so a parallel application's committed loan is visible to the checks below.
        Customer customer = customerRepository.findAndLockByEmail(customerEmail)
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found"));

        LocalDate today = LocalDate.now(clock);

        String requestHash = requestHasher.hashRequest(String.join(
                "|",
                "LOAN_APPLICATION",
                request.principal().setScale(2, RoundingMode.UNNECESSARY).toPlainString(),
                request.termMonths().toString(),
                request.disbursementAccountNumber(),
                request.repaymentAccountNumber()
        ));

        Optional<IdempotencyRecord> existingIdempotencyRecord =
                idempotencyService.findAndValidateRecord(idempotencyKey, customerEmail, requestHash);

        if(existingIdempotencyRecord.isPresent()) {
            Loan existingLoan = loanRepository
                    .findByLoanReferenceAndCustomer_Email(existingIdempotencyRecord.get().getResultReference(), customerEmail)
                    .orElseThrow(() -> new IdempotencyResultNotFoundException("Idempotency result not found"));

            return LoanMapper.toResponse(existingLoan, today, loanProperties);
        }

        Account disbursementAccount = findOwnedCurrentAccount(request.disbursementAccountNumber(), customerEmail);
        Account repaymentAccount = findOwnedCurrentAccount(request.repaymentAccountNumber(), customerEmail);

        CurrencyCode currency = disbursementAccount.getCurrency();

        if(repaymentAccount.getCurrency() != currency) {
            throw new InvalidLoanApplicationException("Disbursement and repayment accounts must use the same currency");
        }

        int termMonths = request.termMonths();

        ensureWithinLoanLimits(currency, request.principal(), termMonths);

        if(loanRepository.countByCustomerAndLedgerAccount_Status(customer, LedgerAccountStatus.ACTIVE) >= loanProperties.maxActiveLoans()) {
            throw new LoanLimitReachedException("A customer can have at most " + loanProperties.maxActiveLoans() + " active loans");
        }

        if(loanRepository.hasOverdueInstallment(customer, today)) {
            throw new LoanOverdueException("A new loan cannot be taken while an installment is overdue");
        }

        Loan loan = loanRepository.save(Loan.createNew(
                referenceGenerator.generate(),
                referenceGenerator.generate(),
                customer,
                disbursementAccount,
                repaymentAccount,
                request.principal(),
                loanProperties.getAnnualInterestRate(currency, termMonths),
                termMonths,
                today
        ));

        BankTransaction disbursementTransaction = BankTransaction.createNew(
                loan.getPrincipal(),
                currency,
                TransactionType.LOAN_DISBURSEMENT,
                referenceGenerator.generate(),
                null
        );

        ledgerPostingService.post(disbursementTransaction, loan.getLedgerAccount(), EntryDirection.DEBIT, loan.getPrincipal());
        ledgerPostingService.post(disbursementTransaction, disbursementAccount.getLedgerAccount(), EntryDirection.CREDIT, loan.getPrincipal());

        disbursementTransaction.complete();

        loan.recordDisbursement(bankTransactionRepository.save(disbursementTransaction));

        idempotencyService.save(IdempotencyRecord.createNew(
                idempotencyKey,
                requestHash,
                customer,
                loan.getLoanReference()
        ));

        return LoanMapper.toResponse(loan, today, loanProperties);
    }

    @Transactional
    @Retryable(
            maxRetries = 4,
            delay = 200,
            multiplier = 2,
            maxDelay = 4000,
            jitter = 50,
            includes = {
                    ConcurrencyFailureException.class,
                    IdempotencyKeyRaceException.class
            }
    )
    public ApplicationResponse submitLoanApplication(LoanApplicationRequest request, String email, String idempotencyKey) {
        IdempotencyService.requireValidKey(idempotencyKey);

        // The lock must be the first query, so a parallel Application's committed row is visible to the pending check below.
        Customer customer = customerRepository.findAndLockByEmail(email)
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found"));

        Instant now = clock.instant();

        String requestHash = requestHasher.hashRequest(String.join(
                "|",
                "SUBMIT_LOAN_APPLICATION",
                request.principal().setScale(2, RoundingMode.UNNECESSARY).toPlainString(),
                request.termMonths().toString(),
                request.disbursementAccountNumber(),
                request.repaymentAccountNumber()
        ));

        Optional<IdempotencyRecord> existingIdempotencyRecord =
                idempotencyService.findAndValidateRecord(idempotencyKey, email, requestHash);

        if(existingIdempotencyRecord.isPresent()) {
            Application existingApplication = applicationRepository
                    .findByApplicationReferenceAndCustomer_Email(existingIdempotencyRecord.get().getResultReference(), email)
                    .orElseThrow(() -> new IdempotencyResultNotFoundException("Idempotency result not found"));

            return ApplicationMapper.toResponse(existingApplication, now);
        }

        if(applicationRepository.hasPendingApplication(customer, LoanApplication.class, now)) {
            throw new ApplicationAlreadyPendingException("A Loan Application is already pending");
        }

        Account disbursementAccount = findOwnedCurrentAccount(request.disbursementAccountNumber(), email);
        Account repaymentAccount = findOwnedCurrentAccount(request.repaymentAccountNumber(), email);

        CurrencyCode currency = disbursementAccount.getCurrency();

        if(repaymentAccount.getCurrency() != currency) {
            throw new InvalidLoanApplicationException("Disbursement and repayment accounts must use the same currency");
        }

        int termMonths = request.termMonths();

        ensureWithinLoanLimits(currency, request.principal(), termMonths);

        LoanApplication application = applicationRepository.save(LoanApplication.createNew(
                referenceGenerator.generate(),
                customer,
                disbursementAccount,
                repaymentAccount,
                request.principal(),
                termMonths,
                loanProperties.getAnnualInterestRate(currency, termMonths),
                now,
                applicationProperties.validity()
        ));

        idempotencyService.save(IdempotencyRecord.createNew(
                idempotencyKey,
                requestHash,
                customer,
                application.getApplicationReference()
        ));

        auditLogService.record(email, AuditEventType.APPLICATION_SUBMITTED, AuditTargetType.APPLICATION, application.getApplicationReference());

        return ApplicationMapper.toResponse(application, now);
    }

    @Transactional
    public LoanResponse changeRepaymentAccount(String loanReference, LoanRepaymentAccountChangeRequest request, String email) {
        Loan loan = loanRepository.findByLoanReferenceAndCustomer_Email(loanReference, email)
                .orElseThrow(() -> new LoanNotFoundException("Loan not found"));

        Account newRepaymentAccount = findOwnedAccountForShare(request.accountNumber(), email);

        String oldAccountNumber = loan.getRepaymentAccount().getAccountNumber();
        loan.changeRepaymentAccount(newRepaymentAccount);
        auditLogService.recordChange(
                email,
                AuditEventType.LOAN_REPAYMENT_ACCOUNT_CHANGED,
                AuditTargetType.LOAN,
                loanReference,
                oldAccountNumber,
                newRepaymentAccount.getAccountNumber()
        );

        return LoanMapper.toResponse(loan, LocalDate.now(clock), loanProperties);
    }

    @Transactional(readOnly = true)
    public LoanResponse getLoan(String loanReference, String email) {
        Loan loan = loanRepository.findByLoanReferenceAndCustomer_Email(loanReference, email)
                .orElseThrow(() -> new LoanNotFoundException("Loan not found"));

        return LoanMapper.toResponse(loan, LocalDate.now(clock), loanProperties);
    }

    @Transactional(readOnly = true)
    public Page<LoanInstallmentResponse> getInstallments(String loanReference, String email, Pageable pageable) {
        if(!loanRepository.existsByLoanReferenceAndCustomer_Email(loanReference, email)) {
            throw new LoanNotFoundException("Loan not found");
        }

        LocalDate today = LocalDate.now(clock);

        return loanInstallmentRepository.findByLoan_LoanReferenceOrderByInstallmentNumber(loanReference, pageable)
                .map(installment -> LoanMapper.toInstallmentResponse(
                        installment,
                        today,
                        installment.getLateFee(today, loanProperties),
                        installment.getPenaltyInterest(today, loanProperties)
                ));
    }

    public LoanPreviewResponse previewLoan(CurrencyCode currency, BigDecimal principal, int termMonths) {
        ensureWithinLoanLimits(currency, principal, termMonths);

        BigDecimal scaledPrincipal = principal.setScale(2, RoundingMode.UNNECESSARY);
        BigDecimal annualInterestRate = loanProperties.getAnnualInterestRate(currency, termMonths);

        return LoanMapper.toPreviewResponse(
                currency,
                scaledPrincipal,
                annualInterestRate,
                Loan.amortize(scaledPrincipal, annualInterestRate, termMonths)
        );
    }

    public LoanTermsResponse getTerms() {
        return LoanMapper.toTermsResponse(loanProperties);
    }

    @Transactional(readOnly = true)
    public Page<LoanSummaryResponse> getLoans(String email, Pageable pageable) {
        LocalDate today = LocalDate.now(clock);

        return loanRepository.findAllByCustomer_EmailOrderByCreatedAtDescIdDesc(email, pageable)
                .map(loan -> LoanMapper.toSummaryResponse(loan, today));
    }

    private void ensureWithinLoanLimits(CurrencyCode currency, BigDecimal principal, int termMonths) {
        if(termMonths < loanProperties.minTermMonths() || termMonths > loanProperties.maxTermMonths()) {
            throw new InvalidLoanApplicationException(
                    "Term must be between " + loanProperties.minTermMonths() + " and " + loanProperties.maxTermMonths() + " months"
            );
        }

        BigDecimal minPrincipal = loanProperties.getMinPrincipal(currency);
        BigDecimal maxPrincipal = loanProperties.getMaxPrincipal(currency);

        if(principal.compareTo(minPrincipal) < 0 || principal.compareTo(maxPrincipal) > 0) {
            throw new InvalidLoanApplicationException(
                    "Principal must be between " + minPrincipal.toPlainString() + " and " + maxPrincipal.toPlainString() + " " + currency
            );
        }
    }

    private Account findOwnedCurrentAccount(String accountNumber, String customerEmail) {
        Account account = findOwnedAccountForShare(accountNumber, customerEmail);

        if(account.getAccountType() != AccountType.CURRENT) {
            throw new InvalidLoanApplicationException("Loans can only be paid out to and repaid from a current account");
        }

        // a frozen account can't take a new loan, even as the account it's paid out to
        account.getLedgerAccount().ensureCanDebit();

        return account;
    }

    // closing locks the account row for update, so this waits for a parallel closing and then sees it;
    // the ledger is read with a lock too, so its status is the committed one, not this transaction's snapshot
    private Account findOwnedAccountForShare(String accountNumber, String customerEmail) {
        Account account = accountRepository.findForShareByAccountNumberAndCustomer_Email(accountNumber, customerEmail)
                .orElseThrow(AccountNotFoundException::new);

        ledgerAccountRepository.findForShareById(account.getLedgerAccount().getId()).orElseThrow();

        return account;
    }
}
