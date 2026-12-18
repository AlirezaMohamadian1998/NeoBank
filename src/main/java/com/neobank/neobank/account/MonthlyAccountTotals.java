package com.neobank.neobank.account;

import java.math.BigDecimal;

public interface MonthlyAccountTotals {

    Long getAccountId();

    // yyyy-MM, in UTC
    String getMonth();

    BigDecimal getMoneyIn();

    BigDecimal getMoneyOut();
}
