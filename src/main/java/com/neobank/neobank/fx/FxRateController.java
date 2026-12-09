package com.neobank.neobank.fx;

import com.neobank.neobank.fx.dto.FxRateLockResponse;
import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@Tag(name = "FX")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/fx/rate-locks")
public class FxRateController {

    private final FxRateService fxRateService;

    @Operation(
            summary = "Lock an FX rate",
            description = """
                    Fixes today's exchange rates from `base` to every supported currency for
                    ${fx.rate-lock.duration}, so a cross-currency transaction converts at a rate the customer saw first.
                    Send its `lockId` with a deposit, withdrawal, transfer, account closing, or credit card Repayment,
                    Payout or Payoff that converts money. `base` must be the request's `currency` for a deposit,
                    withdrawal or transfer, the closing account's currency, or the credit card's currency. A lock is used
                    once and only by the customer who made it.

                    Card payments and refunds don't take a lock; they convert at the current rate.
                    """
    )
    @ApiResponse(responseCode = "200", description = "The lock.")
    @ApiResponse(responseCode = "400", description = "`base` is missing or not a supported currency.")
    @ApiResponse(responseCode = "503", description = "The exchange rate provider is unavailable or its rates are out of date.")
    @PostMapping
    public ResponseEntity<FxRateLockResponse> createRateLock(
            @Parameter(description = "The currency the rates convert from.", example = "USD") @RequestParam(name = "base") CurrencyCode baseCurrency,
            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.OK).body(fxRateService.createRateLock(baseCurrency, principal.getName()));
    }
}
