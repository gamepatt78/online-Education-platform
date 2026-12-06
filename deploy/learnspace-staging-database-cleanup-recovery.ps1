[CmdletBinding()]
param(
    [switch]$ApproveDatabaseCleanup,
    [switch]$CheckOnly
)

$ErrorActionPreference = 'Stop'

$runMarker = 'ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c'
$attachmentObjectId = '728bbf4d-73b9-443b-a426-2885de3a3983'
$databaseHost = 'aws-0-ap-southeast-2.pooler.supabase.com'
$databasePort = '5432'
$databaseName = 'postgres'
$caPath = 'C:\Users\rainc\.config\learnspace\supabase-ca.crt'
$cleanupSql = Join-Path $PSScriptRoot 'supabase-staging-synthetic-cleanup.sql'

function Invoke-PsqlCommand {
    param(
        [string[]]$Arguments,
        [string]$FailureMessage
    )

    $previousErrorActionPreference = $ErrorActionPreference
    try {
        # Keep native diagnostics visible on stderr; validate results only from stdout and the exit code.
        $ErrorActionPreference = 'Continue'
        $output = @(& docker @Arguments)
        $exitCode = $LASTEXITCODE
    }
    finally {
        $ErrorActionPreference = $previousErrorActionPreference
    }
    if ($exitCode -ne 0) {
        throw "$FailureMessage (docker exited with code $exitCode)."
    }

    $resultLines = @($output)
    if ($resultLines.Count -ne 1 -or [string]::IsNullOrWhiteSpace([string]$resultLines[0])) {
        throw "$FailureMessage (expected exactly one SQL result line; received $($resultLines.Count))."
    }

    return [string]$resultLines[0]
}

if ($ApproveDatabaseCleanup -eq $CheckOnly) {
    throw 'No database cleanup was run. Use exactly one of -CheckOnly or -ApproveDatabaseCleanup.'
}
if (-not (Test-Path -LiteralPath $caPath -PathType Leaf)) {
    throw 'The verified Supabase CA file is missing; no database cleanup was run.'
}
if (-not (Test-Path -LiteralPath $cleanupSql -PathType Leaf)) {
    throw 'The reviewed exact-ID SQL template is missing; no database cleanup was run.'
}

# The pooler needs the wire login, including the project reference. SQL
# SET LOCAL ROLE changes the effective role only after authentication.
$databaseUser = 'postgres.gllmcfchozsshhpwntpe'
$connectionArgs = @('-h', $databaseHost, '-p', $databasePort, '-U', $databaseUser, '-d', $databaseName)

$preflightSql = @'
BEGIN READ ONLY;
SET LOCAL ROLE learnspace_staging_owner;
SET LOCAL search_path = learnspace_staging;
SELECT
    current_database(),
    current_schema(),
    current_user,
    session_user,
    (SELECT count(*) FROM learnspace_staging.users
     WHERE id = 1 AND role = 'admin'
       AND lower(email) = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.admin@example.invalid')),
    (SELECT count(*) FROM learnspace_staging.users
     WHERE id = 2 AND role = 'teacher'
       AND lower(email) = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.teacher@example.invalid')),
    (SELECT count(*) FROM learnspace_staging.users
     WHERE id = 3 AND role = 'student'
       AND lower(email) = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.student1@example.invalid')),
    (SELECT count(*) FROM learnspace_staging.users
     WHERE id = 4 AND role = 'student'
       AND lower(email) = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.student2@example.invalid')),
    (SELECT count(*) FROM learnspace_staging.legacy_courses AS c
     CROSS JOIN LATERAL jsonb_array_elements(c.records) AS item(value)
     WHERE c.id = 1 AND item.value ->> 'id' = '1'
       AND item.value ->> 'teacher_id' = '2'
       AND lower(item.value ->> 'teacher_email') = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.teacher@example.invalid')
       AND item.value ->> 'title' = 'ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c course'),
    (SELECT count(*) FROM learnspace_staging.legacy_assignments AS a
     CROSS JOIN LATERAL jsonb_array_elements(a.records) AS item(value)
     WHERE a.id = 1 AND item.value ->> 'id' = '1'
       AND item.value ->> 'course_id' = '1'
       AND item.value ->> 'teacher_id' = '2'
       AND lower(item.value ->> 'teacher_email') = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.teacher@example.invalid')
       AND item.value ->> 'title' = 'ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c assignment'),
    (SELECT count(*) FROM learnspace_staging.legacy_enrollments AS e
     CROSS JOIN LATERAL jsonb_array_elements(e.records) AS item(value)
     WHERE e.id = 1 AND item.value ->> 'course_id' = '1'
       AND ((item.value ->> 'user_id' = '3'
             AND lower(item.value ->> 'user_email') = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.student1@example.invalid'))
         OR (item.value ->> 'user_id' = '4'
             AND lower(item.value ->> 'user_email') = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.student2@example.invalid')))),
    (SELECT count(*) FROM learnspace_staging.assignment_work
     WHERE assignment_id = 1 AND student_id = 3),
    (SELECT count(*) FROM learnspace_staging.assignment_work
     WHERE assignment_id = 1 AND student_id = 4),
    (SELECT count(*) FROM learnspace_staging.assignment_attachments
     WHERE assignment_id = 1 AND student_id = 3
       AND object_key = '728bbf4d-73b9-443b-a426-2885de3a3983'::uuid),
    (SELECT count(*) FROM learnspace_staging.assignment_attachments
     WHERE assignment_id = 1 AND student_id = 4);
ROLLBACK;
'@

$preflightArgs = @(
    # Keep stdin for psql -W, but omit a TTY so SQL rows stay separate from stderr diagnostics.
    'run', '--rm', '-i',
    '--mount', "type=bind,source=$caPath,target=/run/secrets/supabase-ca.crt,readonly",
    '--env', 'PGSSLMODE=verify-full',
    '--env', 'PGSSLROOTCERT=/run/secrets/supabase-ca.crt',
    'postgres:17-alpine',
    'psql', '-X', '-q', '-A', '-t', '-F', '|', '-v', 'ON_ERROR_STOP=1', '-W'
) + $connectionArgs + @(
    '-c', $preflightSql
)

Write-Host 'Running read-only exact-ID preflight over TLS verify-full. psql will prompt locally for the database password.'
$preflightRow = Invoke-PsqlCommand -Arguments $preflightArgs -FailureMessage 'Read-only database preflight failed; no database cleanup was attempted.'
$preflightFields = $preflightRow -split '\|'
$expectedCounts = @('1', '1', '1', '1', '1', '1', '2', '1', '0', '1', '0')
if ($preflightFields.Count -ne 15) {
    throw 'Read-only preflight returned an unexpected field count; no database cleanup was attempted.'
}
if ($preflightFields[0] -cne 'postgres' -or
    $preflightFields[1] -cne 'learnspace_staging' -or
    $preflightFields[2] -cne 'learnspace_staging_owner' -or
    $preflightFields[3] -cne 'postgres') {
    throw 'Read-only preflight identity mismatch; no database cleanup was attempted.'
}
if (@($preflightFields[4..14] | Where-Object { $_ -cne '0' }).Count -eq 0) {
    Write-Host 'The exact rehearsal records are absent. No cleanup was attempted. Absence alone does not identify the transaction that removed them.'
    return
}
for ($index = 0; $index -lt $expectedCounts.Count; $index++) {
    if ($preflightFields[$index + 4] -cne $expectedCounts[$index]) {
        throw "Read-only preflight count mismatch at field $($index + 4); no database cleanup was attempted."
    }
}

Write-Host ('Read-only preflight verified database={0}, schema={1}, effective_role={2}, session_role={3}.' -f `
    $preflightFields[0], $preflightFields[1], $preflightFields[2], $preflightFields[3])
Write-Host 'Verified: four exact synthetic users; one marked course and assignment; two enrollments; one student-1 submission and attachment metadata; no student-2 submission or attachment.'

if ($CheckOnly) {
    Write-Host 'The complete exact-ID rehearsal scope is still present. No cleanup was attempted.'
    return
}

$typedMarker = Read-Host "Type the exact run marker to confirm database-only cleanup: $runMarker"
if ($typedMarker -cne $runMarker) {
    throw 'Run marker confirmation did not match; no database cleanup was attempted.'
}

$verifySql = @'
BEGIN READ ONLY;
SET LOCAL ROLE learnspace_staging_owner;
SET LOCAL search_path = learnspace_staging;
SELECT
    (SELECT count(*) FROM learnspace_staging.users WHERE id IN (1, 2, 3, 4))
    || '|' ||
    (SELECT count(*) FROM learnspace_staging.assignment_work
     WHERE assignment_id = 1 AND student_id IN (3, 4))
    || '|' ||
    (SELECT count(*) FROM learnspace_staging.assignment_attachments
     WHERE assignment_id = 1 AND student_id IN (3, 4))
    || '|' ||
    (SELECT count(*) FROM learnspace_staging.legacy_enrollments AS e
     CROSS JOIN LATERAL jsonb_array_elements(e.records) AS item(value)
     WHERE e.id = 1 AND item.value ->> 'course_id' = '1'
       AND item.value ->> 'user_id' IN ('3', '4')
       AND lower(item.value ->> 'user_email') LIKE lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.student%@example.invalid'))
    || '|' ||
    (SELECT count(*) FROM learnspace_staging.legacy_assignments AS a
     CROSS JOIN LATERAL jsonb_array_elements(a.records) AS item(value)
     WHERE a.id = 1 AND item.value ->> 'id' = '1'
       AND item.value ->> 'course_id' = '1'
       AND item.value ->> 'teacher_id' = '2'
       AND lower(item.value ->> 'teacher_email') = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.teacher@example.invalid')
       AND item.value ->> 'title' = 'ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c assignment')
    || '|' ||
    (SELECT count(*) FROM learnspace_staging.legacy_courses AS c
     CROSS JOIN LATERAL jsonb_array_elements(c.records) AS item(value)
     WHERE c.id = 1 AND item.value ->> 'id' = '1'
       AND item.value ->> 'teacher_id' = '2'
       AND lower(item.value ->> 'teacher_email') = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.teacher@example.invalid')
       AND item.value ->> 'title' = 'ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c course');
ROLLBACK;
'@

$cleanupArgs = @(
    # Keep stdin for psql -W, but omit a TTY so SQL rows stay separate from stderr diagnostics.
    'run', '--rm', '-i',
    '--mount', "type=bind,source=$caPath,target=/run/secrets/supabase-ca.crt,readonly",
    '--mount', "type=bind,source=$cleanupSql,target=/tmp/supabase-staging-synthetic-cleanup.sql,readonly",
    '--env', 'PGSSLMODE=verify-full',
    '--env', 'PGSSLROOTCERT=/run/secrets/supabase-ca.crt',
    'postgres:17-alpine',
    'psql', '-X', '-q', '-A', '-t', '-F', '|', '-v', 'ON_ERROR_STOP=1', '-W'
) + $connectionArgs + @(
    '-v', "run_marker=$runMarker",
    '-v', 'administrator_id=1',
    '-v', 'teacher_id=2',
    '-v', 'student1_id=3',
    '-v', 'student2_id=4',
    '-v', 'course_id=1',
    '-v', 'assignment_id=1',
    '-v', "attachment_key=$attachmentObjectId",
    '-f', '/tmp/supabase-staging-synthetic-cleanup.sql',
    '-c', $verifySql
)

Write-Host 'Running the existing marker-guarded exact-ID database transaction; no Storage endpoint or object deletion is used.'
$postconditionRow = Invoke-PsqlCommand -Arguments $cleanupArgs -FailureMessage 'Database cleanup or its read-only postcondition failed. Review the exact-ID transaction; do not broaden its scope.'
if ($postconditionRow -cne '0|0|0|0|0|0') {
    throw 'Database transaction returned, but the read-only zero-residual postcondition failed. Do not broaden the cleanup scope.'
}

Write-Host 'Database-only cleanup committed. Read-only postcondition returned zero for users, work, attachment metadata, enrollments, assignment, and course.'
