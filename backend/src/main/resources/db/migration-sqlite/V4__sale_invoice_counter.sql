CREATE TABLE sale_invoice_counter (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    last_value INTEGER NOT NULL CHECK (last_value >= 0)
);
INSERT INTO sale_invoice_counter (id, last_value)
SELECT 1, COALESCE(MAX(CAST(invoice_number AS INTEGER)), 0)
FROM sales
WHERE invoice_number <> ''
  AND invoice_number NOT GLOB '*[^0-9]*';
