package com.neobank.neobank.transaction.detail;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.card.payment.CardPurchaseDetails;
import com.neobank.neobank.card.payment.CardPurchaseDetailsRepository;
import com.neobank.neobank.card.payment.CardRefundDetails;
import com.neobank.neobank.card.payment.CardRefundDetailsRepository;
import com.neobank.neobank.creditaccount.CreditAccountRepository;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.BankTransactionRepository;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.detail.dto.CardPurchaseDetail;
import com.neobank.neobank.transaction.detail.dto.CardRefundDetail;
import com.neobank.neobank.transaction.detail.dto.CardSaleDetail;
import com.neobank.neobank.transaction.detail.dto.CounterpartyResponse;
import com.neobank.neobank.transaction.detail.dto.SaleRefundDetail;
import com.neobank.neobank.transaction.detail.dto.TransactionDetail;
import com.neobank.neobank.transaction.detail.dto.TransactionDetailResponse;
import com.neobank.neobank.transaction.detail.dto.TransactionEntryResponse;
import com.neobank.neobank.transaction.detail.dto.TransactionSummary;
import com.neobank.neobank.transaction.detail.dto.TransferDetail;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class TransactionDetailService {

    private final BankTransactionRepository bankTransactionRepository;

    private final AccountRepository accountRepository;

    private final CreditAccountRepository creditAccountRepository;

    private final CardPurchaseDetailsRepository cardPurchaseDetailsRepository;

    private final CardRefundDetailsRepository cardRefundDetailsRepository;

    @Transactional(readOnly = true)
    public TransactionDetailResponse getTransaction(String transactionReference, String customerEmail) {
        BankTransaction transaction = bankTransactionRepository.findByReference(transactionReference)
                .orElseThrow(() -> new TransactionNotFoundException("Transaction not found"));

        List<Long> ledgerAccountIds = transaction.getEntries().stream()
                .map(entry -> entry.getLedgerAccount().getId())
                .toList();

        Map<Long, String> accountNumbersByLedgerAccountId = new HashMap<>();

        accountRepository.findAllByLedgerAccount_IdInAndCustomer_EmailIgnoreCase(ledgerAccountIds, customerEmail)
                .forEach(account -> accountNumbersByLedgerAccountId.put(account.getLedgerAccount().getId(), account.getAccountNumber()));

        creditAccountRepository.findAllByLedgerAccount_IdInAndCustomer_EmailIgnoreCase(ledgerAccountIds, customerEmail)
                .forEach(creditAccount -> accountNumbersByLedgerAccountId.put(creditAccount.getLedgerAccount().getId(), creditAccount.getAccountNumber()));

        List<TransactionEntryResponse> entries = transaction.getEntries().stream()
                .filter(entry -> accountNumbersByLedgerAccountId.containsKey(entry.getLedgerAccount().getId()))
                .sorted(Comparator.comparing(LedgerEntry::getId))
                .map(entry -> TransactionDetailMapper.toEntryResponse(entry, accountNumbersByLedgerAccountId.get(entry.getLedgerAccount().getId())))
                .toList();

        // Someone else's transaction answers like an unknown one, so references can't be probed.
        if(entries.isEmpty()) {
            throw new TransactionNotFoundException("Transaction not found");
        }

        TransactionSummary summary = TransactionDetailMapper.toSummary(transaction, entries);

        return switch(transaction.getTransactionType()) {
            case TRANSFER -> {
                LedgerEntry debitEntry = transaction.getEntry(EntryDirection.DEBIT);

                // The sender (also on a transfer between own accounts) sees the recipient; the recipient sees the sender.
                LedgerEntry counterpartyEntry = accountNumbersByLedgerAccountId.containsKey(debitEntry.getLedgerAccount().getId())
                        ? transaction.getEntry(EntryDirection.CREDIT)
                        : debitEntry;

                Account counterpartyAccount = accountRepository.findByLedgerAccount_Id(counterpartyEntry.getLedgerAccount().getId())
                        .orElseThrow(() -> new IllegalStateException(
                                "Account not found for transfer " + transaction.getReference()
                        ));

                yield new TransferDetail(
                        summary,
                        new CounterpartyResponse(counterpartyAccount.getAccountNumber(), counterpartyAccount.getCustomer().getFullName())
                );
            }
            case CARD_PURCHASE -> {
                CardPurchaseDetails purchase = cardPurchaseDetailsRepository.findByBankTransaction_Reference(transaction.getReference())
                        .orElseThrow(() -> new IllegalStateException(
                                "Card purchase details not found for transaction " + transaction.getReference()
                        ));

                String refundReference = cardRefundDetailsRepository.findByCardPurchaseDetails(purchase)
                        .map(refund -> refund.getBankTransaction().getReference())
                        .orElse(null);

                // Owning the paying side means the cardholder's view, even if the viewer also owns the merchant account.
                boolean viewerIsCardholder = accountNumbersByLedgerAccountId.containsKey(
                        transaction.getEntry(EntryDirection.DEBIT).getLedgerAccount().getId()
                );

                yield viewerIsCardholder
                        ? new CardPurchaseDetail(summary, purchase.getMerchantName(), purchase.getCardReference(), purchase.getCardLastFourDigits(), refundReference)
                        : new CardSaleDetail(summary, refundReference);
            }
            case CARD_REFUND -> {
                CardRefundDetails refund = cardRefundDetailsRepository.findByBankTransaction_Reference(transaction.getReference())
                        .orElseThrow(() -> new IllegalStateException(
                                "Card refund details not found for transaction " + transaction.getReference()
                        ));

                CardPurchaseDetails purchase = refund.getCardPurchaseDetails();
                String purchaseReference = purchase.getBankTransaction().getReference();

                boolean viewerIsCardholder = accountNumbersByLedgerAccountId.containsKey(
                        transaction.getEntry(EntryDirection.CREDIT).getLedgerAccount().getId()
                );

                yield viewerIsCardholder
                        ? new CardRefundDetail(summary, purchase.getMerchantName(), purchase.getCardReference(), purchase.getCardLastFourDigits(), purchaseReference)
                        : new SaleRefundDetail(summary, purchaseReference);
            }
            default -> new TransactionDetail(summary);
        };
    }
}
