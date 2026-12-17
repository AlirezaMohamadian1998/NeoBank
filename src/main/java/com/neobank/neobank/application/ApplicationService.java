package com.neobank.neobank.application;

import com.neobank.neobank.application.dto.ApplicationResponse;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.audit.AuditTargetType;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ApplicationService {

    private final ApplicationRepository applicationRepository;

    private final AuditLogService auditLogService;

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
}
