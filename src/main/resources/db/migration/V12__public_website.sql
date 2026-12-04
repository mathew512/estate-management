-- V12__public_website.sql

-- Nothing is shown on the public website unless a manager switches it on.
ALTER TABLE properties ADD COLUMN public_listing BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE enquiries (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    kind VARCHAR(20) NOT NULL,
    full_name VARCHAR(100) NOT NULL,
    phone_number VARCHAR(20) NOT NULL,
    email VARCHAR(150),
    message TEXT NOT NULL,
    unit_id UUID REFERENCES units(id),
    status VARCHAR(20) NOT NULL DEFAULT 'NEW',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_enquiries_status ON enquiries(status, created_at DESC);
