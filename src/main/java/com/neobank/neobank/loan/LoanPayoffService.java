package com.neobank.neobank.loan;

import com.neobank.neobank.loan.dto.LoanPayoffQuoteResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LoanPayoffService {

    private final LoanRepository loanRepository;

    private final LoanPayoffQuoteCache loanPayoffQuoteCache;

    private final LoanProperties loanProperties;

    private final Clock clock;

    @Transactional(readOnly = true)
    public LoanPayoffQuoteResponse quotePayoff(String loanReference, String customerEmail) {
        Loan loan = loanRepository.findByLoanReferenceAndCustomer_EmailIgnoreCase(loanReference, customerEmail)
                .orElseThrow(() -> new LoanNotFoundException("Loan not found"));

        if(loan.getStatus() == LoanStatus.PAID_OFF) {
            throw new LoanPaidOffException("A paid off loan cannot be paid off again");
        }

        LocalDate today = LocalDate.now(clock);

        BigDecimal overdueAmount = BigDecimal.ZERO.setScale(2);
        BigDecimal lateFees = BigDecimal.ZERO.setScale(2);
        BigDecimal penaltyInterest = BigDecimal.ZERO.setScale(2);
        BigDecimal currentInstallmentAmount = BigDecimal.ZERO.setScale(2);
        BigDecimal remainingPrincipalAfterInstallments = loan.getOutstandingPrincipal();

        for(LoanInstallment installment : loan.getUnpaidInstallmentsDueBy(loan.getNextScheduledDueDate(today))) {
            if(!installment.getDueDate().isBefore(today)) {
                currentInstallmentAmount = installment.getAmount();
            } else {
                overdueAmount = overdueAmount.add(installment.getAmount());
            }

            lateFees = lateFees.add(installment.getLateFee(
                    today,
                    loanProperties.lateFeeGraceDays(),
                    loanProperties.getLateFee(loan.getCurrency())
            ));
            penaltyInterest = penaltyInterest.add(installment.getPenaltyInterest(today, loanProperties.penaltyInterestMargin()));
            remainingPrincipalAfterInstallments = remainingPrincipalAfterInstallments.subtract(installment.getPrincipalAmount());
        }

        BigDecimal payoffAmount = overdueAmount
                .add(lateFees)
                .add(penaltyInterest)
                .add(currentInstallmentAmount)
                .add(remainingPrincipalAfterInstallments);

        LoanPayoffQuote quote = new LoanPayoffQuote(
                UUID.randomUUID().toString(),
                loanReference,
                payoffAmount,
                loan.getLedgerAccount().getVersion(),
                today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()
        );

        loanPayoffQuoteCache.put(customerEmail, quote);

        return new LoanPayoffQuoteResponse(
                quote.quoteId(),
                loanReference,
                loan.getCurrency(),
                overdueAmount,
                lateFees,
                penaltyInterest,
                currentInstallmentAmount,
                remainingPrincipalAfterInstallments,
                payoffAmount,
                quote.expiresAt()
        );
    }
}
