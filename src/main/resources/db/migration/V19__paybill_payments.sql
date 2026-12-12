-- V19__paybill_payments.sql

-- A payment code per tenancy. The last digit is a check digit (Luhn), so a mistyped code is recognised as invalid.
ALTER TABLE leases ADD COLUMN payment_code VARCHAR(12);

CREATE OR REPLACE FUNCTION payment_code_check_digit(body TEXT) RETURNS INT AS $$
DECLARE
    total INT := 0;
    i INT;
    d INT;
    doubled BOOLEAN := TRUE;
BEGIN
    FOR i IN REVERSE length(body)..1 LOOP
        d := substr(body, i, 1)::INT;
        IF doubled THEN
            d := d * 2;
            IF d > 9 THEN d := d - 9; END IF;
        END IF;
        total := total + d;
        doubled := NOT doubled;
    END LOOP;
    RETURN (10 - (total % 10)) % 10;
END;
$$ LANGUAGE plpgsql IMMUTABLE;

CREATE OR REPLACE FUNCTION new_payment_code() RETURNS VARCHAR AS $$
DECLARE
    attempt INT := 0;
    body_len INT := 5;
    body TEXT;
    candidate TEXT;
BEGIN
    LOOP
        attempt := attempt + 1;
        IF attempt > 15 AND body_len < 7 THEN
            body_len := body_len + 1;
            attempt := 1;
        END IF;
        body := (floor(random() * 9 * power(10, body_len - 1)) + power(10, body_len - 1))::BIGINT::TEXT;
        candidate := body || payment_code_check_digit(body)::TEXT;
        IF NOT EXISTS (SELECT 1 FROM leases WHERE payment_code = candidate) THEN
            RETURN candidate;
        END IF;
    END LOOP;
END;
$$ LANGUAGE plpgsql VOLATILE;

-- One row at a time, so each new code sees the ones already given out.
DO $$
DECLARE r RECORD;
BEGIN
    FOR r IN SELECT id FROM leases WHERE payment_code IS NULL LOOP
        UPDATE leases SET payment_code = new_payment_code() WHERE id = r.id;
    END LOOP;
END $$;

-- New leases get a code automatically, so the application code does not have to.
ALTER TABLE leases ALTER COLUMN payment_code SET DEFAULT new_payment_code();
ALTER TABLE leases ALTER COLUMN payment_code SET NOT NULL;
CREATE UNIQUE INDEX idx_leases_payment_code ON leases(payment_code);

-- Every Paybill or Till confirmation, stored before it is processed so that none can be lost.
CREATE TABLE c2b_transactions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    trans_id VARCHAR(40) NOT NULL UNIQUE,
    trans_type VARCHAR(30),
    shortcode VARCHAR(20),
    amount NUMERIC(12,2) NOT NULL,
    bill_ref VARCHAR(100),
    msisdn VARCHAR(100),
    payer_name VARCHAR(150),
    trans_time TIMESTAMP WITH TIME ZONE,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    status VARCHAR(20) NOT NULL,
    lease_id UUID REFERENCES leases(id),
    applied_amount NUMERIC(12,2) NOT NULL DEFAULT 0,
    note VARCHAR(500),
    resolved_at TIMESTAMP WITH TIME ZONE,
    resolved_by UUID REFERENCES users(id) ON DELETE SET NULL,
    CONSTRAINT chk_c2b_status CHECK (status IN ('RECEIVED', 'APPLIED', 'PARTIAL', 'UNMATCHED', 'RESOLVED'))
);
CREATE INDEX idx_c2b_waiting ON c2b_transactions(status) WHERE status IN ('PARTIAL', 'UNMATCHED', 'RECEIVED');
CREATE INDEX idx_c2b_time ON c2b_transactions(received_at DESC);
