package com.neobank.neobank.transaction.detail.dto;

public sealed interface TransactionDetailResponse permits TransactionDetail, TransferDetail,
        CardPurchaseDetail, CardSaleDetail, CardRefundDetail, SaleRefundDetail,
        LoanDisbursementDetail, LoanRepaymentDetail, LoanPayoffDetail,
        CreditCardChargeDetail, SavingsInterestDetail {
}
