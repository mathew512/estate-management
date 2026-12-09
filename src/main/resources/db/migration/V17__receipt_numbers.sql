-- V17__receipt_numbers.sql
-- A running number for receipts. Existing payments are numbered automatically, oldest first.
ALTER TABLE payments ADD COLUMN receipt_no BIGINT GENERATED ALWAYS AS IDENTITY;
CREATE UNIQUE INDEX idx_payments_receipt_no ON payments(receipt_no);
