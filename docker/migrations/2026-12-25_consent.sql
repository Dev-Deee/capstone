-- Consent: withdrawal, GPS (purpose-specific) consent state, and the
-- CONSENT_WITHDRAWN audit action (renamed from CONSENT_REVOKED, never written).
--   docker exec -i cadence_db psql -U postgres -d cadence_db < docker/migrations/2026-12-25_consent.sql
-- Run after 2026-12-24_override-monitoring.sql (release order: docs/RELEASE_NOTES.md).
-- Safe to re-run. Run before deploying: Hibernate's ddl-auto=update neither
-- widens an existing CHECK constraint nor adds a NOT NULL column to a table with rows.
--
-- Note for existing data: accounts created by accepting a staff invite were
-- never asked for consent (consent_given = false). After this release they can
-- sign in but are asked to agree to the privacy notice before anything else.

BEGIN;

ALTER TABLE app_user ADD COLUMN IF NOT EXISTS consent_withdrawn_at TIMESTAMP;
ALTER TABLE app_user ADD COLUMN IF NOT EXISTS gps_consent_given BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE app_user ADD COLUMN IF NOT EXISTS gps_consent_version VARCHAR(255);
ALTER TABLE app_user ADD COLUMN IF NOT EXISTS gps_consent_timestamp TIMESTAMP;

-- No CONSENT_REVOKED rows exist (nothing ever wrote it); renamed defensively all the same.
ALTER TABLE audit_log DROP CONSTRAINT IF EXISTS audit_log_action_check;
UPDATE audit_log SET action = 'CONSENT_WITHDRAWN' WHERE action = 'CONSENT_REVOKED';
ALTER TABLE audit_log ADD CONSTRAINT audit_log_action_check
    CHECK (action IN ('CREATE', 'UPDATE', 'DELETE', 'APPROVE', 'DENY', 'OVERRIDE', 'EXPORT', 'LOGIN', 'LOGIN_FAILED', 'LOGOUT', 'CONSENT_GIVEN', 'CONSENT_WITHDRAWN', 'ACCOUNT_LOCKED', 'INSTITUTION_CREATED', 'PLATFORM_ACCESS'));

COMMIT;
