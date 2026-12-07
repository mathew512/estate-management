-- V15__audit_privacy.sql

-- The other person involved in an event, for example who a complaint was assigned to.
ALTER TABLE audit_log ADD COLUMN subject_id UUID;

-- Security events about people who are not logged in. Unlike the audit log this table is cleaned.
CREATE TABLE security_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    kind VARCHAR(30) NOT NULL,
    user_id UUID REFERENCES users(id) ON DELETE SET NULL,
    attempted_email VARCHAR(254),
    ip_address VARCHAR(64),
    detail VARCHAR(200) NOT NULL
);
CREATE INDEX idx_security_events_time ON security_events(occurred_at DESC);
CREATE INDEX idx_security_events_kind ON security_events(kind, occurred_at DESC);

-- One-time scrub of personal data already in the log. The protection is lifted for this block only.
ALTER TABLE audit_log DISABLE TRIGGER audit_log_no_update_delete;

UPDATE audit_log a SET subject_id = u.id
FROM users u
WHERE a.action = 'COMPLAINT_ASSIGNED' AND a.summary LIKE 'Assigned to ' || u.email || '%';

UPDATE audit_log SET summary = 'Login attempts were blocked' WHERE action = 'LOGIN_BLOCKED';

UPDATE audit_log SET summary = regexp_replace(summary, ' for [A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$', '')
WHERE action = 'USER_CREATED';

UPDATE audit_log SET summary = regexp_replace(summary, ' of [A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$', '')
WHERE action IN ('USER_DEACTIVATED', 'USER_REACTIVATED', 'USER_PASSWORD_RESET_BY_ADMIN');

UPDATE audit_log SET summary = regexp_replace(summary, '^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,} changed', 'Changed')
WHERE action = 'USER_PASSWORD_CHANGED';

UPDATE audit_log SET summary = regexp_replace(summary, '^Assigned to [A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}', 'Assigned to a staff member')
WHERE action = 'COMPLAINT_ASSIGNED';

UPDATE audit_log SET summary = regexp_replace(summary, '[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}', '[email removed]', 'g')
WHERE summary ~ '@';

UPDATE audit_log SET actor_label = CASE
    WHEN actor_id IS NOT NULL THEN 'USER'
    WHEN actor_label = 'SYSTEM' THEN 'SYSTEM'
    ELSE 'UNKNOWN'
END;

ALTER TABLE audit_log ENABLE TRIGGER audit_log_no_update_delete;

-- If the protection is not back on, this migration fails and nothing above is kept.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_trigger
                   WHERE tgrelid = 'audit_log'::regclass
                     AND tgname = 'audit_log_no_update_delete'
                     AND tgenabled = 'O') THEN
        RAISE EXCEPTION 'The audit log protection was not restored';
    END IF;
END $$;
