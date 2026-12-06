-- Exact-ID cleanup template for one Learnspace attachment rehearsal,
-- including the synthetic administrator created by the CLI initializer.
-- Do not run until every ID is filled from that run and a separate admin
-- approval is recorded. This affects only learnspace_staging.
-- Connect with an authorized staging database administrator using psql -W.
\set ON_ERROR_STOP on

\if :{?run_marker}
\else
\echo Missing run_marker
\quit 3
\endif
\if :{?teacher_id}
\else
\echo Missing teacher_id
\quit 3
\endif
\if :{?administrator_id}
\else
\echo Missing administrator_id
\quit 3
\endif
\if :{?student1_id}
\else
\echo Missing student1_id
\quit 3
\endif
\if :{?student2_id}
\else
\echo Missing student2_id
\quit 3
\endif
\if :{?course_id}
\else
\echo Missing course_id
\quit 3
\endif
\if :{?assignment_id}
\else
\echo Missing assignment_id
\quit 3
\endif
\if :{?attachment_key}
\else
\echo Missing attachment_key
\quit 3
\endif

BEGIN;
SET LOCAL ROLE learnspace_staging_owner;
SET LOCAL search_path = learnspace_staging;

SELECT CASE WHEN current_database() = 'postgres'
                  AND current_schema() = 'learnspace_staging'
                  AND current_user = 'learnspace_staging_owner'
            THEN 1 ELSE 0 END AS scope_ok
\gset
\if :scope_ok
\else
\echo Cleanup scope verification failed; rolling back
ROLLBACK;
\quit 4
\endif

SELECT CASE WHEN :'run_marker' ~ '^ls-staging-rehearsal-[a-f0-9-]{36}$'
            THEN 1 ELSE 0 END AS marker_ok
\gset
\if :marker_ok
\else
\echo Run marker is not a staging rehearsal UUID; rolling back
ROLLBACK;
\quit 4
\endif

SELECT CASE WHEN :'teacher_id' ~ '^[1-9][0-9]*$'
                  AND :'administrator_id' ~ '^[1-9][0-9]*$'
                  AND :'student1_id' ~ '^[1-9][0-9]*$'
                  AND :'student2_id' ~ '^[1-9][0-9]*$'
                  AND :'course_id' ~ '^[1-9][0-9]*$'
                  AND :'assignment_id' ~ '^[1-9][0-9]*$'
            THEN 1 ELSE 0 END AS ids_ok
\gset
\if :ids_ok
\else
\echo IDs must be positive decimal values; rolling back
ROLLBACK;
\quit 4
\endif

SELECT CASE WHEN
    (SELECT count(*) FROM learnspace_staging.users
     WHERE id = :'teacher_id'::integer AND role = 'teacher'
       AND lower(email) = lower(:'run_marker' || '.teacher@example.invalid')) = 1
    AND
    (SELECT count(*) FROM learnspace_staging.users
     WHERE id = :'administrator_id'::integer AND role = 'admin'
       AND lower(email) = lower(:'run_marker' || '.admin@example.invalid')) = 1
    AND
    (SELECT count(*) FROM learnspace_staging.users
     WHERE id = :'student1_id'::integer AND role = 'student'
       AND lower(email) = lower(:'run_marker' || '.student1@example.invalid')) = 1
    AND
    (SELECT count(*) FROM learnspace_staging.users
     WHERE id = :'student2_id'::integer AND role = 'student'
       AND lower(email) = lower(:'run_marker' || '.student2@example.invalid')) = 1
    THEN 1 ELSE 0 END AS users_ok
\gset
\if :users_ok
\else
\echo Synthetic user identity check failed; rolling back
ROLLBACK;
\quit 4
\endif

SELECT CASE WHEN
    (SELECT count(*) FROM learnspace_staging.legacy_courses AS c
     CROSS JOIN LATERAL jsonb_array_elements(c.records) AS item(value)
     WHERE c.id = 1 AND item.value ->> 'id' = :'course_id'
       AND item.value ->> 'teacher_id' = :'teacher_id'
       AND lower(item.value ->> 'teacher_email') = lower(:'run_marker' || '.teacher@example.invalid')
       AND item.value ->> 'title' = :'run_marker' || ' course') = 1
    AND
    (SELECT count(*) FROM learnspace_staging.legacy_assignments AS a
     CROSS JOIN LATERAL jsonb_array_elements(a.records) AS item(value)
     WHERE a.id = 1 AND item.value ->> 'id' = :'assignment_id'
       AND item.value ->> 'course_id' = :'course_id'
       AND item.value ->> 'teacher_id' = :'teacher_id'
       AND lower(item.value ->> 'teacher_email') = lower(:'run_marker' || '.teacher@example.invalid')
       AND item.value ->> 'title' = :'run_marker' || ' assignment') = 1
    THEN 1 ELSE 0 END AS course_assignment_ok
\gset
\if :course_assignment_ok
\else
\echo Synthetic course or assignment check failed; rolling back
ROLLBACK;
\quit 4
\endif

SELECT CASE WHEN
    (SELECT count(*) FROM learnspace_staging.legacy_enrollments AS e
     CROSS JOIN LATERAL jsonb_array_elements(e.records) AS item(value)
     WHERE e.id = 1 AND item.value ->> 'course_id' = :'course_id'
       AND ((item.value ->> 'user_id' = :'student1_id'
             AND lower(item.value ->> 'user_email') = lower(:'run_marker' || '.student1@example.invalid'))
         OR (item.value ->> 'user_id' = :'student2_id'
             AND lower(item.value ->> 'user_email') = lower(:'run_marker' || '.student2@example.invalid')))) = 2
    AND
    (SELECT count(*) FROM learnspace_staging.assignment_work
     WHERE assignment_id = :'assignment_id'::bigint
       AND student_id = :'student1_id'::integer) = 1
    AND
    (SELECT count(*) FROM learnspace_staging.assignment_work
     WHERE assignment_id = :'assignment_id'::bigint
       AND student_id = :'student2_id'::integer) = 0
    AND
    (SELECT count(*) FROM learnspace_staging.assignment_attachments
     WHERE assignment_id = :'assignment_id'::bigint
       AND student_id = :'student1_id'::integer
       AND object_key = :'attachment_key'::uuid) = 1
    AND
    (SELECT count(*) FROM learnspace_staging.assignment_attachments
     WHERE assignment_id = :'assignment_id'::bigint
       AND student_id = :'student2_id'::integer) = 0
    THEN 1 ELSE 0 END AS submission_scope_ok
\gset
\if :submission_scope_ok
\else
\echo Synthetic enrollment or attachment check failed; rolling back
ROLLBACK;
\quit 4
\endif

DELETE FROM learnspace_staging.assignment_attachments
WHERE assignment_id = :'assignment_id'::bigint
  AND student_id = :'student1_id'::integer
  AND object_key = :'attachment_key'::uuid;

DELETE FROM learnspace_staging.assignment_work
WHERE assignment_id = :'assignment_id'::bigint
  AND student_id = :'student1_id'::integer;

UPDATE learnspace_staging.legacy_enrollments AS e
SET records = (
    SELECT COALESCE(jsonb_agg(item.value), '[]'::jsonb)
    FROM jsonb_array_elements(e.records) AS item(value)
    WHERE NOT (
        item.value ->> 'course_id' = :'course_id'
        AND (
            (item.value ->> 'user_id' = :'student1_id'
             AND lower(item.value ->> 'user_email') = lower(:'run_marker' || '.student1@example.invalid'))
            OR
            (item.value ->> 'user_id' = :'student2_id'
             AND lower(item.value ->> 'user_email') = lower(:'run_marker' || '.student2@example.invalid'))
        )
    )
)
WHERE e.id = 1;

UPDATE learnspace_staging.legacy_assignments AS a
SET records = (
    SELECT COALESCE(jsonb_agg(item.value), '[]'::jsonb)
    FROM jsonb_array_elements(a.records) AS item(value)
    WHERE NOT (
        item.value ->> 'id' = :'assignment_id'
        AND item.value ->> 'course_id' = :'course_id'
        AND item.value ->> 'teacher_id' = :'teacher_id'
        AND lower(item.value ->> 'teacher_email') = lower(:'run_marker' || '.teacher@example.invalid')
        AND item.value ->> 'title' = :'run_marker' || ' assignment'
    )
)
WHERE a.id = 1;

UPDATE learnspace_staging.legacy_courses AS c
SET records = (
    SELECT COALESCE(jsonb_agg(item.value), '[]'::jsonb)
    FROM jsonb_array_elements(c.records) AS item(value)
    WHERE NOT (
        item.value ->> 'id' = :'course_id'
        AND item.value ->> 'teacher_id' = :'teacher_id'
        AND lower(item.value ->> 'teacher_email') = lower(:'run_marker' || '.teacher@example.invalid')
        AND item.value ->> 'title' = :'run_marker' || ' course'
    )
)
WHERE c.id = 1;

DELETE FROM learnspace_staging.users
WHERE (id = :'administrator_id'::integer AND role = 'admin'
       AND lower(email) = lower(:'run_marker' || '.admin@example.invalid'))
   OR (id = :'teacher_id'::integer AND role = 'teacher'
       AND lower(email) = lower(:'run_marker' || '.teacher@example.invalid'))
   OR (id = :'student1_id'::integer AND role = 'student'
       AND lower(email) = lower(:'run_marker' || '.student1@example.invalid'))
   OR (id = :'student2_id'::integer AND role = 'student'
       AND lower(email) = lower(:'run_marker' || '.student2@example.invalid'));

SELECT CASE WHEN
    NOT EXISTS (SELECT 1 FROM learnspace_staging.users
                WHERE id IN (:'administrator_id'::integer, :'teacher_id'::integer,
                             :'student1_id'::integer, :'student2_id'::integer))
    AND NOT EXISTS (SELECT 1 FROM learnspace_staging.assignment_work
                    WHERE assignment_id = :'assignment_id'::bigint
                      AND student_id IN (:'student1_id'::integer, :'student2_id'::integer))
    AND NOT EXISTS (SELECT 1 FROM learnspace_staging.assignment_attachments
                    WHERE assignment_id = :'assignment_id'::bigint
                      AND student_id IN (:'student1_id'::integer, :'student2_id'::integer))
    AND NOT EXISTS (
        SELECT 1 FROM learnspace_staging.legacy_enrollments AS e
        CROSS JOIN LATERAL jsonb_array_elements(e.records) AS item(value)
        WHERE e.id = 1 AND item.value ->> 'course_id' = :'course_id'
          AND item.value ->> 'user_id' IN (:'student1_id', :'student2_id')
          AND lower(item.value ->> 'user_email') LIKE lower(:'run_marker' || '.student%@example.invalid')
    )
    AND NOT EXISTS (
        SELECT 1 FROM learnspace_staging.legacy_assignments AS a
        CROSS JOIN LATERAL jsonb_array_elements(a.records) AS item(value)
        WHERE a.id = 1 AND item.value ->> 'id' = :'assignment_id'
          AND item.value ->> 'course_id' = :'course_id'
          AND item.value ->> 'teacher_id' = :'teacher_id'
          AND lower(item.value ->> 'teacher_email') = lower(:'run_marker' || '.teacher@example.invalid')
    )
    AND NOT EXISTS (
        SELECT 1 FROM learnspace_staging.legacy_courses AS c
        CROSS JOIN LATERAL jsonb_array_elements(c.records) AS item(value)
        WHERE c.id = 1 AND item.value ->> 'id' = :'course_id'
          AND item.value ->> 'teacher_id' = :'teacher_id'
          AND lower(item.value ->> 'teacher_email') = lower(:'run_marker' || '.teacher@example.invalid')
    )
    THEN 1 ELSE 0 END AS postcondition_ok
\gset
\if :postcondition_ok
COMMIT;
\else
\echo Cleanup postcondition failed; rolling back
ROLLBACK;
\quit 5
\endif
