package com.neobank.neobank.fx;

import com.neobank.neobank.fx.dto.FxRateLockResponse;
import com.neobank.neobank.shared.money.CurrencyCode;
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

    @PostMapping
    public ResponseEntity<FxRateLockResponse> createRateLock(
            @RequestParam(name = "base") CurrencyCode baseCurrency,
            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.OK).body(fxRateService.createRateLock(baseCurrency, principal.getName()));
    }
}
