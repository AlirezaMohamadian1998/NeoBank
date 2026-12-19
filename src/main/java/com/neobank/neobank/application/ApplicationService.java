package com.neobank.neobank.application;

import com.neobank.neobank.admin.Admin;
import com.neobank.neobank.admin.AdminCredentials;
import com.neobank.neobank.admin.AdminRepository;
import com.neobank.neobank.application.dto.AdminApplicationResponse;
import com.neobank.neobank.application.dto.ApplicationResponse;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.creditaccount.CreditAccountProperties;
import com.neobank.neobank.creditaccount.CreditAccountService;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerNotFoundException;
import com.neobank.neobank.customer.CustomerRepository;
import com.neobank.neobank.loan.LoanService;
import com.neobank.neobank.outbox.AggregateType;
import com.neobank.neobank.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ApplicationService {

    private final ApplicationRepository applicationRepository;

    private final AuditLogService auditLogService;

    private final CustomerRepository customerRepository;

    private final CreditAccountProperties creditAccountProperties;

    private final AdminRepository adminRepository;

    private final LoanService loanService;

    private final CreditAccountService creditAccountService;

    private final OutboxService outboxService;

    private final Clock clock;

    @Transactional(readOnly = true)
    public Page<ApplicationResponse> getApplications(
            String email,
            Set<ApplicationKind> kinds,
            Set<ApplicationStatus> statuses,
            Pageable pageable
    ) {
        Instant now = clock.instant();
        Set<ApplicationKind> wantedKinds = kinds == null || kinds.isEmpty() ? EnumSet.allOf(ApplicationKind.class) : kinds;
        Set<ApplicationStatus> wantedStatuses = statuses == null || statuses.isEmpty() ? EnumSet.allOf(ApplicationStatus.class) : statuses;

        // The query orders newest first itself, so a client's sort is dropped
        return applicationRepository.findCustomerApplications(
                        email,
                        wantedKinds.stream().<Class<? extends Application>>map(ApplicationKind::getEntityClass).toList(),
                        wantedStatuses.stream().map(ApplicationStatus::name).toList(),
                        now,
                        PageRequest.of(pageable.getPageNumber(), pageable.getPageSize())
                )
                .map(application -> ApplicationMapper.toResponse(application, now));
    }

    @Transactional(readOnly = true)
    public ApplicationResponse getApplication(String applicationReference, String email) {
        Application application = applicationRepository.findByApplicationReferenceAndCustomer_Email(applicationReference, email)
                .orElseThrow(() -> new ApplicationNotFoundException("Application not found"));

        return ApplicationMapper.toResponse(application, clock.instant());
    }

    @Transactional
    public ApplicationResponse cancelApplication(String applicationReference, String email) {
        Application application = applicationRepository.findAndLockByApplicationReferenceAndCustomer_Email(applicationReference, email)
                .orElseThrow(() -> new ApplicationNotFoundException("Application not found"));

        Instant now = clock.instant();
        application.cancel(now);

        auditLogService.record(email, AuditEventType.APPLICATION_CANCELLED, AuditTargetType.APPLICATION, applicationReference);

        return ApplicationMapper.toResponse(application, now);
    }

    @Transactional
    public Page<AdminApplicationResponse> getApplicationsForAdmin(
            String adminPrincipalName,
            Set<ApplicationKind> kinds,
            Set<ApplicationStatus> statuses,
            @Nullable String customerReference,
            Pageable pageable
    ) {
        Customer customer = customerReference == null ? null : customerRepository.findByCustomerReference(customerReference)
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found"));

        Instant now = clock.instant();
        Set<ApplicationKind> wantedKinds = kinds == null || kinds.isEmpty() ? EnumSet.allOf(ApplicationKind.class) : kinds;
        Set<ApplicationStatus> wantedStatuses = statuses == null || statuses.isEmpty() ? EnumSet.of(ApplicationStatus.PENDING) : statuses;

        // The queue is oldest first, so a client's sort is dropped
        Page<AdminApplicationResponse> applications = applicationRepository.findApplicationsForAdmin(
                        customer == null ? null : customer.getId(),
                        wantedKinds.stream().<Class<? extends Application>>map(ApplicationKind::getEntityClass).toList(),
                        wantedStatuses.stream().map(ApplicationStatus::name).toList(),
                        now,
                        PageRequest.of(pageable.getPageNumber(), pageable.getPageSize())
                )
                .map(application -> toAdminResponse(application, now));

        auditLogService.recordAdminView(
                adminPrincipalName,
                customer,
                AuditEventType.RECORDS_SEARCHED,
                AuditTargetType.APPLICATION,
                null,
                Map.of("kinds", wantedKinds, "statuses", wantedStatuses)
        );

        return applications;
    }

    @Transactional
    public AdminApplicationResponse getApplicationForAdmin(String adminPrincipalName, String applicationReference) {
        Application application = applicationRepository.findByApplicationReference(applicationReference)
                .orElseThrow(() -> new ApplicationNotFoundException("Application not found"));

        AdminApplicationResponse response = toAdminResponse(application, clock.instant());

        auditLogService.recordAdminView(
                adminPrincipalName,
                application.getCustomer(),
                AuditEventType.RECORD_VIEWED,
                AuditTargetType.APPLICATION,
                applicationReference,
                null
        );

        return response;
    }

    @Transactional
    public AdminApplicationResponse declineApplication(String adminPrincipalName, String applicationReference, String reason) {
        Application application = applicationRepository.findAndLockByApplicationReference(applicationReference)
                .orElseThrow(() -> new ApplicationNotFoundException("Application not found"));

        Admin admin = adminRepository.findByEmail(AdminCredentials.emailOf(adminPrincipalName)).orElseThrow();

        Instant now = clock.instant();
        application.decline(admin, reason, false, now);

        recordDecision(adminPrincipalName, application);

        return toAdminResponse(application, now);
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
    public AdminApplicationResponse approveApplication(String adminPrincipalName, String applicationReference, @Nullable BigDecimal creditLimit) {
        Application application = applicationRepository.findAndLockByApplicationReference(applicationReference)
                .orElseThrow(() -> new ApplicationNotFoundException("Application not found"));

        Instant now = clock.instant();
        application.ensurePending(now);

        Admin admin = adminRepository.findByEmail(AdminCredentials.emailOf(adminPrincipalName)).orElseThrow();

        switch(application) {
            case LoanApplication loanApplication -> {
                if(creditLimit != null) {
                    throw new InvalidApplicationApprovalException("A Loan Application is approved without a credit limit");
                }

                loanService.approveLoanApplication(loanApplication, admin, now);
            }

            case CreditCardApplication creditCardApplication -> {
                if(creditLimit == null) {
                    throw new InvalidApplicationApprovalException("A Credit Card Application needs a credit limit to be approved");
                }

                creditAccountService.approveCreditCardApplication(creditCardApplication, admin, creditLimit, now);
            }
            case CreditLimitIncrease creditLimitIncrease -> {
                if(creditLimit == null) {
                    throw new InvalidApplicationApprovalException("A Credit Limit Increase needs a credit limit to be approved");
                }

                creditAccountService.approveCreditLimitIncrease(creditLimitIncrease, admin, creditLimit, now);
            }
            default -> throw new IllegalStateException("Unknown Application kind " + application.getKind());
        }

        recordDecision(adminPrincipalName, application);

        return toAdminResponse(application, now);
    }

    private AdminApplicationResponse toAdminResponse(Application application, Instant now) {
        BigDecimal suggestedCreditLimit = application instanceof CreditCardApplication creditCardApplication
                ? creditAccountProperties.getDefaultCreditLimit(creditCardApplication.getCurrency())
                : null;

        return ApplicationMapper.toAdminResponse(application, now, suggestedCreditLimit);
    }

    private void recordDecision(String adminPrincipalName, Application application) {
        boolean declined = application.getDeclineReason() != null;

        auditLogService.recordAdminAction(
                adminPrincipalName,
                application.getCustomer(),
                declined ? AuditEventType.APPLICATION_DECLINED : AuditEventType.APPLICATION_APPROVED,
                AuditTargetType.APPLICATION,
                application.getApplicationReference(),
                declined ? Map.of("reason", application.getDeclineReason(), "automatic", application.isDeclinedAutomatically()) : null
        );

        String reference = application.getApplicationReference();
        String email = application.getCustomer().getEmail();

        if(declined) {
            outboxService.record(AggregateType.APPLICATION, reference, ApplicationDeclined.TYPE, ApplicationDeclined.VERSION,
                    new ApplicationDeclined(reference, email, application.getKind(), application.getDeclineReason()));
            return;
        }

        ApplicationApproved approved = switch(application) {
            case LoanApplication loanApplication -> new ApplicationApproved(reference, email, ApplicationKind.LOAN,
                    loanApplication.getPrincipal(), loanApplication.getDisbursementAccount().getCurrency());
            case CreditCardApplication creditCardApplication -> new ApplicationApproved(reference, email, ApplicationKind.CREDIT_CARD,
                    creditCardApplication.getCreditCard().getCreditAccount().getCreditLimit(), creditCardApplication.getCurrency());
            case CreditLimitIncrease creditLimitIncrease -> new ApplicationApproved(reference, email, ApplicationKind.CREDIT_LIMIT_INCREASE,
                    creditLimitIncrease.getApprovedCreditLimit(), creditLimitIncrease.getCreditAccount().getCurrency());
            default -> throw new IllegalStateException("Unknown Application kind " + application.getKind());
        };

        outboxService.record(AggregateType.APPLICATION, reference, ApplicationApproved.TYPE, ApplicationApproved.VERSION, approved);
    }
}
