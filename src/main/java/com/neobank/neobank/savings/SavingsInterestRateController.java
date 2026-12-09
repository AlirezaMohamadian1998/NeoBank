package com.neobank.neobank.savings;

import com.neobank.neobank.savings.dto.SavingsInterestRateResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Savings")
@RestController
@RequestMapping("/api/savings")
@RequiredArgsConstructor
public class SavingsInterestRateController {

    private final SavingsInterestService savingsInterestService;

    @Operation(
            summary = "List the Savings Interest rates in force",
            description = """
                    The Interest Rate Schedule in force today for each currency that has one. Savings Accounts earn Savings
                    Interest on each day's Daily Balance, the balance at the end of the day (UTC):

                    - A day whose Daily Balance is below the Minimum Balance earns nothing.
                    - Otherwise each Tier earns its annual rate on the part of the balance inside it, from its lower limit
                      up to the next Tier's lower limit. Each day earns 1/365 of that.
                    - Interest is paid monthly, on the day of the month the account was opened (at most the 28th).
                    """
    )
    @ApiResponse(responseCode = "200", description = "One schedule per currency.")
    @GetMapping("/interest-rates")
    public ResponseEntity<List<SavingsInterestRateResponse>> getSavingsInterestRatesInForce() {
        return ResponseEntity.ok(savingsInterestService.getSavingsInterestRatesInForce());
    }
}
