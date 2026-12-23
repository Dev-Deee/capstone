-- Item 4b: a student may hold several active cohorts per institution.
-- (student, cohort) stays unique; no data changes.
--
-- Admins get an informational alert when a student gains a cohort alongside
-- another one here, so notification.type gains STUDENT_ADDED_TO_ANOTHER_COHORT.
-- ddl-auto never widens a CHECK on an @Enumerated(STRING) column, so the
-- constraint is rebuilt listing every NotificationType value. Run after
-- 2026-11-27_messaging.sql. Safe to run twice:
--   docker exec -i cadence_db psql -U postgres -d cadence_db < docker/migrations/2026-12-23_several-cohorts-alert.sql

BEGIN;

ALTER TABLE notification DROP CONSTRAINT IF EXISTS notification_type_check;
ALTER TABLE notification ADD CONSTRAINT notification_type_check
    CHECK (type IN ('ATTENDANCE_OVERRIDDEN', 'COHORT_CHANGED', 'INVITE_ACCEPTED', 'SUBMISSION_SENT_BACK',
                    'GRADES_RELEASED', 'COURSE_PUBLISHED',
                    'ASSIGNMENT_DUE_SOON', 'ASSIGNMENT_OVERDUE', 'REDO_DUE_SOON', 'REVIEW_WAITING_DIGEST',
                    'NEW_MESSAGE', 'ANNOUNCEMENT_POSTED',
                    'STUDENT_ADDED_TO_ANOTHER_COHORT'));

COMMIT;
