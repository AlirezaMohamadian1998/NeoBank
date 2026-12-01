package com.neobank.neobank.transaction.history;

import com.neobank.neobank.card.payment.CardPurchaseDetails;
import com.neobank.neobank.card.payment.CardPurchaseDetailsRepository;
import com.neobank.neobank.card.payment.CardRefundDetails;
import com.neobank.neobank.card.payment.CardRefundDetailsRepository;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.loan.LoanInstallmentRepository;
import com.neobank.neobank.loan.LoanRepository;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryItem;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class TransactionHistoryItemAssembler {

    private final CardPurchaseDetailsRepository cardPurchaseDetailsRepository;

    private final CardRefundDetailsRepository cardRefundDetailsRepository;

    private final LoanRepository loanRepository;

    private final LoanInstallmentRepository loanInstallmentRepository;

    public Page<TransactionHistoryItem> toItems(
            Page<LedgerEntry> entries,
            Function<LedgerEntry, String> accountNumberOf
    ) {
        List<Long> cardPurchaseTransactionIds = entries.stream()
                .filter(TransactionHistoryMapper::isCardPurchasePayerEntry)
                .map(entry -> entry.getBankTransaction().getId())
                .toList();

        Map<Long, CardPurchaseDetails> cardPurchaseDetailsByTransactionId =
                cardPurchaseTransactionIds.isEmpty()
                        ? Map.of()
                        : cardPurchaseDetailsRepository.findAllByBankTransaction_IdIn(cardPurchaseTransactionIds)
                        .stream()
                        .collect(Collectors.toMap(
                                details -> details.getBankTransaction().getId(),
                                details -> details
                        ));

        List<Long> cardRefundTransactionIds = entries.stream()
                .filter(TransactionHistoryMapper::isCardRefundReceiverEntry)
                .map(entry -> entry.getBankTransaction().getId())
                .toList();

        Map<Long, CardRefundDetails> cardRefundDetailsByTransactionId =
                cardRefundTransactionIds.isEmpty()
                        ? Map.of()
                        : cardRefundDetailsRepository.findAllByBankTransaction_IdIn(cardRefundTransactionIds)
                        .stream()
                        .collect(Collectors.toMap(
                                details -> details.getBankTransaction().getId(),
                                details -> details
                        ));

        List<Long> loanDisbursementTransactionIds = entries.stream()
                .filter(TransactionHistoryMapper::isLoanDisbursementReceiverEntry)
                .map(entry -> entry.getBankTransaction().getId())
                .toList();

        Map<Long, Loan> loansByDisbursementTransactionId =
                loanDisbursementTransactionIds.isEmpty()
                        ? Map.of()
                        : loanRepository.findAllByDisbursementTransaction_IdIn(loanDisbursementTransactionIds)
                        .stream()
                        .collect(Collectors.toMap(
                                loan -> loan.getDisbursementTransaction().getId(),
                                loan -> loan
                        ));

        List<Long> loanRepaymentTransactionIds = entries.stream()
                .filter(TransactionHistoryMapper::isLoanRepaymentPayerEntry)
                .map(entry -> entry.getBankTransaction().getId())
                .toList();

        Map<Long, LoanInstallment> loanInstallmentsByRepaymentTransactionId =
                loanRepaymentTransactionIds.isEmpty()
                        ? Map.of()
                        : loanInstallmentRepository.findAllByRepaymentTransaction_IdIn(loanRepaymentTransactionIds)
                        .stream()
                        .collect(Collectors.toMap(
                                installment -> installment.getRepaymentTransaction().getId(),
                                installment -> installment
                        ));

        List<Long> loanPayoffTransactionIds = entries.stream()
                .filter(TransactionHistoryMapper::isLoanPayoffPayerEntry)
                .map(entry -> entry.getBankTransaction().getId())
                .toList();

        Map<Long, Loan> loansByPayoffTransactionId =
                loanPayoffTransactionIds.isEmpty()
                        ? Map.of()
                        : loanRepository.findAllByPayoffTransaction_IdIn(loanPayoffTransactionIds)
                        .stream()
                        .collect(Collectors.toMap(
                                loan -> loan.getPayoffTransaction().getId(),
                                loan -> loan
                        ));

        return entries.map(entry ->
                TransactionHistoryMapper.toResponse(
                        entry,
                        accountNumberOf.apply(entry),
                        cardPurchaseDetailsByTransactionId,
                        cardRefundDetailsByTransactionId,
                        loansByDisbursementTransactionId,
                        loanInstallmentsByRepaymentTransactionId,
                        loansByPayoffTransactionId
                )
        );
    }
}
