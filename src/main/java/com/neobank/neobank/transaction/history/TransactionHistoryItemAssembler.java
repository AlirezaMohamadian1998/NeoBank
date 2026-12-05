package com.neobank.neobank.transaction.history;

import com.neobank.neobank.card.payment.CardAuthorization;
import com.neobank.neobank.card.payment.CardAuthorizationRepository;
import com.neobank.neobank.card.payment.CardPurchaseDetails;
import com.neobank.neobank.card.payment.CardPurchaseDetailsRepository;
import com.neobank.neobank.card.payment.CardRefundDetails;
import com.neobank.neobank.card.payment.CardRefundDetailsRepository;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.loan.LoanInstallmentRepository;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.LedgerEntryRepository;
import com.neobank.neobank.transaction.TransactionType;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryItem;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class TransactionHistoryItemAssembler {

    private final CardPurchaseDetailsRepository cardPurchaseDetailsRepository;

    private final CardAuthorizationRepository cardAuthorizationRepository;

    private final CardRefundDetailsRepository cardRefundDetailsRepository;

    private final LoanInstallmentRepository loanInstallmentRepository;

    private final LedgerEntryRepository ledgerEntryRepository;

    public Page<TransactionHistoryItem> toItems(
            Page<LedgerEntry> entries,
            Function<LedgerEntry, String> accountNumberOf
    ) {
        List<Long> cardPurchaseTransactionIds = entries.stream()
                .filter(entry -> entry.getBankTransaction().getTransactionType() == TransactionType.CARD_PURCHASE)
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

        Map<Long, Instant> authorizedAtByPurchaseTransactionId =
                cardPurchaseTransactionIds.isEmpty()
                        ? Map.of()
                        : cardAuthorizationRepository.findAllByPurchaseTransaction_IdIn(cardPurchaseTransactionIds)
                        .stream()
                        .collect(Collectors.toMap(
                                authorization -> authorization.getPurchaseTransaction().getId(),
                                CardAuthorization::getCreatedAt
                        ));

        List<Long> cardRefundTransactionIds = entries.stream()
                .filter(entry -> entry.getBankTransaction().getTransactionType() == TransactionType.CARD_REFUND)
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

        List<Long> loanRepaymentTransactionIds = entries.stream()
                .filter(entry -> entry.getBankTransaction().getTransactionType() == TransactionType.LOAN_REPAYMENT)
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

        List<LedgerEntry> transferEntries = entries.stream()
                .filter(entry -> entry.getBankTransaction().getTransactionType() == TransactionType.TRANSFER
                        || entry.getBankTransaction().getTransactionType() == TransactionType.ACCOUNT_CLOSING_PAYOUT)
                .toList();

        List<TransferParty> transferParties = transferEntries.isEmpty()
                ? List.of()
                : ledgerEntryRepository.findTransferParties(
                        transferEntries.stream().map(entry -> entry.getBankTransaction().getId()).toList()
                );

        // The counterparty is the party on the other side of the same transfer.
        Map<Long, String> counterpartyNamesByEntryId = new HashMap<>();

        transferEntries.forEach(entry -> transferParties.stream()
                .filter(party -> party.transactionId().equals(entry.getBankTransaction().getId())
                        && party.direction() != entry.getDirection())
                .findFirst()
                .ifPresent(party -> counterpartyNamesByEntryId.put(entry.getId(), party.fullName())));

        return entries.map(entry ->
                TransactionHistoryMapper.toResponse(
                        entry,
                        accountNumberOf.apply(entry),
                        cardPurchaseDetailsByTransactionId,
                        cardRefundDetailsByTransactionId,
                        loanInstallmentsByRepaymentTransactionId,
                        counterpartyNamesByEntryId,
                        authorizedAtByPurchaseTransactionId
                )
        );
    }
}
