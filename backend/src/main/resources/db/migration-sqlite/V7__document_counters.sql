-- =====================================================================
--  PhonePro - document number counters (V7, Phase 0 fix 5)
--
--  Repair ticket numbers (REP), repair receipt numbers (REC) and
--  used-phone purchase numbers (UPP) used to be random 5-digit suffixes
--  under a unique constraint with no retry: collisions surfaced as failed
--  creations (~39% chance of at least one by ~300 tickets).
--
--  One row per counter key "<PREFIX>-<YEAR>", incremented atomically
--  inside the caller's transaction (the same pattern as
--  sale_invoice_counter in V4). The rows for the current year are seeded
--  here from the highest number already issued in each table, so the
--  runtime path is a plain UPDATE + SELECT; DocumentNumberService only
--  creates a row lazily when a new year starts.
-- =====================================================================
CREATE TABLE IF NOT EXISTS document_counters (
    counter_key TEXT PRIMARY KEY,
    last_value  INTEGER NOT NULL CHECK (last_value >= 0)
);

INSERT OR IGNORE INTO document_counters (counter_key, last_value)
SELECT 'REP-' || strftime('%Y', 'now'),
       COALESCE(MAX(CAST(substr(ticket_number, 10) AS INTEGER)), 0)
FROM repair_tickets
WHERE ticket_number LIKE 'REP-' || strftime('%Y', 'now') || '-%'
  AND substr(ticket_number, 10) NOT GLOB '*[^0-9]*';

INSERT OR IGNORE INTO document_counters (counter_key, last_value)
SELECT 'REC-' || strftime('%Y', 'now'),
       COALESCE(MAX(CAST(substr(receipt_number, 10) AS INTEGER)), 0)
FROM repair_payments
WHERE receipt_number LIKE 'REC-' || strftime('%Y', 'now') || '-%'
  AND substr(receipt_number, 10) NOT GLOB '*[^0-9]*';

INSERT OR IGNORE INTO document_counters (counter_key, last_value)
SELECT 'UPP-' || strftime('%Y', 'now'),
       COALESCE(MAX(CAST(substr(purchase_number, 10) AS INTEGER)), 0)
FROM used_phone_purchases
WHERE purchase_number LIKE 'UPP-' || strftime('%Y', 'now') || '-%'
  AND substr(purchase_number, 10) NOT GLOB '*[^0-9]*';
