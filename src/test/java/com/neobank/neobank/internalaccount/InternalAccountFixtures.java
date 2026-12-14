package com.neobank.neobank.internalaccount;

import com.neobank.neobank.ledger.LedgerAccount;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;

public final class InternalAccountFixtures {

    private InternalAccountFixtures() {
    }

    // The Projected balance once the account's not yet projected entries (balance_after NULL) are applied.
    public static BigDecimal projectedBalance(JdbcTemplate jdbcTemplate, LedgerAccount ledgerAccount) {
        return jdbcTemplate.queryForObject("""
                SELECT a.balance + CASE WHEN a.type IN ('LIABILITY', 'INCOME') THEN 1 ELSE -1 END
                       * COALESCE(SUM(CASE WHEN e.direction = 'CREDIT' THEN e.amount ELSE -e.amount END), 0)
                FROM ledger_accounts a
                LEFT JOIN ledger_entries e ON e.ledger_account_id = a.id AND e.balance_after IS NULL
                WHERE a.id = ?
                GROUP BY a.id, a.balance, a.type
                """, BigDecimal.class, ledgerAccount.getId());
    }
}
