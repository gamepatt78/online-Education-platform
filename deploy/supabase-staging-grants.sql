-- Run as the staging schema owner after authorized Flyway V1–V15.
-- The staging runtime and diagnostics login roles must already exist.
BEGIN;
REVOKE ALL ON SCHEMA learnspace_staging FROM PUBLIC, anon, authenticated;
GRANT USAGE ON SCHEMA learnspace_staging TO learnspace_staging_runtime, learnspace_staging_diagnostics;
GRANT USAGE ON SCHEMA extensions TO learnspace_staging_runtime;

GRANT SELECT ON
    learnspace_staging.users, learnspace_staging.password_resets, learnspace_staging.admissions,
    learnspace_staging.feedback, learnspace_staging.payments, learnspace_staging.exam_logs,
    learnspace_staging.exam_submissions, learnspace_staging.monitoring_images,
    learnspace_staging.legacy_courses, learnspace_staging.legacy_enrollments,
    learnspace_staging.legacy_attendance, learnspace_staging.legacy_certificates,
    learnspace_staging.legacy_assignments, learnspace_staging.legacy_submissions,
    learnspace_staging.legacy_categories, learnspace_staging.legacy_notifications,
    learnspace_staging.legacy_quizzes, learnspace_staging.legacy_exam_results,
    learnspace_staging.platform_settings, learnspace_staging.official_exams,
    learnspace_staging.official_exam_attempts, learnspace_staging.assignment_work,
    learnspace_staging.assignment_attachments
TO learnspace_staging_runtime;

GRANT SELECT ON learnspace_staging.flyway_schema_history TO learnspace_staging_runtime, learnspace_staging_diagnostics;

GRANT INSERT ON
    learnspace_staging.users, learnspace_staging.password_resets, learnspace_staging.admissions,
    learnspace_staging.feedback, learnspace_staging.exam_logs, learnspace_staging.exam_submissions,
    learnspace_staging.monitoring_images, learnspace_staging.platform_settings,
    learnspace_staging.official_exams, learnspace_staging.official_exam_attempts,
    learnspace_staging.assignment_work, learnspace_staging.assignment_attachments
TO learnspace_staging_runtime;

GRANT UPDATE ON
    learnspace_staging.users, learnspace_staging.password_resets, learnspace_staging.platform_settings,
    learnspace_staging.legacy_courses, learnspace_staging.legacy_enrollments,
    learnspace_staging.legacy_attendance, learnspace_staging.legacy_certificates,
    learnspace_staging.legacy_assignments, learnspace_staging.legacy_categories,
    learnspace_staging.legacy_notifications, learnspace_staging.legacy_exam_results,
    learnspace_staging.official_exams, learnspace_staging.official_exam_attempts, learnspace_staging.assignment_work
TO learnspace_staging_runtime;

GRANT USAGE ON
    SEQUENCE learnspace_staging.users_id_seq, learnspace_staging.password_resets_id_seq,
    learnspace_staging.admissions_id_seq, learnspace_staging.feedback_id_seq,
    learnspace_staging.exam_logs_id_seq, learnspace_staging.exam_submissions_id_seq,
    learnspace_staging.official_exams_id_seq
TO learnspace_staging_runtime;

-- The backend uses one trusted identity. Application roles are enforced by Spring Security.
DO $policies$
DECLARE relation text;
BEGIN
    FOREACH relation IN ARRAY ARRAY[
        'admissions', 'feedback', 'monitoring_images', 'legacy_courses', 'legacy_enrollments',
        'legacy_attendance', 'legacy_certificates', 'legacy_assignments', 'legacy_submissions',
        'legacy_categories', 'legacy_notifications', 'legacy_quizzes', 'legacy_exam_results',
        'official_exams', 'official_exam_attempts', 'assignment_work', 'assignment_attachments'
    ] LOOP
        EXECUTE format('DROP POLICY IF EXISTS learnspace_runtime ON learnspace_staging.%I', relation);
        EXECUTE format(
            'CREATE POLICY learnspace_runtime ON learnspace_staging.%I TO learnspace_staging_runtime USING (true) WITH CHECK (true)',
            relation
        );
    END LOOP;
END;
$policies$;
COMMIT;
