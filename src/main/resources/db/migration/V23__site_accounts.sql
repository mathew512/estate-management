-- V23__site_accounts.sql
-- Visitor accounts for the public website. Separate from users: they can never reach the staff app or its data.
CREATE TABLE site_accounts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    full_name VARCHAR(100) NOT NULL,
    email VARCHAR(150) NOT NULL,
    phone_number VARCHAR(20) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_login_at TIMESTAMP WITH TIME ZONE
);
CREATE UNIQUE INDEX uq_site_accounts_email ON site_accounts (lower(email));

-- Only a fingerprint (SHA-256) of each token is stored, so a copy of the database cannot be used to sign in.
CREATE TABLE site_sessions (
    token_hash VARCHAR(64) PRIMARY KEY,
    account_id UUID NOT NULL REFERENCES site_accounts(id) ON DELETE CASCADE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_site_sessions_account ON site_sessions(account_id);
CREATE INDEX idx_site_sessions_expiry ON site_sessions(expires_at);

-- Which account sent an enquiry. Deleting an account keeps the enquiry but forgets the link.
ALTER TABLE enquiries ADD COLUMN site_account_id UUID REFERENCES site_accounts(id) ON DELETE SET NULL;
