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
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerNotFoundException;
import com.neobank.neobank.customer.CustomerRepository;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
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

        auditLogService.recordAdminAction(
                adminPrincipalName,
                application.getCustomer(),
                AuditEventType.APPLICATION_DECLINED,
                AuditTargetType.APPLICATION,
                applicationReference,
                Map.of("reason", application.getDeclineReason(), "automatic", false)
        );

        return toAdminResponse(application, now);
    }

    private AdminApplicationResponse toAdminResponse(Application application, Instant now) {
        BigDecimal suggestedCreditLimit = application instanceof CreditCardApplication creditCardApplication
                ? creditAccountProperties.getDefaultCreditLimit(creditCardApplication.getCurrency())
                : null;

        return ApplicationMapper.toAdminResponse(application, now, suggestedCreditLimit);
    }
}
