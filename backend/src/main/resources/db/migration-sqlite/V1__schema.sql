-- =====================================================================
--  PhonePro - SQLite schema  (V1)
--
--  Columns generated from the JPA entities themselves (Hibernate 6.6 +
--  SQLiteDialect) so the schema matches the code exactly, then enriched with
--  foreign keys and the indexes of the old PostgreSQL migrations V1 + V2.
--
--  UUIDs are stored as char(36) TEXT (readable in any SQLite browser).
--  SQLite only enforces foreign keys when PRAGMA foreign_keys=ON, which the
--  JDBC URL in application.yml already sets for every connection.
-- =====================================================================

PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS audit_logs (
        created_at timestamp not null,
        id integer,
        store_id char(36),
        user_id char(36),
        action varchar(50) not null,
        entity_type varchar(50) not null,
        ip_address varchar(50),
        username varchar(50),
        entity_id varchar(100),
        details TEXT,
        user_agent TEXT,
        primary key (id)
);

CREATE TABLE IF NOT EXISTS customers (
        active boolean not null,
        total_spent numeric(38,2) not null,
        created_at timestamp not null,
        deleted_at timestamp,
        updated_at timestamp not null,
        deleted_by char(36),
        id char(36) not null,
        store_id char(36) not null,
        customer_code varchar(50) not null,
        phone varchar(50) not null,
        phone_secondary varchar(50),
        full_name varchar(150) not null,
        address TEXT,
        id_card_number_encrypted TEXT,
        notes TEXT,
        primary key (id)
    , constraint fk_customers_store_id foreign key (store_id) references stores(id)
    , constraint fk_customers_deleted_by foreign key (deleted_by) references users(id)
);

CREATE TABLE IF NOT EXISTS device_brands (
        active boolean not null,
        created_at timestamp not null,
        id char(36) not null,
        name varchar(50) not null unique,
        logo_url TEXT,
        primary key (id)
);

CREATE TABLE IF NOT EXISTS device_models (
        active boolean not null,
        release_year integer,
        created_at timestamp not null,
        deleted_at timestamp,
        brand_id char(36) not null,
        id char(36) not null,
        battery_model varchar(50),
        model_code varchar(50),
        screen_type varchar(50),
        model_name varchar(100) not null,
        primary key (id)
    , constraint fk_device_models_brand_id foreign key (brand_id) references device_brands(id)
);

CREATE TABLE IF NOT EXISTS flexy_operators (
        active boolean not null,
        commission_pct numeric(5,2) not null,
        current_balance numeric(14,2) not null,
        updated_at timestamp not null,
        operator_code varchar(30) not null,
        id char(36) not null,
        store_id char(36) not null,
        name varchar(100) not null,
        primary key (id)
);

CREATE TABLE IF NOT EXISTS flexy_transactions (
        amount numeric(12,2) not null,
        balance_after numeric(14,2) not null,
        commission_earned numeric(12,2) not null,
        created_at timestamp not null,
        phone_number varchar(20),
        transaction_type varchar(30) not null,
        cashier_id char(36) not null,
        id char(36) not null,
        operator_id char(36) not null,
        store_id char(36) not null,
        primary key (id)
    , constraint fk_flexy_transactions_operator_id foreign key (operator_id) references flexy_operators(id)
);

CREATE TABLE IF NOT EXISTS imei_blacklist (
        active boolean not null,
        created_at timestamp not null,
        imei varchar(20) not null unique,
        id char(36) not null,
        brand_model varchar(100),
        police_report_number varchar(100),
        reported_by varchar(100),
        reason TEXT not null,
        primary key (id)
);

CREATE TABLE IF NOT EXISTS part_compatibility (
        id integer,
        model_id char(36) not null,
        product_id char(36) not null,
        notes TEXT,
        primary key (id)
    , constraint fk_part_compatibility_product_id foreign key (product_id) references products(id)
    , constraint fk_part_compatibility_model_id foreign key (model_id) references device_models(id)
);

CREATE TABLE IF NOT EXISTS product_categories (
        id char(36) not null,
        code varchar(50) not null unique,
        name varchar(100) not null,
        description TEXT,
        primary key (id)
);

CREATE TABLE IF NOT EXISTS products (
        active boolean not null,
        cost_price numeric(38,2) not null,
        current_stock integer not null,
        min_stock_alert integer,
        retail_price numeric(38,2) not null,
        wholesale_price numeric(38,2),
        created_at timestamp not null,
        deleted_at timestamp,
        updated_at timestamp not null,
        unit varchar(20),
        product_type varchar(30) not null,
        category_id char(36),
        deleted_by char(36),
        id char(36) not null,
        store_id char(36) not null,
        barcode varchar(50),
        part_type varchar(50),
        sku varchar(50),
        name varchar(200) not null,
        primary key (id)
    , constraint fk_products_store_id foreign key (store_id) references stores(id)
    , constraint fk_products_category_id foreign key (category_id) references product_categories(id)
    , constraint fk_products_deleted_by foreign key (deleted_by) references users(id)
);

CREATE TABLE IF NOT EXISTS purchase_items (
        new_retail_price numeric(12,2),
        quantity integer not null,
        total_cost numeric(14,2) not null,
        unit_cost numeric(12,2) not null,
        id char(36) not null,
        product_id char(36) not null,
        purchase_id char(36) not null,
        product_name_snapshot varchar(200) not null,
        primary key (id)
    , constraint fk_purchase_items_purchase_id foreign key (purchase_id) references purchases(id)
    , constraint fk_purchase_items_product_id foreign key (product_id) references products(id)
);

CREATE TABLE IF NOT EXISTS purchases (
        balance_due numeric(14,2) not null,
        discount_amount numeric(14,2) not null,
        paid_amount numeric(14,2) not null,
        subtotal numeric(14,2) not null,
        total_amount numeric(14,2) not null,
        created_at timestamp not null,
        deleted_at timestamp,
        payment_method varchar(30) not null,
        status varchar(30) not null,
        deleted_by char(36),
        id char(36) not null,
        received_by char(36) not null,
        store_id char(36) not null,
        supplier_id char(36),
        invoice_number varchar(50) not null unique,
        supplier_invoice_number varchar(50),
        notes TEXT,
        primary key (id)
    , constraint fk_purchases_store_id foreign key (store_id) references stores(id)
    , constraint fk_purchases_supplier_id foreign key (supplier_id) references suppliers(id)
    , constraint fk_purchases_received_by foreign key (received_by) references users(id)
    , constraint fk_purchases_deleted_by foreign key (deleted_by) references users(id)
);

CREATE TABLE IF NOT EXISTS repair_payments (
        amount numeric(12,2) not null,
        created_at timestamp not null,
        payment_method varchar(20) not null,
        payment_type varchar(30) not null,
        cashier_id char(36) not null,
        id char(36) not null,
        store_id char(36) not null,
        ticket_id char(36) not null,
        receipt_number varchar(50) not null unique,
        notes TEXT,
        primary key (id)
);

CREATE TABLE IF NOT EXISTS repair_ticket_parts (
        quantity integer not null,
        unit_cost numeric(12,2) not null,
        unit_price numeric(12,2) not null,
        warranty_days integer,
        created_at timestamp not null,
        id char(36) not null,
        product_id char(36) not null,
        ticket_id char(36) not null,
        primary key (id)
    , constraint fk_repair_ticket_parts_product_id foreign key (product_id) references products(id)
);

CREATE TABLE IF NOT EXISTS repair_ticket_photos (
        created_at timestamp not null,
        phase varchar(20) not null,
        id char(36) not null,
        ticket_id char(36) not null,
        uploaded_by char(36) not null,
        file_path TEXT not null,
        notes TEXT,
        primary key (id)
);

CREATE TABLE IF NOT EXISTS repair_ticket_status_history (
        created_at timestamp not null,
        id integer,
        from_status varchar(30),
        to_status varchar(30) not null,
        changed_by char(36) not null,
        ticket_id char(36) not null,
        notes TEXT,
        primary key (id)
);

CREATE TABLE IF NOT EXISTS repair_tickets (
        balance_due numeric(12,2) not null,
        deposit_amount numeric(12,2) not null,
        diagnostic_fee numeric(12,2) not null,
        estimated_cost numeric(12,2),
        has_sd_card boolean not null,
        has_sim_card boolean not null,
        is_software_service boolean not null,
        is_warranty_claim boolean not null,
        labor_cost numeric(12,2) not null,
        parts_cost numeric(12,2) not null,
        technician_commission_amount numeric(12,2),
        technician_commission_pct numeric(5,2),
        total_cost numeric(12,2) not null,
        warranty_days integer not null,
        created_at timestamp not null,
        deleted_at timestamp,
        delivered_at timestamp,
        passcode_wiped_at timestamp,
        updated_at timestamp not null,
        warranty_expires_at timestamp,
        status varchar(30) not null,
        assigned_technician_id char(36),
        created_by char(36) not null,
        customer_id char(36) not null,
        deleted_by char(36),
        device_brand_id char(36) not null,
        device_model_id char(36) not null,
        id char(36) not null,
        original_ticket_id char(36),
        store_id char(36) not null,
        color varchar(50),
        imei_or_serial varchar(50),
        ticket_number varchar(50) not null unique,
        condition_notes TEXT,
        inspection_checklist_json jsonb,
        passcode_or_pattern_encrypted TEXT,
        problem_description TEXT not null,
        proof_of_ownership_path TEXT,
        technician_diagnosis TEXT,
        primary key (id)
    , constraint fk_repair_tickets_customer_id foreign key (customer_id) references customers(id)
    , constraint fk_repair_tickets_device_brand_id foreign key (device_brand_id) references device_brands(id)
    , constraint fk_repair_tickets_device_model_id foreign key (device_model_id) references device_models(id)
);

CREATE TABLE IF NOT EXISTS sale_items (
        quantity integer not null,
        total_price numeric(12,2) not null,
        unit_cost numeric(12,2) not null,
        unit_price numeric(12,2) not null,
        warranty_months integer,
        imei_snapshot varchar(20),
        id char(36) not null,
        product_id char(36) not null,
        sale_id char(36) not null,
        stock_phone_id char(36),
        product_name_snapshot varchar(200) not null,
        primary key (id)
    , constraint fk_sale_items_sale_id foreign key (sale_id) references sales(id)
    , constraint fk_sale_items_product_id foreign key (product_id) references products(id)
    , constraint fk_sale_items_stock_phone_id foreign key (stock_phone_id) references stock_phones(id)
);

CREATE TABLE IF NOT EXISTS sales (
        change_amount numeric(14,2) not null,
        discount_amount numeric(14,2) not null,
        paid_amount numeric(14,2) not null,
        subtotal numeric(14,2) not null,
        tax_amount numeric(14,2) not null,
        total_amount numeric(14,2) not null,
        created_at timestamp not null,
        deleted_at timestamp,
        payment_method varchar(20) not null,
        status varchar(20) not null,
        cashier_id char(36) not null,
        customer_id char(36),
        deleted_by char(36),
        id char(36) not null,
        store_id char(36) not null,
        invoice_number varchar(50) not null unique,
        customer_name_snapshot varchar(150),
        notes TEXT,
        primary key (id)
    , constraint fk_sales_customer_id foreign key (customer_id) references customers(id)
);

CREATE TABLE IF NOT EXISTS stock_adjustments (
        adjusted_quantity integer not null,
        new_stock integer not null,
        previous_stock integer not null,
        created_at timestamp not null,
        id char(36) not null,
        product_id char(36) not null,
        store_id char(36) not null,
        user_id char(36) not null,
        reason varchar(50) not null,
        notes TEXT,
        primary key (id)
    , constraint fk_stock_adjustments_store_id foreign key (store_id) references stores(id)
    , constraint fk_stock_adjustments_product_id foreign key (product_id) references products(id)
    , constraint fk_stock_adjustments_user_id foreign key (user_id) references users(id)
);

CREATE TABLE IF NOT EXISTS stock_phones (
        battery_health_pct integer,
        purchase_price numeric(38,2) not null,
        ram_gb integer,
        sale_price numeric(38,2) not null,
        storage_capacity_gb integer,
        warranty_months integer,
        created_at timestamp not null,
        deleted_at timestamp,
        sold_at timestamp,
        updated_at timestamp not null,
        condition_grade varchar(20),
        condition_type varchar(20) not null,
        imei_1 varchar(20) not null,
        imei_2 varchar(20),
        status varchar(20) not null,
        deleted_by char(36),
        id char(36) not null,
        model_id char(36),
        product_id char(36) not null,
        store_id char(36) not null,
        color varchar(50),
        serial_number varchar(50),
        notes TEXT,
        primary key (id)
    , constraint fk_stock_phones_store_id foreign key (store_id) references stores(id)
    , constraint fk_stock_phones_product_id foreign key (product_id) references products(id)
    , constraint fk_stock_phones_model_id foreign key (model_id) references device_models(id)
    , constraint fk_stock_phones_deleted_by foreign key (deleted_by) references users(id)
);

CREATE TABLE IF NOT EXISTS stores (
        active boolean not null,
        created_at timestamp not null,
        updated_at timestamp not null,
        id char(36) not null,
        ai_number varchar(50),
        code varchar(50) not null unique,
        nif varchar(50),
        nis varchar(50),
        phone varchar(50),
        rc_number varchar(50),
        city varchar(100),
        state_wilaya varchar(100),
        name varchar(150) not null,
        legal_name varchar(200),
        address TEXT,
        primary key (id)
);

CREATE TABLE IF NOT EXISTS suppliers (
        active boolean not null,
        balance_due numeric(14,2) not null,
        total_paid numeric(14,2) not null,
        total_purchases numeric(14,2) not null,
        created_at timestamp not null,
        deleted_at timestamp,
        updated_at timestamp not null,
        deleted_by char(36),
        id char(36) not null,
        store_id char(36) not null,
        nif varchar(50),
        phone varchar(50) not null,
        phone_secondary varchar(50),
        rc_number varchar(50),
        city varchar(100),
        company_name varchar(150),
        name varchar(150) not null,
        address TEXT,
        notes TEXT,
        primary key (id)
    , constraint fk_suppliers_store_id foreign key (store_id) references stores(id)
    , constraint fk_suppliers_deleted_by foreign key (deleted_by) references users(id)
);

CREATE TABLE IF NOT EXISTS system_settings (
        updated_at timestamp not null,
        id char(36) not null,
        store_id char(36) not null,
        setting_key varchar(100) not null,
        description TEXT,
        setting_value TEXT,
        primary key (id)
);

CREATE TABLE IF NOT EXISTS used_phone_purchases (
        battery_health_pct integer,
        legal_declaration_signed boolean not null,
        purchase_price numeric(38,2) not null,
        created_at timestamp not null,
        deleted_at timestamp,
        updated_at timestamp not null,
        condition_grade varchar(20) not null,
        imei_1 varchar(20) not null,
        imei_2 varchar(20),
        seller_id_type varchar(30) not null,
        created_by char(36) not null,
        deleted_by char(36),
        device_model_id char(36) not null,
        id char(36) not null,
        stock_phone_id char(36),
        store_id char(36) not null,
        purchase_number varchar(50) not null unique,
        seller_phone varchar(50) not null,
        seller_full_name varchar(150) not null,
        notes TEXT,
        seller_address TEXT,
        seller_id_encrypted TEXT not null,
        seller_signature_data TEXT,
        primary key (id)
    , constraint fk_used_phone_purchases_store_id foreign key (store_id) references stores(id)
    , constraint fk_used_phone_purchases_device_model_id foreign key (device_model_id) references device_models(id)
    , constraint fk_used_phone_purchases_stock_phone_id foreign key (stock_phone_id) references stock_phones(id)
    , constraint fk_used_phone_purchases_created_by foreign key (created_by) references users(id)
    , constraint fk_used_phone_purchases_deleted_by foreign key (deleted_by) references users(id)
);

CREATE TABLE IF NOT EXISTS users (
        active boolean not null,
        commission_rate_pct numeric(38,2),
        is_technician boolean not null,
        created_at timestamp not null,
        deleted_at timestamp,
        last_login timestamp,
        updated_at timestamp not null,
        deleted_by char(36),
        id char(36) not null,
        store_id char(36) not null,
        phone varchar(50),
        username varchar(50) not null,
        email varchar(100),
        full_name varchar(150) not null,
        password_hash varchar(255) not null,
        primary key (id)
    , constraint fk_users_store_id foreign key (store_id) references stores(id)
    , constraint fk_users_deleted_by foreign key (deleted_by) references users(id)
);

-- ---------------- indexes ----------------
CREATE INDEX IF NOT EXISTS idx_audit_created ON audit_logs(created_at);
CREATE INDEX IF NOT EXISTS idx_audit_entity ON audit_logs(entity_type, entity_id);
CREATE INDEX IF NOT EXISTS idx_customers_phone ON customers(phone);
CREATE INDEX IF NOT EXISTS idx_customers_name ON customers(full_name);
CREATE INDEX IF NOT EXISTS idx_models_name ON device_models(model_name);
CREATE INDEX IF NOT EXISTS idx_products_barcode ON products(barcode);
CREATE INDEX IF NOT EXISTS idx_products_type ON products(product_type);
CREATE INDEX IF NOT EXISTS idx_products_store ON products(store_id);
CREATE INDEX IF NOT EXISTS idx_products_sku ON products(sku);
CREATE INDEX IF NOT EXISTS idx_stock_phones_imei2 ON stock_phones(imei_2);
CREATE INDEX IF NOT EXISTS idx_used_purchases_imei ON used_phone_purchases(imei_1);
CREATE INDEX IF NOT EXISTS idx_repair_imei ON repair_tickets(imei_or_serial);
CREATE INDEX IF NOT EXISTS idx_repair_status ON repair_tickets(status);
CREATE INDEX IF NOT EXISTS idx_repair_customer ON repair_tickets(customer_id);
CREATE INDEX IF NOT EXISTS idx_repair_technician ON repair_tickets(assigned_technician_id);
CREATE INDEX IF NOT EXISTS idx_repair_created ON repair_tickets(created_at);
CREATE INDEX IF NOT EXISTS idx_ticket_hist ON repair_ticket_status_history(ticket_id, created_at);
CREATE INDEX IF NOT EXISTS idx_sale_items_sale ON sale_items(sale_id);
CREATE INDEX IF NOT EXISTS idx_sales_store_created ON sales(store_id, created_at);
CREATE INDEX IF NOT EXISTS idx_sales_customer ON sales(customer_id);
CREATE INDEX IF NOT EXISTS idx_suppliers_store ON suppliers(store_id);
CREATE INDEX IF NOT EXISTS idx_suppliers_name ON suppliers(name);
CREATE INDEX IF NOT EXISTS idx_purchases_store ON purchases(store_id);
CREATE INDEX IF NOT EXISTS idx_purchases_supplier ON purchases(supplier_id);
CREATE INDEX IF NOT EXISTS idx_purchase_items_purchase ON purchase_items(purchase_id);
CREATE INDEX IF NOT EXISTS idx_purchase_items_product ON purchase_items(product_id);
CREATE INDEX IF NOT EXISTS idx_stock_adj_product ON stock_adjustments(product_id);
CREATE INDEX IF NOT EXISTS idx_stock_adj_created ON stock_adjustments(created_at);
CREATE INDEX IF NOT EXISTS idx_flexy_store ON flexy_transactions(store_id);
CREATE INDEX IF NOT EXISTS idx_blacklist_imei ON imei_blacklist(imei);
CREATE INDEX IF NOT EXISTS idx_settings_store ON system_settings(store_id);
CREATE INDEX IF NOT EXISTS idx_users_phone ON users(phone);
CREATE INDEX IF NOT EXISTS idx_users_email ON users(email);
CREATE UNIQUE INDEX IF NOT EXISTS uq_stock_phones_imei1 ON stock_phones(imei_1) WHERE deleted_at IS NULL AND status = 'IN_STOCK';
CREATE UNIQUE INDEX IF NOT EXISTS uq_user_store_username ON users(store_id, username);
CREATE UNIQUE INDEX IF NOT EXISTS uq_settings_store_key ON system_settings(store_id, setting_key);
