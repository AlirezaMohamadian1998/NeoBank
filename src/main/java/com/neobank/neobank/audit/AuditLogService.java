package com.neobank.neobank.audit;

import com.neobank.neobank.admin.AdminCredentials;
import com.neobank.neobank.admin.AdminRepository;
import com.neobank.neobank.audit.dto.AuditEventFilter;
import com.neobank.neobank.audit.dto.AuditEventResponse;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerNotFoundException;
import com.neobank.neobank.customer.CustomerRepository;
import com.neobank.neobank.shared.email.EmailAddresses;
import jakarta.persistence.criteria.Predicate;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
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

    // An Admin's decision about a customer's record; details holds what was decided, such as a decline reason
    @Transactional
    public void recordAdminAction(
            String adminPrincipalName,
            Customer subjectCustomer,
            AuditEventType eventType,
            AuditTargetType targetType,
            String targetReference,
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
                        event.getUserAgent(),
                        null,
                        null,
                        null
                ));
    }

    @Transactional
    public Page<AuditEventResponse> getEvents(String adminPrincipalName, AuditEventFilter filter, Pageable pageable) {
        Customer customer = filter.customerReference() == null ? null : customerRepository.findByCustomerReference(filter.customerReference())
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found"));

        Specification<AuditEvent> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (customer != null) {
                predicates.add(cb.or(
                        cb.equal(cb.treat(root, CustomerAuditEvent.class).get("customer"), customer),
                        cb.equal(cb.treat(root, AdminAuditEvent.class).get("subjectCustomer"), customer)
                ));
            }
            if (filter.adminEmail() != null) {
                predicates.add(cb.equal(cb.treat(root, AdminAuditEvent.class).get("admin").get("email"), EmailAddresses.normalize(filter.adminEmail())));
            }
            if (filter.eventType() != null) {
                predicates.add(cb.equal(root.get("eventType"), filter.eventType()));
            }
            if (filter.dateFrom() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), filter.dateFrom()));
            }
            if (filter.dateTo() != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), filter.dateTo()));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        // Only page and size are taken from the request, so a client's sort is ignored
        Page<AuditEventResponse> events = auditEventRepository.findAll(
                spec,
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(Sort.Direction.DESC, "createdAt", "id"))
        ).map(event -> new AuditEventResponse(
                event.getCreatedAt(),
                event.getEventType(),
                event.getTargetType(),
                event.getTargetReference(),
                event.getDetails() == null ? null : objectMapper.readTree(event.getDetails()),
                event.getIp(),
                event.getUserAgent(),
                event instanceof CustomerAuditEvent customerEvent ? customerEvent.getCustomer().getCustomerReference() : null,
                event instanceof AdminAuditEvent adminEvent ? adminEvent.getAdmin().getEmail() : null,
                event instanceof AdminAuditEvent adminEvent && adminEvent.getSubjectCustomer() != null
                        ? adminEvent.getSubjectCustomer().getCustomerReference() : null
        ));

        recordAdminView(adminPrincipalName, customer, AuditEventType.RECORDS_SEARCHED, AuditTargetType.AUDIT_EVENT, null, filter);
        return events;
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
