-- PRD Section 6.6: manual-override rate monitoring.
--
-- 1. attendance_record.overridden_by: who made a manual override. Backfilled
--    from the audit log: each class override wrote an OVERRIDE row on
--    AttendanceRecord with the actor's public id. The latest such row per
--    record is used (it matches the record's current state). A row the backfill
--    can't match (no audit row, or an actor that no longer resolves to a user)
--    stays NULL; the counts are printed. Only NULL values are filled, so a rerun
--    changes nothing.
-- 2. ddl-auto=update creates override_review_flag and override_review_flag_cohort
--    on its own, but never rewrites CHECK constraints on existing
--    @Enumerated(STRING) columns, so the new permission and notification type
--    need the two constraints rebuilt, each listing every value.
--
-- Release order (both rebuild notification_type_check and the later rebuild wins,
-- so this file, which lists every value including STUDENT_ADDED_TO_ANOTHER_COHORT,
-- must run second):
--   1. docker exec -i cadence_db psql -U postgres -d cadence_db < docker/migrations/2026-12-23_several-cohorts-alert.sql
--   2. docker exec -i cadence_db psql -U postgres -d cadence_db < docker/migrations/2026-12-24_override-monitoring.sql
-- MigrationConstraintsTest checks that the last rebuild in filename order lists
-- every enum value. Safe to run twice.

BEGIN;

ALTER TABLE attendance_record
    ADD COLUMN IF NOT EXISTS overridden_by bigint REFERENCES app_user (id);

DO $$
DECLARE
    total_overrides integer;
    filled integer;
    unmatched integer;
BEGIN
    WITH latest AS (
        SELECT DISTINCT ON (a.entity_public_id) a.entity_public_id, a.actor_public_id
        FROM audit_log a
        WHERE a.entity_type = 'AttendanceRecord' AND a.action = 'OVERRIDE' AND a.actor_public_id IS NOT NULL
        ORDER BY a.entity_public_id, a.created_at DESC, a.id DESC
    )
    UPDATE attendance_record r
    SET overridden_by = u.id
    FROM latest l
    JOIN app_user u ON u.public_id::text = l.actor_public_id
    WHERE r.overridden_by IS NULL
      AND r.verification_method = 'MANUAL_OVERRIDE'
      AND r.public_id::text = l.entity_public_id;
    GET DIAGNOSTICS filled = ROW_COUNT;

    SELECT count(*) INTO total_overrides FROM attendance_record WHERE verification_method = 'MANUAL_OVERRIDE';
    SELECT count(*) INTO unmatched FROM attendance_record
        WHERE verification_method = 'MANUAL_OVERRIDE' AND overridden_by IS NULL;
    RAISE NOTICE 'overridden_by backfill: % manual overrides, % filled now, % left NULL (no matching audit row)',
        total_overrides, filled, unmatched;
END $$;

CREATE INDEX IF NOT EXISTS idx_attendance_record_overridden_by ON attendance_record (overridden_by);

ALTER TABLE admin_role_permission DROP CONSTRAINT IF EXISTS admin_role_permission_permission_check;
ALTER TABLE admin_role_permission ADD CONSTRAINT admin_role_permission_permission_check
    CHECK (permission IN (
        'MANAGE_COHORTS', 'MANAGE_SUBJECTS', 'MANAGE_FACILITATOR_ASSIGNMENTS', 'MANAGE_INVITE_CODES',
        'MANAGE_RESUMPTION_CODES', 'VIEW_FEEDBACK', 'MANAGE_USERS', 'VIEW_INSTITUTION_ANALYTICS',
        'MANAGE_ASSIGNMENTS', 'MANAGE_ENROLLMENTS', 'MANAGE_COURSES',
        'REVIEW_ATTENDANCE_OVERRIDES'
    ));

ALTER TABLE notification DROP CONSTRAINT IF EXISTS notification_type_check;
ALTER TABLE notification ADD CONSTRAINT notification_type_check
    CHECK (type IN ('ATTENDANCE_OVERRIDDEN', 'COHORT_CHANGED', 'INVITE_ACCEPTED', 'SUBMISSION_SENT_BACK',
                    'GRADES_RELEASED', 'COURSE_PUBLISHED',
                    'ASSIGNMENT_DUE_SOON', 'ASSIGNMENT_OVERDUE', 'REDO_DUE_SOON', 'REVIEW_WAITING_DIGEST',
                    'NEW_MESSAGE', 'ANNOUNCEMENT_POSTED',
                    'STUDENT_ADDED_TO_ANOTHER_COHORT',
                    'OVERRIDE_REVIEW_FLAGGED'));

COMMIT;
