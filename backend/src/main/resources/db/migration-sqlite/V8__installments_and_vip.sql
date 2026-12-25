-- =====================================================================
--  PhonePro - Installment Sales & VIP Tracking (V8)
--  Standard: EL GOLEA DEV Retail Master Law (Zero FLOAT, Exact numeric)
-- =====================================================================

ALTER TABLE customers ADD COLUMN is_vip integer NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS installment_contracts (
    id char(36) NOT NULL,
    store_id char(36) NOT NULL,
    contract_number varchar(50) NOT NULL UNIQUE,
    sale_id char(36) NOT NULL UNIQUE,
    customer_id char(36) NOT NULL,
    is_vip integer NOT NULL DEFAULT 0,
    vip_tier varchar(20) NOT NULL DEFAULT 'STANDARD',
    total_amount numeric(14,2) NOT NULL CHECK (total_amount > 0),
    down_payment numeric(14,2) NOT NULL DEFAULT 0 CHECK (down_payment >= 0),
    financed_amount numeric(14,2) NOT NULL CHECK (financed_amount >= 0),
    installment_count integer NOT NULL CHECK (installment_count >= 1 AND installment_count <= 60),
    monthly_amount numeric(14,2) NOT NULL CHECK (monthly_amount >= 0),
    paid_amount numeric(14,2) NOT NULL DEFAULT 0 CHECK (paid_amount >= 0),
    remaining_amount numeric(14,2) NOT NULL CHECK (remaining_amount >= 0),
    status varchar(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'COMPLETED', 'OVERDUE', 'CANCELLED')),
    start_date timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    next_due_date timestamp,
    notes TEXT,
    created_by char(36) NOT NULL,
    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT fk_inst_contract_store FOREIGN KEY (store_id) REFERENCES stores(id),
    CONSTRAINT fk_inst_contract_sale FOREIGN KEY (sale_id) REFERENCES sales(id),
    CONSTRAINT fk_inst_contract_customer FOREIGN KEY (customer_id) REFERENCES customers(id),
    CONSTRAINT fk_inst_contract_user FOREIGN KEY (created_by) REFERENCES users(id)
);

CREATE INDEX IF NOT EXISTS idx_inst_contracts_store_status
    ON installment_contracts (store_id, status);
CREATE INDEX IF NOT EXISTS idx_inst_contracts_customer
    ON installment_contracts (customer_id);

CREATE TABLE IF NOT EXISTS installment_schedules (
    id char(36) NOT NULL,
    contract_id char(36) NOT NULL,
    installment_no integer NOT NULL CHECK (installment_no >= 1),
    due_date timestamp NOT NULL,
    due_amount numeric(14,2) NOT NULL CHECK (due_amount > 0),
    paid_amount numeric(14,2) NOT NULL DEFAULT 0 CHECK (paid_amount >= 0),
    status varchar(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PARTIAL', 'PAID', 'OVERDUE')),
    paid_at timestamp,
    payment_method varchar(20),
    received_by char(36),
    PRIMARY KEY (id),
    CONSTRAINT fk_inst_sched_contract FOREIGN KEY (contract_id) REFERENCES installment_contracts(id),
    CONSTRAINT uq_inst_sched_no UNIQUE (contract_id, installment_no)
);

CREATE INDEX IF NOT EXISTS idx_inst_sched_contract_due
    ON installment_schedules (contract_id, due_date);

INSERT OR IGNORE INTO document_counters (counter_key, last_value)
VALUES ('INS-' || strftime('%Y', 'now'), 0);
