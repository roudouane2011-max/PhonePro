-- ==============================================================================
-- PhonePro ERP & Repair - V2 Suppliers, Inward Purchases & Stock Movements
-- ==============================================================================

-- 1. SUPPLIERS (الموردين لتموين المحل بقطع الغيار والهواتف والأكسسوارات)
CREATE TABLE IF NOT EXISTS suppliers (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id                UUID NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    name                    VARCHAR(150) NOT NULL,
    company_name            VARCHAR(150),
    phone                   VARCHAR(50) NOT NULL,
    phone_secondary         VARCHAR(50),
    address                 TEXT,
    city                    VARCHAR(100),
    rc_number               VARCHAR(50),
    nif                     VARCHAR(50),
    total_purchases         NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    total_paid              NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    balance_due             NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    notes                   TEXT,
    active                  BOOLEAN NOT NULL DEFAULT TRUE,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at              TIMESTAMPTZ,
    deleted_by              UUID REFERENCES users(id)
);

CREATE INDEX IF NOT EXISTS idx_suppliers_store ON suppliers(store_id);
CREATE INDEX IF NOT EXISTS idx_suppliers_name ON suppliers(name);

-- 2. PURCHASES (فواتير تموين المحل وتزويد المخزن)
CREATE TABLE IF NOT EXISTS purchases (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id                UUID NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    supplier_id             UUID REFERENCES suppliers(id) ON DELETE SET NULL,
    invoice_number          VARCHAR(50) NOT NULL UNIQUE,       -- PUR-2026-0001
    supplier_invoice_number VARCHAR(50),
    subtotal                NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    discount_amount         NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    total_amount            NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    paid_amount             NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    balance_due             NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    payment_method          VARCHAR(30) NOT NULL DEFAULT 'CASH',
    received_by             UUID NOT NULL REFERENCES users(id),
    status                  VARCHAR(30) NOT NULL DEFAULT 'COMPLETED', -- 'COMPLETED', 'PENDING', 'CANCELLED'
    notes                   TEXT,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at              TIMESTAMPTZ,
    deleted_by              UUID REFERENCES users(id)
);

CREATE INDEX IF NOT EXISTS idx_purchases_store ON purchases(store_id);
CREATE INDEX IF NOT EXISTS idx_purchases_supplier ON purchases(supplier_id);

-- 3. PURCHASE ITEMS (عناصر فاتورة الشراء)
CREATE TABLE IF NOT EXISTS purchase_items (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    purchase_id             UUID NOT NULL REFERENCES purchases(id) ON DELETE CASCADE,
    product_id              UUID NOT NULL REFERENCES products(id) ON DELETE RESTRICT,
    product_name_snapshot   VARCHAR(200) NOT NULL,
    quantity                INT NOT NULL DEFAULT 1,
    unit_cost               NUMERIC(12,2) NOT NULL,
    total_cost              NUMERIC(14,2) NOT NULL,
    new_retail_price        NUMERIC(12,2)
);

CREATE INDEX IF NOT EXISTS idx_purchase_items_purchase ON purchase_items(purchase_id);
CREATE INDEX IF NOT EXISTS idx_purchase_items_product ON purchase_items(product_id);

-- 4. STOCK ADJUSTMENTS & RECONCILIATION (حركات تسوية وجرد المخزون)
CREATE TABLE IF NOT EXISTS stock_adjustments (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id                UUID NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    product_id              UUID NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    user_id                 UUID NOT NULL REFERENCES users(id),
    previous_stock          INT NOT NULL,
    adjusted_quantity       INT NOT NULL,                        -- كمية التعديل (موجبة أو سالبة)
    new_stock               INT NOT NULL,
    reason                  VARCHAR(50) NOT NULL,                -- 'INVENTORY_COUNT', 'DAMAGED', 'LOST', 'CORRECTION', 'INITIAL_STOCK'
    notes                   TEXT,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_stock_adj_product ON stock_adjustments(product_id);
CREATE INDEX IF NOT EXISTS idx_stock_adj_created ON stock_adjustments(created_at DESC);

-- 5. SEED INITIAL SAMPLE SUPPLIER & ACCESSORIES/SPARE PARTS
INSERT INTO suppliers (id, store_id, name, company_name, phone, address, balance_due)
VALUES (
    'b2c3d4e5-f6a7-8b9c-0d1e-2f3a4b5c6d7e',
    'a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d',
    'مؤسسة التاج لقطع غيار الهواتف (Al Taj Spare Parts)',
    'EURL Al Taj Telecom',
    '0560123456',
    'حي بلفور، الحراش، الجزائر',
    0.00
) ON CONFLICT DO NOTHING;

-- Seed categories if missing
INSERT INTO product_categories (code, name, description)
VALUES 
    ('SCREENS', 'شاشات العرض (Afficheurs)', 'شاشات أصلية وتجارية OLED, LCD'),
    ('BATTERIES', 'بطاريات (Batteries)', 'بطاريات هواتف أصلية وعالية السعة'),
    ('CHARGERS', 'شواحن وكابلات (Chargeurs)', 'شواحن سريعة وكابلات Type-C و Lightning'),
    ('COVERS', 'أغطية وحماية (Pochettes & Verres)', 'كفرات سيليكون وواقيات شاشة 9D'),
    ('AUDIO', 'سماعات وصوتيات (Écouteurs)', 'سماعات بلوتوث TWS وسماعات سلكية')
ON CONFLICT (code) DO NOTHING;
