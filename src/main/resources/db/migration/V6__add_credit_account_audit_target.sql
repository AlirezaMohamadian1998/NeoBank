ALTER TABLE audit_events
    DROP CONSTRAINT chk_audit_events_target_type,
    ADD CONSTRAINT chk_audit_events_target_type
        CHECK (target_type IS NULL OR target_type IN (
            'SESSION',
            'CUSTOMER',
            'ACCOUNT',
            'CREDIT_ACCOUNT',
            'DEBIT_CARD',
            'CREDIT_CARD',
            'CREDIT_STATEMENT',
            'LOAN',
            'LOAN_INSTALLMENT',
            'TRANSACTION',
            'INTERNAL_ACCOUNT',
            'MONEY_SUMMARY',
            'AUDIT_EVENT',
            'APPLICATION',
            'CREDIT_HISTORY',
            'CASH_FLOW'
        ));
