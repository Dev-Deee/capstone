-- PRD Sections 4.1, 13.3 and 14: at-risk attendance flags (B1).
--
-- ddl-auto=update creates the attendance_flag table on its own (with its own
-- checks on flag_type and status), but never rewrites CHECK constraints on
-- existing @Enumerated(STRING) columns. So the new notification type
-- AT_RISK_FLAG_RAISED and the new permission VIEW_AT_RISK_FLAGS need these two
-- constraints rebuilt, each listing every value. No existing rows change.
--
-- Release order: run after 2026-12-25_consent.sql (docs/RELEASE_NOTES.md, step 7).
-- Both constraints were last rebuilt by 2026-12-24_override-monitoring.sql, and
-- the later rebuild wins, so this file must sort after it.
--   docker exec -i cadence_db psql -U postgres -d cadence_db < docker/migrations/2026-12-26_at-risk-flags.sql
-- MigrationConstraintsTest checks that the last rebuild in filename order lists
-- every enum value. Safe to run twice.

BEGIN;

ALTER TABLE admin_role_permission DROP CONSTRAINT IF EXISTS admin_role_permission_permission_check;
ALTER TABLE admin_role_permission ADD CONSTRAINT admin_role_permission_permission_check
    CHECK (permission IN (
        'MANAGE_COHORTS', 'MANAGE_SUBJECTS', 'MANAGE_FACILITATOR_ASSIGNMENTS', 'MANAGE_INVITE_CODES',
        'MANAGE_RESUMPTION_CODES', 'VIEW_FEEDBACK', 'MANAGE_USERS', 'VIEW_INSTITUTION_ANALYTICS',
        'MANAGE_ASSIGNMENTS', 'MANAGE_ENROLLMENTS', 'MANAGE_COURSES',
        'REVIEW_ATTENDANCE_OVERRIDES',
        'VIEW_AT_RISK_FLAGS'
    ));

ALTER TABLE notification DROP CONSTRAINT IF EXISTS notification_type_check;
ALTER TABLE notification ADD CONSTRAINT notification_type_check
    CHECK (type IN ('ATTENDANCE_OVERRIDDEN', 'COHORT_CHANGED', 'INVITE_ACCEPTED', 'SUBMISSION_SENT_BACK',
                    'GRADES_RELEASED', 'COURSE_PUBLISHED',
                    'ASSIGNMENT_DUE_SOON', 'ASSIGNMENT_OVERDUE', 'REDO_DUE_SOON', 'REVIEW_WAITING_DIGEST',
                    'NEW_MESSAGE', 'ANNOUNCEMENT_POSTED',
                    'STUDENT_ADDED_TO_ANOTHER_COHORT',
                    'OVERRIDE_REVIEW_FLAGGED',
                    'AT_RISK_FLAG_RAISED'));

COMMIT;
