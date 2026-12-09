-- V18__mpesa_status_checks.sql
ALTER TABLE payments ADD COLUMN last_checked_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE payments ADD COLUMN check_attempts INTEGER NOT NULL DEFAULT 0;
