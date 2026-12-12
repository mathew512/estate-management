-- V20__tenant_credit.sql

-- Payments can now be paid from a credit balance (CREDIT) or from a held deposit (DEPOSIT).
DO $$
DECLARE c RECORD;
BEGIN
    FOR c IN SELECT conname FROM pg_constraint
             WHERE conrelid = 'payments'::regclass AND contype = 'c'
               AND pg_get_constraintdef(oid) ILIKE '%method%'
    LOOP
        EXECUTE format('ALTER TABLE payments DROP CONSTRAINT %I', c.conname);
    END LOOP;
END $$;
ALTER TABLE payments ADD CONSTRAINT chk_payments_method
    CHECK (method IN ('MPESA', 'BANK', 'CASH', 'CREDIT', 'DEPOSIT'));

-- Money held for a tenant. Positive amounts are money held; negative ones are money used or paid back.
-- The balance is the sum, and the application never lets it go below zero.
CREATE TABLE tenant_credit_entries (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id),
    amount NUMERIC(12,2) NOT NULL,
    kind VARCHAR(20) NOT NULL,
    source_c2b_id UUID REFERENCES c2b_transactions(id),
    source_payment_id UUID,
    invoice_id UUID REFERENCES invoices(id),
    note VARCHAR(500),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID REFERENCES users(id) ON DELETE SET NULL,
    CONSTRAINT chk_credit_kind CHECK (kind IN ('OVERPAYMENT', 'APPLIED', 'REFUNDED', 'ADJUSTMENT')),
    CONSTRAINT chk_credit_amount CHECK (amount <> 0)
);
CREATE INDEX idx_credit_tenant ON tenant_credit_entries(tenant_id, created_at DESC);
