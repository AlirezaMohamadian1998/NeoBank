package com.neobank.neobank.loan;

import com.neobank.neobank.auth.SecurityConfig;
import com.neobank.neobank.loan.dto.LoanInstallmentResponse;
import com.neobank.neobank.loan.dto.LoanResponse;
import com.neobank.neobank.loan.dto.LoanSummaryResponse;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(LoanController.class)
@Import(SecurityConfig.class)
class LoanControllerTest {

    private static final String EMAIL = "customer@example.com";

    private static final String LOAN_REFERENCE = "a".repeat(32);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LoanService loanService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void getLoanReturnsTheLoanWithItsSchedule() throws Exception {
        given(loanService.getLoan(LOAN_REFERENCE, EMAIL)).willReturn(new LoanResponse(
                LOAN_REFERENCE,
                LoanStatus.ACTIVE,
                CurrencyCode.USD,
                new BigDecimal("10000.00"),
                new BigDecimal("0.1200"),
                12,
                new BigDecimal("888.49"),
                new BigDecimal("10000.00"),
                LocalDate.of(2026, 2, 15),
                new BigDecimal("888.49"),
                false,
                "12345678900987",
                "12345678900988",
                List.of(new LoanInstallmentResponse(
                        1,
                        LocalDate.of(2026, 2, 15),
                        new BigDecimal("788.49"),
                        new BigDecimal("100.00"),
                        new BigDecimal("888.49"),
                        LoanInstallmentStatus.SCHEDULED
                ))
        ));

        mockMvc.perform(get("/api/loans/{loanReference}", LOAN_REFERENCE)
                        .with(jwt().jwt(jwt -> jwt.subject(EMAIL))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loanReference").value(LOAN_REFERENCE))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.annualInterestRate").value(0.12))
                .andExpect(jsonPath("$.nextDueDate").value("2026-02-15"))
                .andExpect(jsonPath("$.disbursementAccountNumber").value("12345678900987"))
                .andExpect(jsonPath("$.repaymentAccountNumber").value("12345678900988"))
                .andExpect(jsonPath("$.installments[0].installmentNumber").value(1))
                .andExpect(jsonPath("$.installments[0].principalAmount").value(788.49))
                .andExpect(jsonPath("$.installments[0].interestAmount").value(100.00))
                .andExpect(jsonPath("$.installments[0].status").value("SCHEDULED"));
    }

    @Test
    void getLoanRejectsAnInvalidLoanReference() throws Exception {
        mockMvc.perform(get("/api/loans/{loanReference}", "not-a-reference")
                        .with(jwt().jwt(jwt -> jwt.subject(EMAIL))))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(loanService);
    }

    @Test
    void getLoansReturnsAPageOfSummaries() throws Exception {
        given(loanService.getLoans(eq(EMAIL), any(Pageable.class))).willReturn(new PageImpl<>(List.of(new LoanSummaryResponse(
                LOAN_REFERENCE,
                LoanStatus.ACTIVE,
                CurrencyCode.USD,
                new BigDecimal("10000.00"),
                new BigDecimal("0.1200"),
                12,
                new BigDecimal("888.49"),
                new BigDecimal("10000.00"),
                LocalDate.of(2026, 2, 15),
                new BigDecimal("888.49"),
                true
        ))));

        mockMvc.perform(get("/api/loans")
                        .with(jwt().jwt(jwt -> jwt.subject(EMAIL))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].loanReference").value(LOAN_REFERENCE))
                .andExpect(jsonPath("$.content[0].overdue").value(true))
                .andExpect(jsonPath("$.content[0].installments").doesNotExist())
                .andExpect(jsonPath("$.page.totalElements").value(1));
    }

    @Test
    void loansNeedAnAuthenticatedCustomer() throws Exception {
        mockMvc.perform(get("/api/loans"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/loans/{loanReference}", LOAN_REFERENCE))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(loanService);
    }
}
