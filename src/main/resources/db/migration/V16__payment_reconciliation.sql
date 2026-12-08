-- V16__payment_reconciliation.sql

-- What Safaricom actually sent, which can differ from what was requested.
ALTER TABLE payments ADD COLUMN received_amount NUMERIC(12,2);
ALTER TABLE payments ADD COLUMN needs_reconciliation BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE payments ADD COLUMN reconciled_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE payments ADD COLUMN reconciled_by UUID REFERENCES users(id) ON DELETE SET NULL;
ALTER TABLE payments ADD COLUMN reconciliation_note VARCHAR(500);

-- Payments already recorded as "received but not applied" join the queue.
UPDATE payments SET needs_reconciliation = TRUE
WHERE status = 'SUCCESS' AND result_description LIKE 'RECEIVED BUT NOT APPLIED%';

CREATE INDEX idx_payments_needs_reconciliation ON payments(needs_reconciliation) WHERE needs_reconciliation;
CREATE INDEX idx_payments_created ON payments(created_at DESC);
