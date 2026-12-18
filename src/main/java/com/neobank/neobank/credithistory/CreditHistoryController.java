package com.neobank.neobank.credithistory;

import com.neobank.neobank.credithistory.dto.CreditHistoryResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@Tag(name = "Admin customers")
@RestController
@RequestMapping("/api/admin/customers/{customerReference}/credit-history")
@RequiredArgsConstructor
public class CreditHistoryController {

    private final CreditHistoryService creditHistoryService;

    @Operation(
            summary = "Show a customer's Credit History",
            description = """
                    Every Loan and credit account the customer has had, open or closed, newest first, with counts of how each
                    was paid, to decide an Application with.

                    - A Loan's Installment is late when it was paid after its due date, or is still unpaid past it.
                    - A credit account's statements are counted by Statement Payment Outcome: Repayments and refunds from the
                      statement date through the due date decide it.
                    """
    )
    @ApiResponse(responseCode = "200", description = "The Credit History.")
    @ApiResponse(responseCode = "400", description = "The customer reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "No customer has this reference.")
    @GetMapping
    public ResponseEntity<CreditHistoryResponse> getCreditHistory(
            Principal principal,

            @Parameter(description = "The customer's 32-character reference.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Customer reference must be 32 hexadecimal characters")
            String customerReference
    ) {
        return ResponseEntity.ok(creditHistoryService.getCreditHistory(principal.getName(), customerReference));
    }
}
