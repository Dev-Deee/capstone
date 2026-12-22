-- Phone verification limits: wrong-code attempts, the number (hashed) and IP
-- (hashed) a code was sent for, and whether every send attempt failed.
-- ddl-auto=update can't add NOT NULL columns to a table that has rows, so run
-- this before deploying:
--   docker exec -i cadence_db psql -U postgres -d cadence_db < docker/migrations/2026-12-23_phone-verification-limits.sql
-- Safe to re-run. Existing codes keep working until they expire (10 minutes);
-- they have no number hash, so verifying one asks for a new code.

BEGIN;

ALTER TABLE phone_verification_token ADD COLUMN IF NOT EXISTS attempts INTEGER NOT NULL DEFAULT 0;
ALTER TABLE phone_verification_token ADD COLUMN IF NOT EXISTS phone_hash VARCHAR(255);
ALTER TABLE phone_verification_token ADD COLUMN IF NOT EXISTS ip_hash VARCHAR(255);
ALTER TABLE phone_verification_token ADD COLUMN IF NOT EXISTS send_failed BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_phone_verification_token_phone_hash ON phone_verification_token (phone_hash, created_at);
CREATE INDEX IF NOT EXISTS idx_phone_verification_token_ip_hash ON phone_verification_token (ip_hash, created_at);

COMMIT;
