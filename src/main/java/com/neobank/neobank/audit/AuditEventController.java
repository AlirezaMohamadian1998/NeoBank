package com.neobank.neobank.audit;

import com.neobank.neobank.audit.dto.AuditEventFilter;
import com.neobank.neobank.audit.dto.AuditEventResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@Tag(name = "Audit Log")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AuditEventController {

    private final AuditLogService auditLogService;

    @Operation(
            summary = "List the customer's Audit Log",
            description = "A page of what the customer did or tried to do: sign-ins and failed sign-ins, password changes, "
                    + "ended sessions, and changes to accounts, cards and Loans. Newest first, 20 per page unless `size` "
                    + "says otherwise; a `sort` parameter is ignored. Kept forever."
    )
    @ApiResponse(responseCode = "200", description = "A page of Audit Events.")
    @GetMapping("/customers/me/audit-events")
    public ResponseEntity<PagedModel<AuditEventResponse>> getAuditEvents(Principal principal, @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(new PagedModel<>(auditLogService.getCustomerEvents(principal.getName(), pageable)));
    }

    @Operation(
            summary = "Search the whole Audit Log",
            description = "For Admins only. A page of every customer's and every Admin's events, Admin views and searches included, "
                    + "newest first, 20 per page unless `size` says otherwise; a `sort` parameter is ignored. "
                    + "The search is itself recorded as an Admin event."
    )
    @ApiResponse(responseCode = "200", description = "A page of Audit Events.")
    @ApiResponse(responseCode = "400", description = "Invalid filter: a time in the future, `dateFrom` after `dateTo`, or a malformed customer reference.")
    @ApiResponse(responseCode = "404", description = "No customer has `customerReference`.")
    @GetMapping("/admin/audit-events")
    public ResponseEntity<PagedModel<AuditEventResponse>> searchAuditEvents(
            Principal principal,
            @Valid @ModelAttribute AuditEventFilter filter,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(auditLogService.getEvents(principal.getName(), filter, pageable)));
    }
}
