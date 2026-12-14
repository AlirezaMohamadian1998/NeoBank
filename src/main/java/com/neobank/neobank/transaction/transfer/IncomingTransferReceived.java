package com.neobank.neobank.transaction.transfer;

import com.neobank.neobank.shared.money.CurrencyCode;

import java.math.BigDecimal;

// An Incoming Transfer from another customer, with everything its email needs
public record IncomingTransferReceived(
        String transactionReference,
        String recipientEmail,
        String receivingAccountName,
        String receivingAccountLastFour,
        BigDecimal creditedAmount,
        CurrencyCode creditedCurrency,
        String senderFullName
) {
    public static final String TYPE = "IncomingTransferReceived";

    public static final int VERSION = 1;
}
