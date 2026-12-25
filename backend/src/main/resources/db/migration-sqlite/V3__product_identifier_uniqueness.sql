-- Reserved identifiers include archived products to prevent ambiguous reuse.
CREATE UNIQUE INDEX uq_products_store_barcode_norm ON products (store_id, trim(barcode)) WHERE barcode IS NOT NULL AND trim(barcode) <> '';
CREATE UNIQUE INDEX uq_products_store_sku_norm ON products (store_id, upper(trim(sku))) WHERE sku IS NOT NULL AND trim(sku) <> '';
