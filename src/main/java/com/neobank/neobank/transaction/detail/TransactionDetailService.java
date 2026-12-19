package com.neobank.neobank.transaction.detail;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.card.payment.CardAuthorization;
import com.neobank.neobank.card.payment.CardAuthorizationRepository;
import com.neobank.neobank.card.payment.CardPurchaseDetails;
import com.neobank.neobank.card.payment.CardPurchaseDetailsRepository;
import com.neobank.neobank.card.payment.CardRefundDetails;
import com.neobank.neobank.card.payment.CardRefundDetailsRepository;
import com.neobank.neobank.creditaccount.CreditAccountRepository;
import com.neobank.neobank.creditaccount.statement.CreditStatement;
import com.neobank.neobank.creditaccount.statement.CreditStatementRepository;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.loan.LoanInstallmentRepository;
import com.neobank.neobank.loan.LoanMapper;
import com.neobank.neobank.loan.LoanProperties;
import com.neobank.neobank.loan.LoanRepository;
import com.neobank.neobank.loan.dto.LoanInstallmentResponse;
import com.neobank.neobank.savings.InterestPeriod;
import com.neobank.neobank.savings.InterestPeriodRepository;
import com.neobank.neobank.savings.SavingsInterestMapper;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.BankTransactionRepository;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.detail.dto.CardPurchaseDetail;
import com.neobank.neobank.transaction.detail.dto.CardRefundDetail;
import com.neobank.neobank.transaction.detail.dto.CardSaleDetail;
import com.neobank.neobank.transaction.detail.dto.CounterpartyResponse;
import com.neobank.neobank.transaction.detail.dto.CreditCardChargeDetail;
import com.neobank.neobank.transaction.detail.dto.LoanDisbursementDetail;
import com.neobank.neobank.transaction.detail.dto.LoanPayoffDetail;
import com.neobank.neobank.transaction.detail.dto.LoanRepaymentDetail;
import com.neobank.neobank.transaction.detail.dto.SaleRefundDetail;
import com.neobank.neobank.transaction.detail.dto.SavingsInterestDetail;
import com.neobank.neobank.transaction.detail.dto.TransactionDetail;
import com.neobank.neobank.transaction.detail.dto.TransactionDetailResponse;
import com.neobank.neobank.transaction.detail.dto.TransactionEntryResponse;
import com.neobank.neobank.transaction.detail.dto.TransactionSummary;
import com.neobank.neobank.transaction.detail.dto.TransferDetail;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class TransactionDetailService {

    private final BankTransactionRepository bankTransactionRepository;

    private final AccountRepository accountRepository;

    private final CreditAccountRepository creditAccountRepository;

    private final CreditStatementRepository creditStatementRepository;

    private final CardPurchaseDetailsRepository cardPurchaseDetailsRepository;

    private final CardAuthorizationRepository cardAuthorizationRepository;

    private final CardRefundDetailsRepository cardRefundDetailsRepository;

    private final LoanRepository loanRepository;

    private final LoanInstallmentRepository loanInstallmentRepository;

    private final LoanProperties loanProperties;

    private final InterestPeriodRepository interestPeriodRepository;

    private final Clock clock;

    @Transactional(readOnly = true)
    public TransactionDetailResponse getTransaction(String transactionReference, String customerEmail) {
        BankTransaction transaction = bankTransactionRepository.findByReference(transactionReference)
                .orElseThrow(() -> new TransactionNotFoundException("Transaction not found"));

        List<Long> ledgerAccountIds = transaction.getEntries().stream()
                .map(entry -> entry.getLedgerAccount().getId())
                .toList();

        Map<Long, String> accountNumbersByLedgerAccountId = new HashMap<>();

        accountRepository.findAllByLedgerAccount_IdInAndCustomer_Email(ledgerAccountIds, customerEmail)
                .forEach(account -> accountNumbersByLedgerAccountId.put(account.getLedgerAccount().getId(), account.getAccountNumber()));

        creditAccountRepository.findAllByLedgerAccount_IdInAndCustomer_Email(ledgerAccountIds, customerEmail)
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
            case TRANSFER, ACCOUNT_CLOSING_PAYOUT -> {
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

                // purchases made before authorizations existed were authorized and captured at once
                Instant authorizedAt = cardAuthorizationRepository.findByPurchaseTransaction_Id(transaction.getId())
                        .map(CardAuthorization::getCreatedAt)
                        .orElse(transaction.getCreatedAt());

                // Owning the paying side means the cardholder's view, even if the viewer also owns the merchant account.
                boolean viewerIsCardholder = accountNumbersByLedgerAccountId.containsKey(
                        transaction.getEntry(EntryDirection.DEBIT).getLedgerAccount().getId()
                );

                yield viewerIsCardholder
                        ? new CardPurchaseDetail(summary, authorizedAt, purchase.getMerchantName(), purchase.getCardReference(), purchase.getCardLastFourDigits(), refundReference)
                        : new CardSaleDetail(summary, authorizedAt, refundReference);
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
            case LOAN_DISBURSEMENT -> {
                Loan loan = loanRepository.findByDisbursementTransaction(transaction)
                        .orElseThrow(() -> new IllegalStateException(
                                "Loan not found for disbursement transaction " + transaction.getReference()
                        ));

                yield new LoanDisbursementDetail(summary, loan.getLoanReference());
            }
            case LOAN_REPAYMENT -> {
                LoanInstallment installment = loanInstallmentRepository.findByRepaymentTransaction(transaction)
                        .orElseThrow(() -> new IllegalStateException(
                                "Loan installment not found for repayment transaction " + transaction.getReference()
                        ));

                LocalDate today = LocalDate.now(clock);

                yield new LoanRepaymentDetail(
                        summary,
                        installment.getLoan().getLoanReference(),
                        LoanMapper.toInstallmentResponse(
                                installment,
                                today,
                                installment.getLateFee(today, loanProperties),
                                installment.getPenaltyInterest(today, loanProperties)
                        )
                );
            }
            case LOAN_PAYOFF -> {
                Loan loan = loanRepository.findByPayoffTransaction(transaction)
                        .orElseThrow(() -> new IllegalStateException(
                                "Loan not found for payoff transaction " + transaction.getReference()
                        ));

                LocalDate today = LocalDate.now(clock);
                // Only overdue and due installments plus the one scheduled current installment; later ones were never charged interest.
                List<LoanInstallmentResponse> installmentsSettledByPayoff = loan.getInstallmentsSettledByPayoff().stream()
                        .map(installment -> LoanMapper.toInstallmentResponse(
                                installment,
                                today,
                                installment.getLateFee(today, loanProperties),
                                installment.getPenaltyInterest(today, loanProperties)
                        ))
                        .toList();

                yield new LoanPayoffDetail(
                        summary,
                        loan.getLoanReference(),
                        // Every installment without a repayment of its own had its principal repaid by the payoff.
                        sum(loan.getInstallments().stream().filter(installment -> installment.getRepaymentTransaction() == null).map(LoanInstallment::getPrincipalAmount)),
                        sum(installmentsSettledByPayoff.stream().map(LoanInstallmentResponse::interestAmount)),
                        sum(installmentsSettledByPayoff.stream().map(LoanInstallmentResponse::lateFee)),
                        sum(installmentsSettledByPayoff.stream().map(LoanInstallmentResponse::penaltyInterest)),
                        installmentsSettledByPayoff
                );
            }
            case CREDIT_CARD_INTEREST, CREDIT_CARD_LATE_FEE -> {
                // A statement links its interest and its late fee, so one lookup finds either.
                CreditStatement statement = creditStatementRepository.findByInterestTransactionOrLateFeeTransaction(transaction, transaction)
                        .orElseThrow(() -> new IllegalStateException(
                                "Credit statement not found for transaction " + transaction.getReference()
                        ));

                yield new CreditCardChargeDetail(summary, statement.getStatementReference());
            }
            case SAVINGS_INTEREST -> {
                InterestPeriod period = interestPeriodRepository.findByTransaction(transaction)
                        .orElseThrow(() -> new IllegalStateException(
                                "Interest period not found for transaction " + transaction.getReference()
                        ));

                yield new SavingsInterestDetail(
                        summary,
                        period.getPeriodStart(),
                        period.getPeriodEnd(),
                        period.getLines().stream().map(SavingsInterestMapper::toLineResponse).toList()
                );
            }
            default -> new TransactionDetail(summary);
        };
    }

    private static BigDecimal sum(Stream<BigDecimal> amounts) {
        return amounts.reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
