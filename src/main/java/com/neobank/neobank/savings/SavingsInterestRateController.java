package com.neobank.neobank.savings;

import com.neobank.neobank.savings.dto.SavingsInterestRateResponse;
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

    @GetMapping("/interest-rates")
    public ResponseEntity<List<SavingsInterestRateResponse>> getSavingsInterestRatesInForce() {
        return ResponseEntity.ok(savingsInterestService.getSavingsInterestRatesInForce());
    }
}
