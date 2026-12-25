CREATE TABLE financial_cash_movements (
    id TEXT PRIMARY KEY,
    store_id TEXT NOT NULL,
    direction TEXT NOT NULL CHECK (direction IN ('IN', 'OUT')),
    amount_minor INTEGER NOT NULL
        CHECK (typeof(amount_minor) = 'integer' AND amount_minor > 0),
    source_type TEXT NOT NULL,
    source_id TEXT NOT NULL,
    description TEXT,
    created_by TEXT NOT NULL,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (store_id) REFERENCES stores(id),
    FOREIGN KEY (created_by) REFERENCES users(id),
    UNIQUE (store_id, source_type, source_id)
);
CREATE INDEX idx_cash_movements_store_date
    ON financial_cash_movements (store_id, created_at);