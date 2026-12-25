-- ==============================================================================
-- PhonePro ERP & Repair - V1 Core Schema
-- Enterprise Mobile Phone Sales, Workshop & Repair Management System
-- Built for Algerian Market: Legal Compliance, Data Security, Audit & Soft-Delete
-- ==============================================================================

-- Enable UUID extension
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- ==============================================================================
-- 1. STORES & BRANCHES (نظام المتاجر والفروع)
-- ==============================================================================
CREATE TABLE IF NOT EXISTS stores (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code                    VARCHAR(50) NOT NULL UNIQUE,
    name                    VARCHAR(150) NOT NULL,
    legal_name              VARCHAR(200),
    rc_number               VARCHAR(50),
    nif                     VARCHAR(50),
    nis                     VARCHAR(50),
    ai_number               VARCHAR(50),
    phone                   VARCHAR(50),
    address                 TEXT,
    city                    VARCHAR(100),
    state_wilaya            VARCHAR(100),
    active                  BOOLEAN NOT NULL DEFAULT TRUE,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ==============================================================================
-- 2. USERS, ROLES & PERMISSIONS (المستخدمون والأدوار والصلاحيات)
-- ==============================================================================
CREATE TABLE IF NOT EXISTS roles (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id                UUID REFERENCES stores(id) ON DELETE CASCADE,
    name                    VARCHAR(50) NOT NULL,
    description             TEXT,
    system_role             BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT uq_role_name_store UNIQUE (store_id, name)
);

CREATE TABLE IF NOT EXISTS permissions (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code                    VARCHAR(100) NOT NULL UNIQUE,
    module                  VARCHAR(50) NOT NULL,
    description             TEXT
);

CREATE TABLE IF NOT EXISTS role_permissions (
    role_id                 UUID NOT NULL REFERENCES roles(id) ON DELETE CASCADE,
    permission_id           UUID NOT NULL REFERENCES permissions(id) ON DELETE CASCADE,
    PRIMARY KEY (role_id, permission_id)
);

CREATE TABLE IF NOT EXISTS users (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id                UUID NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    username                VARCHAR(50) NOT NULL,
    password_hash           VARCHAR(255) NOT NULL,
    full_name               VARCHAR(150) NOT NULL,
    phone                   VARCHAR(50),
    email                   VARCHAR(100),
    is_technician           BOOLEAN NOT NULL DEFAULT FALSE,
    commission_rate_pct     NUMERIC(5,2) DEFAULT 0.00,
    active                  BOOLEAN NOT NULL DEFAULT TRUE,
    last_login              TIMESTAMPTZ,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at              TIMESTAMPTZ,
    deleted_by              UUID REFERENCES users(id),
    CONSTRAINT uq_user_store_username UNIQUE (store_id, username)
);

CREATE TABLE IF NOT EXISTS user_roles (
    user_id                 UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role_id                 UUID NOT NULL REFERENCES roles(id) ON DELETE CASCADE,
    PRIMARY KEY (user_id, role_id)
);

-- ==============================================================================
-- 3. AUDIT LOG (سجل التدقيق والمراقبة)
-- ==============================================================================
CREATE TABLE IF NOT EXISTS audit_logs (
    id                      BIGSERIAL PRIMARY KEY,
    store_id                UUID REFERENCES stores(id) ON DELETE SET NULL,
    user_id                 UUID REFERENCES users(id) ON DELETE SET NULL,
    username                VARCHAR(50),
    action                  VARCHAR(50) NOT NULL,       -- VIEW_SENSITIVE, EXPORT, CREATE, UPDATE, DELETE, OVERRIDE
    entity_type             VARCHAR(50) NOT NULL,       -- REPAIR_TICKET, USED_PURCHASE, BLACKLIST, FLEXY
    entity_id               VARCHAR(100),
    details                 TEXT,
    ip_address              VARCHAR(50),
    user_agent              TEXT,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_audit_created ON audit_logs(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_entity ON audit_logs(entity_type, entity_id);

-- ==============================================================================
-- 4. CUSTOMERS (الزبائن - مع الحفظ الدائم والحذف الناعم)
-- ==============================================================================
CREATE TABLE IF NOT EXISTS customers (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id                UUID NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    customer_code           VARCHAR(50) NOT NULL,
    full_name               VARCHAR(150) NOT NULL,
    phone                   VARCHAR(50) NOT NULL,
    phone_secondary         VARCHAR(50),
    id_card_number_encrypted TEXT,                     -- مشفر AES لحماية خصوصية الزبون
    address                 TEXT,
    notes                   TEXT,
    total_spent             NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    active                  BOOLEAN NOT NULL DEFAULT TRUE,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at              TIMESTAMPTZ,              -- لا حذف نهائي
    deleted_by              UUID REFERENCES users(id),
    CONSTRAINT uq_customer_store_code UNIQUE (store_id, customer_code)
);

CREATE INDEX IF NOT EXISTS idx_customers_phone ON customers(phone);
CREATE INDEX IF NOT EXISTS idx_customers_name ON customers(full_name);

-- ==============================================================================
-- 5. DEVICE CATALOG: BRANDS & MODELS (دليل الماركات وموديلات الهواتف)
-- ==============================================================================
CREATE TABLE IF NOT EXISTS device_brands (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name                    VARCHAR(50) NOT NULL UNIQUE,  -- Apple, Samsung, Xiaomi, Oppo, Realme, Tecno, Infinix, Huawei, Google...
    logo_url                TEXT,
    active                  BOOLEAN NOT NULL DEFAULT TRUE,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS device_models (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    brand_id                UUID NOT NULL REFERENCES device_brands(id) ON DELETE RESTRICT,
    model_name              VARCHAR(100) NOT NULL,       -- iPhone 13 Pro Max, Galaxy A54 5G, Redmi Note 12...
    model_code              VARCHAR(50),                 -- SM-A546B, A2643...
    release_year            INT,
    screen_type             VARCHAR(50),                 -- OLED, Super AMOLED, IPS LCD...
    battery_model           VARCHAR(50),
    active                  BOOLEAN NOT NULL DEFAULT TRUE,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at              TIMESTAMPTZ,
    CONSTRAINT uq_brand_model UNIQUE (brand_id, model_name)
);

CREATE INDEX IF NOT EXISTS idx_models_name ON device_models(model_name);

-- ==============================================================================
-- 6. PRODUCTS & SPARE PARTS (المنتجات وقطع الغيار والإكسسوارات)
-- ==============================================================================
CREATE TABLE IF NOT EXISTS product_categories (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code                    VARCHAR(50) NOT NULL UNIQUE,
    name                    VARCHAR(100) NOT NULL,       -- PHONES, SPARE_PARTS, ACCESSORIES, SERVICES
    description             TEXT
);

CREATE TABLE IF NOT EXISTS products (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id                UUID NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    category_id             UUID REFERENCES product_categories(id),
    sku                     VARCHAR(50),
    barcode                 VARCHAR(50),
    name                    VARCHAR(200) NOT NULL,
    product_type            VARCHAR(30) NOT NULL,        -- 'PHONE', 'SPARE_PART', 'ACCESSORY', 'SERVICE'
    part_type               VARCHAR(50),                 -- 'SCREEN', 'BATTERY', 'CHARGING_PORT', 'CAMERA', 'BACK_COVER'
    unit                    VARCHAR(20) DEFAULT 'PIECE',
    cost_price              NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    retail_price            NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    wholesale_price         NUMERIC(12,2) DEFAULT 0.00,
    current_stock           INT NOT NULL DEFAULT 0,
    min_stock_alert         INT DEFAULT 2,
    active                  BOOLEAN NOT NULL DEFAULT TRUE,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at              TIMESTAMPTZ,
    deleted_by              UUID REFERENCES users(id)
);

CREATE INDEX IF NOT EXISTS idx_products_barcode ON products(barcode);
CREATE INDEX IF NOT EXISTS idx_products_type ON products(product_type);

-- جدول توافق قطع الغيار مع موديلات الهواتف لمنع أخطاء الفني
CREATE TABLE IF NOT EXISTS part_compatibility (
    id                      BIGSERIAL PRIMARY KEY,
    product_id              UUID NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    model_id                UUID NOT NULL REFERENCES device_models(id) ON DELETE CASCADE,
    notes                   TEXT,
    CONSTRAINT uq_part_model UNIQUE (product_id, model_id)
);

-- ==============================================================================
-- 7. STOCK PHONES WITH IMEI (الهواتف الجديدة والمستعملة في المخزن)
-- ==============================================================================
CREATE TABLE IF NOT EXISTS stock_phones (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id                UUID NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    product_id              UUID NOT NULL REFERENCES products(id) ON DELETE RESTRICT,
    model_id                UUID NOT NULL REFERENCES device_models(id) ON DELETE RESTRICT,
    imei_1                  VARCHAR(20) NOT NULL,
    imei_2                  VARCHAR(20),
    serial_number           VARCHAR(50),
    condition_type          VARCHAR(20) NOT NULL DEFAULT 'NEW',  -- 'NEW', 'USED', 'REFURBISHED'
    condition_grade         VARCHAR(20),
    battery_health_pct      INT,                                 -- نسبة صحة البطارية للأجهزة المستعملة
    color                   VARCHAR(50),
    storage_capacity_gb     INT,                                 -- 64, 128, 256, 512, 1024
    ram_gb                  INT,
    purchase_price          NUMERIC(12,2) NOT NULL,
    sale_price              NUMERIC(12,2) NOT NULL,
    warranty_months         INT DEFAULT 12,
    status                  VARCHAR(20) NOT NULL DEFAULT 'IN_STOCK', -- 'IN_STOCK', 'SOLD', 'RESERVED', 'RETURNED'
    sold_at                 TIMESTAMPTZ,
    notes                   TEXT,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at              TIMESTAMPTZ,
    deleted_by              UUID REFERENCES users(id)
);

-- فريد في المخزن للهواتف النشطة غير المحذوفة
CREATE UNIQUE INDEX IF NOT EXISTS uq_stock_phones_imei1 ON stock_phones(imei_1) WHERE deleted_at IS NULL AND status = 'IN_STOCK';
CREATE INDEX IF NOT EXISTS idx_stock_phones_imei2 ON stock_phones(imei_2);

-- ==============================================================================
-- 8. IMEI BLACKLIST (قائمة الهواتف المشبوهة والمسروقة)
-- ==============================================================================
CREATE TABLE IF NOT EXISTS imei_blacklist (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    imei                    VARCHAR(20) NOT NULL UNIQUE,
    brand_model             VARCHAR(100),
    reason                  TEXT NOT NULL,                       -- 'STOLEN', 'POLICE_WARRANT', 'SUSPICIOUS'
    reported_by             VARCHAR(100),
    police_report_number    VARCHAR(100),
    active                  BOOLEAN NOT NULL DEFAULT TRUE,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ==============================================================================
-- 9. USED PHONE PURCHASES: LIVRE DE POLICE (سجل شراء الهواتف المستعملة قانونياً)
-- ==============================================================================
CREATE TABLE IF NOT EXISTS used_phone_purchases (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id                UUID NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    purchase_number         VARCHAR(50) NOT NULL UNIQUE,         -- DOC: UPP-2026-0001
    seller_full_name        VARCHAR(150) NOT NULL,
    seller_phone            VARCHAR(50) NOT NULL,
    seller_id_type          VARCHAR(30) NOT NULL DEFAULT 'CIN',  -- 'CIN', 'PERMIS', 'PASSPORT'
    seller_id_encrypted     TEXT NOT NULL,                       -- مشفر AES للتخزين الآمن
    seller_address          TEXT,
    device_model_id         UUID NOT NULL REFERENCES device_models(id),
    imei_1                  VARCHAR(20) NOT NULL,
    imei_2                  VARCHAR(20),
    battery_health_pct      INT,
    condition_grade         VARCHAR(20) NOT NULL DEFAULT 'GRADE_B', -- 'GRADE_A_PLUS', 'GRADE_A', 'GRADE_B', 'GRADE_C'
    purchase_price          NUMERIC(12,2) NOT NULL,
    stock_phone_id          UUID REFERENCES stock_phones(id),
    seller_signature_data   TEXT,                                -- صورة التوقيع الرقمي
    legal_declaration_signed BOOLEAN NOT NULL DEFAULT TRUE,       -- إقرار البائع بأنه المالك الشرعي
    notes                   TEXT,
    created_by              UUID NOT NULL REFERENCES users(id),
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at              TIMESTAMPTZ,                         -- لا حذف نهائي، سجل أمانة
    deleted_by              UUID REFERENCES users(id)
);

CREATE INDEX IF NOT EXISTS idx_used_purchases_imei ON used_phone_purchases(imei_1);

-- ==============================================================================
-- 10. REPAIR TICKETS & WORKSHOP ENGINE (تذاكر الصيانة والورشة)
-- ==============================================================================
CREATE TABLE IF NOT EXISTS repair_tickets (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id                UUID NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    ticket_number           VARCHAR(50) NOT NULL UNIQUE,         -- REP-2026-0001
    customer_id             UUID NOT NULL REFERENCES customers(id),
    device_brand_id         UUID NOT NULL REFERENCES device_brands(id),
    device_model_id         UUID NOT NULL REFERENCES device_models(id),
    imei_or_serial          VARCHAR(50),                         -- غير فريد هنا (INDEX فقط)
    color                   VARCHAR(50),
    
    -- أمان وحماية رمز القفل المشفر
    passcode_or_pattern_encrypted TEXT,                          -- مشفر بـ AES-GCM
    passcode_wiped_at       TIMESTAMPTZ,                         -- تاريخ مسحه الآلي بعد التسليم
    
    -- فحص الاستلام وتشخيص العطل
    problem_description     TEXT NOT NULL,
    technician_diagnosis    TEXT,
    inspection_checklist_json JSONB,                             -- فحص الكاميرا، المايك، الشحن، الواي فاي، البصمة...
    condition_notes         TEXT,                                -- كسور، خدوش سابقة...
    has_sim_card            BOOLEAN NOT NULL DEFAULT FALSE,
    has_sd_card             BOOLEAN NOT NULL DEFAULT FALSE,
    
    -- التكاليف والأسعار
    estimated_cost          NUMERIC(12,2) DEFAULT 0.00,
    parts_cost              NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    labor_cost              NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    diagnostic_fee          NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    total_cost              NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    deposit_amount          NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    balance_due             NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    
    -- الفني والعمولة
    assigned_technician_id  UUID REFERENCES users(id),
    technician_commission_pct NUMERIC(5,2),
    technician_commission_amount NUMERIC(12,2) DEFAULT 0.00,
    
    -- آلة الحالات (Finite State Machine)
    status                  VARCHAR(30) NOT NULL DEFAULT 'RECEIVED',
    -- 'RECEIVED', 'DIAGNOSING', 'QUOTE_PENDING', 'IN_REPAIR', 'WAITING_PARTS',
    -- 'READY', 'DELIVERED', 'DEVIS_REFUSED', 'UNREPAIRABLE', 'CANCELLED'
    
    -- الضمان وخدمة ما بعد البيع
    warranty_days           INT NOT NULL DEFAULT 30,
    warranty_expires_at     TIMESTAMPTZ,
    is_warranty_claim       BOOLEAN NOT NULL DEFAULT FALSE,
    original_ticket_id      UUID REFERENCES repair_tickets(id),
    
    -- حماية خدمات السوفتوير
    is_software_service     BOOLEAN NOT NULL DEFAULT FALSE,
    proof_of_ownership_path TEXT,                                -- وثيقة إثبات الملكية لـ FRP/iCloud
    
    -- التدقيق والأرشفة (لا حذف نهائي)
    created_by              UUID NOT NULL REFERENCES users(id),
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    delivered_at            TIMESTAMPTZ,
    deleted_at              TIMESTAMPTZ,
    deleted_by              UUID REFERENCES users(id)
);

CREATE INDEX IF NOT EXISTS idx_repair_imei ON repair_tickets(imei_or_serial);
CREATE INDEX IF NOT EXISTS idx_repair_status ON repair_tickets(status);
CREATE INDEX IF NOT EXISTS idx_repair_customer ON repair_tickets(customer_id);
CREATE INDEX IF NOT EXISTS idx_repair_technician ON repair_tickets(assigned_technician_id);

-- ==============================================================================
-- 11. REPAIR TICKET STATUS HISTORY (سجل تاريخ تغيرات الحالة)
-- ==============================================================================
CREATE TABLE IF NOT EXISTS repair_ticket_status_history (
    id                      BIGSERIAL PRIMARY KEY,
    ticket_id               UUID NOT NULL REFERENCES repair_tickets(id) ON DELETE CASCADE,
    from_status             VARCHAR(30),
    to_status               VARCHAR(30) NOT NULL,
    changed_by              UUID NOT NULL REFERENCES users(id),
    notes                   TEXT,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_ticket_hist ON repair_ticket_status_history(ticket_id, created_at DESC);

-- ==============================================================================
-- 12. REPAIR TICKET PARTS CONSUMED (قطع الغيار المستهلكة في كل تذكرة)
-- ==============================================================================
CREATE TABLE IF NOT EXISTS repair_ticket_parts (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    ticket_id               UUID NOT NULL REFERENCES repair_tickets(id) ON DELETE CASCADE,
    product_id              UUID NOT NULL REFERENCES products(id) ON DELETE RESTRICT,
    quantity                INT NOT NULL DEFAULT 1,
    unit_cost               NUMERIC(12,2) NOT NULL,
    unit_price              NUMERIC(12,2) NOT NULL,
    warranty_days           INT DEFAULT 30,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ==============================================================================
-- 13. REPAIR TICKET PHOTOS (توثيق الصور قبل الفك وبعد الإصلاح)
-- ==============================================================================
CREATE TABLE IF NOT EXISTS repair_ticket_photos (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    ticket_id               UUID NOT NULL REFERENCES repair_tickets(id) ON DELETE CASCADE,
    phase                   VARCHAR(20) NOT NULL,               -- 'BEFORE_OPEN', 'DURING_REPAIR', 'AFTER_REPAIR'
    file_path               TEXT NOT NULL,
    notes                   TEXT,
    uploaded_by             UUID NOT NULL REFERENCES users(id),
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ==============================================================================
-- 14. REPAIR PAYMENTS (دفعات الصيانة والعربون ورسوم الكشف)
-- ==============================================================================
CREATE TABLE IF NOT EXISTS repair_payments (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id                UUID NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    ticket_id               UUID NOT NULL REFERENCES repair_tickets(id) ON DELETE CASCADE,
    receipt_number          VARCHAR(50) NOT NULL UNIQUE,        -- REC-2026-0001
    payment_type            VARCHAR(30) NOT NULL,               -- 'DEPOSIT', 'FINAL_PAYMENT', 'DIAGNOSTIC_FEE', 'REFUND'
    amount                  NUMERIC(12,2) NOT NULL,
    payment_method          VARCHAR(20) NOT NULL DEFAULT 'CASH',-- 'CASH', 'BARIDIMOB', 'CARD'
    cashier_id              UUID NOT NULL REFERENCES users(id),
    notes                   TEXT,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ==============================================================================
-- 15. FLEXY & ELECTRONIC RECHARGE (محفظة الفليكسي ورصيد المتعاملين)
-- ==============================================================================
CREATE TABLE IF NOT EXISTS flexy_operators (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id                UUID NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    operator_code           VARCHAR(30) NOT NULL,               -- 'MOBILIS', 'DJEZZY', 'OOREDOO'
    name                    VARCHAR(100) NOT NULL,
    current_balance         NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    commission_pct          NUMERIC(5,2) NOT NULL DEFAULT 1.50,  -- نسبة الفائدة من الموزع
    active                  BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_store_operator UNIQUE (store_id, operator_code)
);

CREATE TABLE IF NOT EXISTS flexy_transactions (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id                UUID NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    operator_id             UUID NOT NULL REFERENCES flexy_operators(id),
    phone_number            VARCHAR(20),
    amount                  NUMERIC(12,2) NOT NULL,
    commission_earned       NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    balance_after           NUMERIC(14,2) NOT NULL,
    transaction_type        VARCHAR(30) NOT NULL,               -- 'TOPUP_BALANCE', 'SELL_FLEXY'
    cashier_id              UUID NOT NULL REFERENCES users(id),
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ==============================================================================
-- 16. POS SALES & INVOICES (المبيعات ونقاط البيع السريعة)
-- ==============================================================================
CREATE TABLE IF NOT EXISTS sales (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id                UUID NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    invoice_number          VARCHAR(50) NOT NULL UNIQUE,        -- INV-2026-0001
    customer_id             UUID REFERENCES customers(id),
    customer_name_snapshot  VARCHAR(150),
    subtotal                NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    discount_amount         NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    tax_amount              NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    total_amount            NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    paid_amount             NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    change_amount           NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    payment_method          VARCHAR(20) NOT NULL DEFAULT 'CASH',
    cashier_id              UUID NOT NULL REFERENCES users(id),
    notes                   TEXT,
    status                  VARCHAR(20) NOT NULL DEFAULT 'COMPLETED', -- 'COMPLETED', 'RETURNED', 'CANCELLED'
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at              TIMESTAMPTZ,
    deleted_by              UUID REFERENCES users(id)
);

CREATE TABLE IF NOT EXISTS sale_items (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    sale_id                 UUID NOT NULL REFERENCES sales(id) ON DELETE CASCADE,
    product_id              UUID NOT NULL REFERENCES products(id),
    stock_phone_id          UUID REFERENCES stock_phones(id),   -- إذا كان هاتفاً يربط بـ IMEI
    imei_snapshot           VARCHAR(20),                        -- لقطة الـ IMEI للفاتورة
    product_name_snapshot   VARCHAR(200) NOT NULL,
    quantity                INT NOT NULL DEFAULT 1,
    unit_price              NUMERIC(12,2) NOT NULL,
    unit_cost               NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    total_price             NUMERIC(12,2) NOT NULL,
    warranty_months         INT DEFAULT 0
);

-- ==============================================================================
-- 17. SYSTEM SETTINGS & LEGAL CONFIGURATION (إعدادات النظام والبنود القانونية)
-- ==============================================================================
CREATE TABLE IF NOT EXISTS system_settings (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id                UUID NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    setting_key             VARCHAR(100) NOT NULL,
    setting_value           TEXT,
    description             TEXT,
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_store_setting_key UNIQUE (store_id, setting_key)
);

-- ==============================================================================
-- SEED INITIAL DATA (البيانات الأولية الافتراضية)
-- ==============================================================================
INSERT INTO stores (id, code, name, phone, address, city, state_wilaya)
VALUES (
    'a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d',
    'MAIN',
    'PhonePro Flagship Store',
    '0550000000',
    'Rue de la Liberté',
    'El Meniaa',
    'El Meniaa'
) ON CONFLICT (code) DO NOTHING;

INSERT INTO product_categories (code, name, description)
VALUES 
    ('PHONES', 'هواتف نقالة', 'هواتف ذكية جديدة ومستعملة'),
    ('SPARE_PARTS', 'قطع غيار', 'شاشات، بطاريات، كونيكتور، كاميرات'),
    ('ACCESSORIES', 'إكسسوارات', 'أغطية، حماية شاشة، شواحن، سماعات'),
    ('SERVICES', 'خدمات وصيانة', 'إصلاح هاردوير وسوفتوير وفلاش')
ON CONFLICT (code) DO NOTHING;

-- البنود القانونية الافتراضية القابلة للتخصيص
INSERT INTO system_settings (store_id, setting_key, setting_value, description)
VALUES 
    ('a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'abandoned_device_days', '60', 'مدة احتفاظ المحل بالأجهزة المصلحة غير المستلمة بالأيام'),
    ('a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'abandoned_device_daily_fee', '50.00', 'رسوم الحفظ والحراسة اليومية بعد انقضاء المهلة (دج)'),
    ('a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'diagnostic_fee_default', '500.00', 'رسوم الكشف والتشخيص الافتراضية في حال رفض السعر (دج)'),
    ('a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'abandoned_legal_disclaimer', 'تعتبر الأجهزة المسلمة للإصلاح أمانة ووديعة تحت الحفظ. في حال عدم الاستلام بعد انقضاء المدة المحددة، تطبق رسوم الحفظ اليومية، ويحق للمحل ممارسة حق الحبس القانوني وفقاً للتشريع الجزائري لاستيفاء مصاريف الإصلاح والحراسة.', 'الصيغة القانونية المطبوعة في تذكرة الاستلام')
ON CONFLICT (store_id, setting_key) DO NOTHING;

-- متعاملو الفليكسي
INSERT INTO flexy_operators (store_id, operator_code, name, current_balance, commission_pct)
VALUES 
    ('a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'MOBILIS', 'موبيليس - Mobilis', 0.00, 1.50),
    ('a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'DJEZZY', 'جيزي - Djezzy', 0.00, 1.50),
    ('a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'OOREDOO', 'أوريدو - Ooredoo', 0.00, 1.50)
ON CONFLICT (store_id, operator_code) DO NOTHING;

-- أشهر الماركات
INSERT INTO device_brands (name)
VALUES ('Apple'), ('Samsung'), ('Xiaomi'), ('Oppo'), ('Realme'), ('Infinix'), ('Tecno'), ('Huawei'), ('Google'), ('OnePlus')
ON CONFLICT (name) DO NOTHING;

-- المستخدمون الافتراضيون
INSERT INTO users (id, store_id, username, password_hash, full_name, phone, is_technician, active)
VALUES 
    ('00000000-0000-0000-0000-000000000001', 'a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'admin', '$2a$10$w8kZ98d66TzS3X22xT7pcehV1lOcf6eQ6Yf78HkRz2z93rXnS2hSm', 'Admin Responsable', '0550000001', FALSE, TRUE),
    ('00000000-0000-0000-0000-000000000002', 'a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'technicien', '$2a$10$w8kZ98d66TzS3X22xT7pcehV1lOcf6eQ6Yf78HkRz2z93rXnS2hSm', 'Fouad Expert Réparation', '0550000002', TRUE, TRUE)
ON CONFLICT (store_id, username) DO NOTHING;

