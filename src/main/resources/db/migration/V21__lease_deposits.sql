-- V21__lease_deposits.sql

-- What happened to a lease's deposit. Money held is the sum: received is positive, everything else negative.
CREATE TABLE lease_deposit_entries (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    lease_id UUID NOT NULL REFERENCES leases(id),
    amount NUMERIC(12,2) NOT NULL,
    kind VARCHAR(20) NOT NULL,
    category VARCHAR(20),
    invoice_id UUID REFERENCES invoices(id),
    payment_id UUID REFERENCES payments(id),
    note VARCHAR(500),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID REFERENCES users(id) ON DELETE SET NULL,
    CONSTRAINT chk_deposit_kind CHECK (kind IN ('RECEIVED', 'DEDUCTION', 'APPLIED', 'REFUNDED')),
    CONSTRAINT chk_deposit_sign CHECK ((kind = 'RECEIVED' AND amount > 0) OR (kind <> 'RECEIVED' AND amount < 0))
);
CREATE INDEX idx_deposit_lease ON lease_deposit_entries(lease_id, created_at DESC);
