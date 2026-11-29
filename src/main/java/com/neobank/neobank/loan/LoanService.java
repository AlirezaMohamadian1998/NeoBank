package com.neobank.neobank.loan;

import com.neobank.neobank.loan.dto.LoanResponse;
import com.neobank.neobank.loan.dto.LoanSummaryResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;

@Service
@RequiredArgsConstructor
public class LoanService {

    private final LoanRepository loanRepository;

    private final Clock clock;

    @Transactional(readOnly = true)
    public LoanResponse getLoan(String loanReference, String email) {
        Loan loan = loanRepository.findByLoanReferenceAndCustomer_EmailIgnoreCase(loanReference, email)
                .orElseThrow(() -> new LoanNotFoundException("Loan not found"));

        return LoanMapper.toResponse(loan, LocalDate.now(clock));
    }

    @Transactional(readOnly = true)
    public Page<LoanSummaryResponse> getLoans(String email, Pageable pageable) {
        LocalDate today = LocalDate.now(clock);

        return loanRepository.findAllByCustomer_EmailIgnoreCaseOrderByCreatedAtDescIdDesc(email, pageable)
                .map(loan -> LoanMapper.toSummaryResponse(loan, today));
    }
}
