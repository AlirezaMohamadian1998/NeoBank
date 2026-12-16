package com.neobank.neobank.audit;

import com.neobank.neobank.audit.dto.AuditEventResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@Tag(name = "Audit Log")
@RestController
@RequestMapping("/api/customers/me/audit-events")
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
    @GetMapping
    public ResponseEntity<PagedModel<AuditEventResponse>> getAuditEvents(Principal principal, @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(new PagedModel<>(auditLogService.getCustomerEvents(principal.getName(), pageable)));
    }
}
