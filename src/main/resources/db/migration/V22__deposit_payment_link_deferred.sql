-- V22__deposit_payment_link_deferred.sql
-- The payment row is written when the transaction ends, so the link to it must be checked then, not immediately.
ALTER TABLE lease_deposit_entries DROP CONSTRAINT IF EXISTS lease_deposit_entries_payment_id_fkey;
ALTER TABLE lease_deposit_entries
    ADD CONSTRAINT lease_deposit_entries_payment_id_fkey
    FOREIGN KEY (payment_id) REFERENCES payments(id) DEFERRABLE INITIALLY DEFERRED;
