package com.neobank.neobank.transaction.history.dto;

import io.swagger.v3.oas.annotations.media.Schema;


@Schema(description = "One account's side of a transaction. Its shape depends on `transactionType` and `direction`.", oneOf = {TransactionHistoryResponse.class, TransferHistoryResponse.class, CardPurchaseHistoryResponse.class, CardSaleHistoryResponse.class, CardRefundHistoryResponse.class, SaleRefundHistoryResponse.class, LoanRepaymentHistoryResponse.class})
public sealed interface TransactionHistoryItem
        permits TransactionHistoryResponse, CardPurchaseHistoryResponse, CardRefundHistoryResponse,
        LoanRepaymentHistoryResponse, TransferHistoryResponse,
        CardSaleHistoryResponse, SaleRefundHistoryResponse {
}
