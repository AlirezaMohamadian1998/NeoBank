package com.neobank.neobank.transaction.detail.dto;

import io.swagger.v3.oas.annotations.media.Schema;


@Schema(description = "A transaction. Its shape depends on `transactionType` and on the customer's side.", oneOf = {TransactionDetail.class, TransferDetail.class, CardPurchaseDetail.class, CardSaleDetail.class, CardRefundDetail.class, SaleRefundDetail.class, LoanDisbursementDetail.class, LoanRepaymentDetail.class, LoanPayoffDetail.class, CreditCardChargeDetail.class, SavingsInterestDetail.class})
public sealed interface TransactionDetailResponse permits TransactionDetail, TransferDetail,
        CardPurchaseDetail, CardSaleDetail, CardRefundDetail, SaleRefundDetail,
        LoanDisbursementDetail, LoanRepaymentDetail, LoanPayoffDetail,
        CreditCardChargeDetail, SavingsInterestDetail {
}
