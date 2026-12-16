package com.neobank.neobank.audit;

import com.neobank.neobank.admin.AdminCredentials;
import com.neobank.neobank.admin.AdminRepository;
import com.neobank.neobank.audit.dto.AuditEventResponse;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerRepository;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class AuditLogService {

    private static final int MAX_USER_AGENT_LENGTH = 512;

    private final AuditEventRepository auditEventRepository;
    private final CustomerRepository customerRepository;
    private final AdminRepository adminRepository;
    private final Clock clock;
    private final ObjectMapper objectMapper;

    // Joins the caller's transaction, so an action that rolls back leaves no event.
    // An unknown principal records nothing, so made-up emails can't fill the log.
    @Transactional
    public void record(
            String principalName,
            AuditEventType eventType,
            @Nullable AuditTargetType targetType,
            @Nullable String targetReference
    ) {
        save(principalName, eventType, targetType, targetReference, null, null);
    }

    // Keeps what the record was before and after, as {"from": ..., "to": ...}
    @Transactional
    public void recordChange(
            String principalName,
            AuditEventType eventType,
            AuditTargetType targetType,
            String targetReference,
            Object from,
            Object to
    ) {
        save(principalName, eventType, targetType, targetReference, objectMapper.writeValueAsString(Map.of("from", from, "to", to)), null);
    }

    // details holds what the Admin asked for, such as a search's query or a list's filter
    @Transactional
    public void recordAdminView(
            String adminPrincipalName,
            @Nullable Customer subjectCustomer,
            AuditEventType eventType,
            AuditTargetType targetType,
            @Nullable String targetReference,
            @Nullable Object details
    ) {
        save(
                adminPrincipalName,
                eventType,
                targetType,
                targetReference,
                details == null ? null : objectMapper.writeValueAsString(details),
                subjectCustomer
        );
    }

    // Only the Customer's own actions: what Admins do or view never shows here
    @Transactional(readOnly = true)
    public Page<AuditEventResponse> getCustomerEvents(String email, Pageable pageable) {
        // The order is fixed, so a client's sort is dropped instead of added to it
        return auditEventRepository.findCustomerEventsNewestFirst(email, PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()))
                .map(event -> new AuditEventResponse(
                        event.getCreatedAt(),
                        event.getEventType(),
                        event.getTargetType(),
                        event.getTargetReference(),
                        event.getDetails() == null ? null : objectMapper.readTree(event.getDetails()),
                        event.getIp(),
                        event.getUserAgent()
                ));
    }

    private void save(
            String principalName,
            AuditEventType eventType,
            @Nullable AuditTargetType targetType,
            @Nullable String targetReference,
            @Nullable String details,
            @Nullable Customer subjectCustomer
    ) {
        // Empty outside a web request, such as in a scheduled job
        Optional<HttpServletRequest> request = RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? Optional.of(attributes.getRequest())
                : Optional.empty();
        // shortcut: getRemoteAddr is the proxy's address behind a load balancer, like the IP rate limit.
        // Read X-Forwarded-For from a trusted proxy once there is one
        String ip = request.map(HttpServletRequest::getRemoteAddr).orElse(null);
        String userAgent = request.map(r -> r.getHeader(HttpHeaders.USER_AGENT))
                .map(agent -> agent.length() <= MAX_USER_AGENT_LENGTH ? agent : agent.substring(0, MAX_USER_AGENT_LENGTH))
                .orElse(null);

        if (AdminCredentials.isAdminPrincipal(principalName)) {
            adminRepository.findByEmail(AdminCredentials.emailOf(principalName))
                    .map(admin -> AdminAuditEvent.createNew(admin, subjectCustomer, eventType, targetType, targetReference, details, ip, userAgent, clock.instant()))
                    .ifPresent(auditEventRepository::save);
        } else {
            customerRepository.findByEmail(principalName)
                    .map(customer -> CustomerAuditEvent.createNew(customer, eventType, targetType, targetReference, details, ip, userAgent, clock.instant()))
                    .ifPresent(auditEventRepository::save);
        }
    }
}
