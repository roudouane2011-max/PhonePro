-- =====================================================================
--  PhonePro - SQLite seed data  (V2)
--
--  Ported from the old PostgreSQL migrations V1 + V2.
--  Everything uses INSERT OR IGNORE so this file is safe to re-run.
--
--  Default store id : a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d
--  Default users    : admin (0550000001) and technicien (0550000002)
--  Their password hash comes from the original project. If you do not know
--  the password, use the emergency PIN (scripts/show-emergency-pin.ps1).
-- =====================================================================


-- ---------------- store ----------------
INSERT OR IGNORE INTO stores (id, code, name, phone, address, city, state_wilaya, active, created_at, updated_at)
VALUES ('a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'MAIN', 'PhonePro Flagship Store', '0550000000', 'Rue de la Liberté',
        'El Meniaa', 'El Meniaa', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);

-- ---------------- product categories ----------------
INSERT OR IGNORE INTO product_categories (id, code, name, description)
VALUES
    ('90831ec6-eb55-56ea-a036-f93f1346d92f', 'PHONES', 'هواتف نقالة', 'هواتف ذكية جديدة ومستعملة'),
    ('1445f47b-9041-524f-8ad0-92789b726062', 'SPARE_PARTS', 'قطع غيار', 'شاشات، بطاريات، كونيكتور، كاميرات'),
    ('be1001e2-c4f7-5213-9c86-d03215e119ff', 'ACCESSORIES', 'إكسسوارات', 'أغطية، حماية شاشة، شواحن، سماعات'),
    ('a9e4cb07-14a3-54aa-8e06-d8806ab057e3', 'SERVICES', 'خدمات وصيانة', 'إصلاح هاردوير وسوفتوير وفلاش'),
    ('978e3344-c5c8-5a29-a5f3-76b7b04919d7', 'SCREENS', 'شاشات العرض (Afficheurs)', 'شاشات أصلية وتجارية OLED, LCD'),
    ('f75f24a6-ab07-54d1-b1a1-8db1d5349fc1', 'BATTERIES', 'بطاريات (Batteries)', 'بطاريات هواتف أصلية وعالية السعة'),
    ('3c368c73-0c6d-5127-b134-344c041798fb', 'CHARGERS', 'شواحن وكابلات (Chargeurs)', 'شواحن سريعة وكابلات Type-C و Lightning'),
    ('f85aa454-a0e6-5955-bb7c-49ecb8fe782a', 'COVERS', 'أغطية وحماية (Pochettes & Verres)', 'كفرات سيليكون وواقيات شاشة 9D'),
    ('9af8d62a-baca-58d3-a3d7-d113e3d89cca', 'AUDIO', 'سماعات وصوتيات (Écouteurs)', 'سماعات بلوتوث TWS وسماعات سلكية');

-- ---------------- device brands ----------------
INSERT OR IGNORE INTO device_brands (id, name, active, created_at)
VALUES
    ('8a378c91-6cad-5602-a8c7-39d7ac4d72cd', 'Apple', 1, CURRENT_TIMESTAMP),
    ('221ffc9a-9703-50a2-87b4-f97dd06acdd4', 'Samsung', 1, CURRENT_TIMESTAMP),
    ('98d3c2c2-8a75-54d5-b763-4fce1a636a62', 'Xiaomi', 1, CURRENT_TIMESTAMP),
    ('78194b53-06d2-5331-be3b-9822a9343d18', 'Oppo', 1, CURRENT_TIMESTAMP),
    ('e0c2c516-d756-583c-a9c7-c18486d199ee', 'Realme', 1, CURRENT_TIMESTAMP),
    ('7f1f2ba5-c1f6-5a38-a7f7-cb23427dc057', 'Infinix', 1, CURRENT_TIMESTAMP),
    ('f9d1cb52-2877-5ca7-9977-d5fe9f994a3b', 'Tecno', 1, CURRENT_TIMESTAMP),
    ('57ab3d00-8579-5925-8e5e-76a93c8178a1', 'Huawei', 1, CURRENT_TIMESTAMP),
    ('9a2ae9ad-c3a6-54f0-aaf6-9b8ce06f4fa0', 'Google', 1, CURRENT_TIMESTAMP),
    ('e96fc42c-c6df-5181-adc9-ced65f065ad0', 'OnePlus', 1, CURRENT_TIMESTAMP);

-- ---------------- legal / shop settings ----------------
INSERT OR IGNORE INTO system_settings (id, store_id, setting_key, setting_value, description, updated_at)
VALUES
    ('04c727f1-b4fc-5778-848c-5bbcc58dcb59', 'a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'abandoned_device_days', '60', 'مدة احتفاظ المحل بالأجهزة المصلحة غير المستلمة بالأيام', CURRENT_TIMESTAMP),
    ('64321043-276d-53d6-80e1-d5ff4b671955', 'a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'abandoned_device_daily_fee', '50.00', 'رسوم الحفظ والحراسة اليومية بعد انقضاء المهلة (دج)', CURRENT_TIMESTAMP),
    ('e903a297-15c0-5210-83bb-ac82c37d66d6', 'a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'diagnostic_fee_default', '500.00', 'رسوم الكشف والتشخيص الافتراضية في حال رفض السعر (دج)', CURRENT_TIMESTAMP),
    ('4f2fea47-7461-5186-b98f-322e1778cd1a', 'a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'abandoned_legal_disclaimer', 'تعتبر الأجهزة المسلمة للإصلاح أمانة ووديعة تحت الحفظ. في حال عدم الاستلام بعد انقضاء المدة المحددة، تطبق رسوم الحفظ اليومية، ويحق للمحل ممارسة حق الحبس القانوني وفقاً للتشريع الجزائري لاستيفاء مصاريف الإصلاح والحراسة.', 'الصيغة القانونية المطبوعة في تذكرة الاستلام', CURRENT_TIMESTAMP);

-- ---------------- flexy operators ----------------
INSERT OR IGNORE INTO flexy_operators (id, store_id, operator_code, name, current_balance, commission_pct, active, updated_at)
VALUES
    ('d86939af-90d9-53cc-ad40-4f21ee04e697', 'a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'MOBILIS', 'موبيليس - Mobilis', 0.00, 1.50, 1, CURRENT_TIMESTAMP),
    ('2b08c2b6-e30c-525d-bf7d-4e89e6b7c327', 'a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'DJEZZY', 'جيزي - Djezzy', 0.00, 1.50, 1, CURRENT_TIMESTAMP),
    ('6d9d90b3-fad8-539c-8649-97a2906f5d39', 'a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'OOREDOO', 'أوريدو - Ooredoo', 0.00, 1.50, 1, CURRENT_TIMESTAMP);

-- ---------------- default users ----------------
-- admin      : 00000000-...-0001 / 0550000001
-- technicien : 00000000-...-0002 / 0550000002  (is_technician = 1)
INSERT OR IGNORE INTO users (id, store_id, username, password_hash, full_name, phone,
                             is_technician, commission_rate_pct, active, created_at, updated_at)
VALUES
    ('00000000-0000-0000-0000-000000000001', 'a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'admin', '$2a$10$w8kZ98d66TzS3X22xT7pcehV1lOcf6eQ6Yf78HkRz2z93rXnS2hSm',
     'Admin Responsable', '0550000001', 0, 0.00, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('00000000-0000-0000-0000-000000000002', 'a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d', 'technicien', '$2a$10$w8kZ98d66TzS3X22xT7pcehV1lOcf6eQ6Yf78HkRz2z93rXnS2hSm',
     'Fouad Expert Réparation', '0550000002', 1, 0.00, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);

-- ---------------- sample supplier ----------------
INSERT OR IGNORE INTO suppliers (id, store_id, name, company_name, phone, address,
                                balance_due, total_paid, total_purchases, active, created_at, updated_at)
VALUES ('b2c3d4e5-f6a7-8b9c-0d1e-2f3a4b5c6d7e', 'a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d',
        'مؤسسة التاج لقطع غيار الهواتف (Al Taj Spare Parts)', 'EURL Al Taj Telecom',
        '0560123456', 'حي بلفور، الحراش، الجزائر', 0.00, 0.00, 0.00, 1,
        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
