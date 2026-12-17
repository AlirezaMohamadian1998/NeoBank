package com.neobank.neobank.application;

import com.neobank.neobank.application.dto.AdminApplicationResponse;
import com.neobank.neobank.application.dto.ApplicationApprovalRequest;
import com.neobank.neobank.application.dto.ApplicationDeclineRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.Set;

@Tag(name = "Admin applications", description = "For Admins only: the Applications customers send, to approve or decline. Each read is recorded in the Audit Log as a view or a search.")
@RestController
@RequestMapping("/api/admin/applications")
@RequiredArgsConstructor
public class AdminApplicationController {

    private final ApplicationService applicationService;

    @Operation(
            summary = "List Applications",
            description = "A page of Applications from every customer, oldest first, so the queue is worked in the order "
                    + "customers applied; 20 per page unless `size` says otherwise, and a `sort` parameter is ignored. Only "
                    + "`PENDING` ones unless `status` says otherwise."
    )
    @ApiResponse(responseCode = "200", description = "A page of Applications.")
    @ApiResponse(responseCode = "400", description = "An unknown `kind` or `status`, or the customer reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "No customer has `customerReference`.")
    @GetMapping
    public ResponseEntity<PagedModel<AdminApplicationResponse>> getApplications(
            Principal principal,

            @Parameter(description = "Only Applications of these kinds; repeat it for several. Left out, every kind is listed.")
            @RequestParam(required = false)
            Set<ApplicationKind> kind,

            @Parameter(description = "Only Applications in these statuses; repeat it for several, as in `?status=APPROVED&status=DECLINED`. "
                    + "Left out, only `PENDING` ones are listed.")
            @RequestParam(required = false)
            Set<ApplicationStatus> status,

            @Parameter(description = "Only the Applications of the customer with this 32-character reference.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
            @RequestParam(required = false)
            @Pattern(regexp = "[a-f0-9]{32}", message = "Customer reference must be 32 hexadecimal characters")
            String customerReference,

            @PageableDefault(size = 20)
            Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(
                applicationService.getApplicationsForAdmin(principal.getName(), kind, status, customerReference, pageable)
        ));
    }

    @Operation(
            summary = "Get an Application",
            description = "Any customer's Application, with what it asks for, who applied and, once decided, who decided it. "
                    + "A Credit Card Application also shows the bank's default Credit Limit for its currency."
    )
    @ApiResponse(responseCode = "200", description = "The Application.")
    @ApiResponse(responseCode = "400", description = "The Application reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "No Application has this reference.")
    @GetMapping("/{applicationReference}")
    public ResponseEntity<AdminApplicationResponse> getApplication(
            Principal principal,
            @Parameter(description = "The Application's 32-character reference.", example = "3c9e1f7a5b2d4e6f8a0c1b3d5e7f9a2b")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Application reference must be 32 hexadecimal characters")
            String applicationReference
    ) {
        return ResponseEntity.ok(applicationService.getApplicationForAdmin(principal.getName(), applicationReference));
    }

    @Operation(
            summary = "Decline an Application",
            description = "Declines a pending Application with a reason the customer sees. Nothing is opened or changed for the "
                    + "customer, who can apply again straight away."
    )
    @ApiResponse(responseCode = "200", description = "The Application, declined.")
    @ApiResponse(responseCode = "400", description = "The Application reference isn't 32 hexadecimal characters, or the reason is blank or longer than 500 characters.")
    @ApiResponse(responseCode = "404", description = "No Application has this reference.")
    @ApiResponse(responseCode = "409", description = "The Application is no longer pending: it was decided, cancelled or has expired.")
    @PostMapping("/{applicationReference}/decline")
    public ResponseEntity<AdminApplicationResponse> declineApplication(
            Principal principal,
            @Parameter(description = "The Application's 32-character reference.", example = "3c9e1f7a5b2d4e6f8a0c1b3d5e7f9a2b")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Application reference must be 32 hexadecimal characters")
            String applicationReference,

            @RequestBody
            @Valid
            ApplicationDeclineRequest request
    ) {
        return ResponseEntity.ok(applicationService.declineApplication(principal.getName(), applicationReference, request.reason()));
    }

    @Operation(
            summary = "Approve an Application",
            description = """
                    Approves a pending Application and carries it out at once.

                    - A Loan Application takes no body. The Loan is paid into the disbursement account, at the rate fixed
                      when applying, and its schedule starts today.
                    - A Credit Card Application needs `creditLimit`; `suggestedCreditLimit` in the Application is the bank's
                      default for the currency. The credit account opens with that limit and the rate fixed when applying,
                      with an `INACTIVE` card the customer activates.
                    - A Credit Limit Increase needs `creditLimit`: above the credit account's current limit and at most the
                      requested one. The new limit applies at once.

                    The accounts are checked again first. If one has been frozen or closed since the customer applied, the
                    bank declines the Application on its own instead: the response is still 200, with `status` `DECLINED`,
                    `declinedAutomatically` `true` and a `declineReason` the customer sees.
                    """
    )
    @ApiResponse(responseCode = "200", description = "The Application, approved, or declined by the bank when a check failed.")
    @ApiResponse(responseCode = "400", description = "The Application reference isn't 32 hexadecimal characters, or `creditLimit` is "
            + "missing for a Credit Card Application or a Credit Limit Increase, sent for a Loan Application, not a positive amount "
            + "with at most 2 decimals, or, for a Credit Limit Increase, not above the current limit or above the requested one. "
            + "The Application stays pending.")
    @ApiResponse(responseCode = "404", description = "No Application has this reference.")
    @ApiResponse(responseCode = "409", description = "The Application is no longer pending: it was decided, cancelled or has expired.")
    @PostMapping("/{applicationReference}/approve")
    public ResponseEntity<AdminApplicationResponse> approveApplication(
            Principal principal,

            @Parameter(description = "The Application's 32-character reference.", example = "3c9e1f7a5b2d4e6f8a0c1b3d5e7f9a2b")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Application reference must be 32 hexadecimal characters")
            String applicationReference,

            @RequestBody(required = false)
            @Valid
            ApplicationApprovalRequest request
    ) {
        return ResponseEntity.ok(applicationService.approveApplication(
                principal.getName(),
                applicationReference,
                request == null ? null : request.creditLimit()
        ));
    }
}
