-- V14__enquiry_handling.sql
ALTER TABLE enquiries ADD COLUMN note VARCHAR(1000);
ALTER TABLE enquiries ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE enquiries ADD COLUMN handled_by UUID REFERENCES users(id) ON DELETE SET NULL;
ALTER TABLE enquiries ADD CONSTRAINT chk_enquiries_status CHECK (status IN ('NEW', 'CONTACTED', 'CLOSED'));
CREATE INDEX idx_enquiries_created ON enquiries(created_at);
