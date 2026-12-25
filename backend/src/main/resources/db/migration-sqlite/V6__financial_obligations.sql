CREATE TABLE financial_obligations (
    id TEXT PRIMARY KEY,
    store_id TEXT NOT NULL,
    direction TEXT NOT NULL CHECK (direction IN ('RECEIVABLE', 'PAYABLE')),
    source_type TEXT NOT NULL CHECK (source_type IN ('SALE', 'REPAIR', 'PURCHASE')),
    source_id TEXT NOT NULL,
    original_minor INTEGER NOT NULL
        CHECK (typeof(original_minor) = 'integer' AND original_minor > 0),
    remaining_minor INTEGER NOT NULL
        CHECK (typeof(remaining_minor) = 'integer'
            AND remaining_minor >= 0 AND remaining_minor <= original_minor),
    created_by TEXT NOT NULL,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (store_id) REFERENCES stores(id),
    FOREIGN KEY (created_by) REFERENCES users(id),
    UNIQUE (store_id, source_type, source_id)
);
CREATE INDEX idx_financial_obligations_store_remaining
    ON financial_obligations (store_id, direction, remaining_minor);

CREATE TABLE financial_obligation_payments (
    id TEXT PRIMARY KEY,
    obligation_id TEXT NOT NULL,
    amount_minor INTEGER NOT NULL
        CHECK (typeof(amount_minor) = 'integer' AND amount_minor > 0),
    payment_method TEXT NOT NULL
        CHECK (payment_method IN ('CASH', 'CARD', 'BARIDIMOB')),
    created_by TEXT NOT NULL,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (obligation_id) REFERENCES financial_obligations(id),
    FOREIGN KEY (created_by) REFERENCES users(id)
);
CREATE INDEX idx_obligation_payments_obligation
    ON financial_obligation_payments (obligation_id, created_at);