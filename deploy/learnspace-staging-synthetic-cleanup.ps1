[CmdletBinding()]
param(
    [switch]$ApproveStagingCleanup
)

$ErrorActionPreference = 'Stop'

$runMarker = 'ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c'
$storageObjectId = '728bbf4d-73b9-443b-a426-2885de3a3983'
$databaseHost = 'aws-0-ap-southeast-2.pooler.supabase.com'
$databasePort = '5432'
$databaseName = 'postgres'
$databaseRole = 'learnspace_staging_owner'
$storageOrigin = 'https://gllmcfchozsshhpwntpe.supabase.co'
$storageBucket = 'learnspace-private'
$caPath = 'C:\Users\rainc\.config\learnspace\supabase-ca.crt'
$cleanupSql = Join-Path $PSScriptRoot 'supabase-staging-synthetic-cleanup.sql'

if (-not $ApproveStagingCleanup) {
    throw 'No cleanup was run. Obtain separate administrator approval, then rerun with -ApproveStagingCleanup.'
}

if (-not (Test-Path -LiteralPath $caPath -PathType Leaf)) {
    throw 'The verified Supabase CA file is missing; no cleanup was run.'
}
if (-not (Test-Path -LiteralPath $cleanupSql -PathType Leaf)) {
    throw 'The reviewed exact-ID SQL template is missing; no cleanup was run.'
}
if ($storageObjectId -notmatch '^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$') {
    throw 'The fixed synthetic object ID is invalid; no cleanup was run.'
}

$typedMarker = Read-Host "Type the exact run marker to approve this one-time staging cleanup: $runMarker"
if ($typedMarker -cne $runMarker) {
    throw 'Run marker confirmation did not match; no cleanup was run.'
}

$databaseUser = Read-Host 'Authorized staging database administrator username (must be able to SET ROLE learnspace_staging_owner)'
if ([string]::IsNullOrWhiteSpace($databaseUser)) {
    throw 'A database administrator username is required; no cleanup was run.'
}

$preflightSql = @'
BEGIN READ ONLY;
SET LOCAL ROLE learnspace_staging_owner;
SET LOCAL search_path = learnspace_staging;
SELECT CASE WHEN
    current_database() = 'postgres'
    AND current_schema() = 'learnspace_staging'
    AND current_user = 'learnspace_staging_owner'
    AND (SELECT count(*) FROM learnspace_staging.users
         WHERE id = 1 AND role = 'admin'
           AND lower(email) = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.admin@example.invalid')) = 1
    AND (SELECT count(*) FROM learnspace_staging.users
         WHERE id = 2 AND role = 'teacher'
           AND lower(email) = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.teacher@example.invalid')) = 1
    AND (SELECT count(*) FROM learnspace_staging.users
         WHERE id = 3 AND role = 'student'
           AND lower(email) = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.student1@example.invalid')) = 1
    AND (SELECT count(*) FROM learnspace_staging.users
         WHERE id = 4 AND role = 'student'
           AND lower(email) = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.student2@example.invalid')) = 1
    AND (SELECT count(*) FROM learnspace_staging.legacy_courses AS c
         CROSS JOIN LATERAL jsonb_array_elements(c.records) AS item(value)
         WHERE c.id = 1 AND item.value ->> 'id' = '1'
           AND item.value ->> 'teacher_id' = '2'
           AND lower(item.value ->> 'teacher_email') = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.teacher@example.invalid')
           AND item.value ->> 'title' = 'ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c course') = 1
    AND (SELECT count(*) FROM learnspace_staging.legacy_assignments AS a
         CROSS JOIN LATERAL jsonb_array_elements(a.records) AS item(value)
         WHERE a.id = 1 AND item.value ->> 'id' = '1'
           AND item.value ->> 'course_id' = '1'
           AND item.value ->> 'teacher_id' = '2'
           AND lower(item.value ->> 'teacher_email') = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.teacher@example.invalid')
           AND item.value ->> 'title' = 'ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c assignment') = 1
    AND (SELECT count(*) FROM learnspace_staging.legacy_enrollments AS e
         CROSS JOIN LATERAL jsonb_array_elements(e.records) AS item(value)
         WHERE e.id = 1 AND item.value ->> 'course_id' = '1'
           AND ((item.value ->> 'user_id' = '3'
                 AND lower(item.value ->> 'user_email') = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.student1@example.invalid'))
             OR (item.value ->> 'user_id' = '4'
                 AND lower(item.value ->> 'user_email') = lower('ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c.student2@example.invalid')))) = 2
    AND (SELECT count(*) FROM learnspace_staging.assignment_work
         WHERE assignment_id = 1 AND student_id = 3) = 1
    AND (SELECT count(*) FROM learnspace_staging.assignment_work
         WHERE assignment_id = 1 AND student_id = 4) = 0
    AND (SELECT count(*) FROM learnspace_staging.assignment_attachments
         WHERE assignment_id = 1 AND student_id = 3
           AND object_key = '728bbf4d-73b9-443b-a426-2885de3a3983'::uuid) = 1
    AND (SELECT count(*) FROM learnspace_staging.assignment_attachments
         WHERE assignment_id = 1 AND student_id = 4) = 0
    THEN 1 ELSE 0 END;
ROLLBACK;
'@
$preflightArgs = @(
    'run', '--rm', '-it',
    '--mount', "type=bind,source=$caPath,target=/run/secrets/supabase-ca.crt,readonly",
    '--env', 'PGSSLMODE=verify-full',
    '--env', 'PGSSLROOTCERT=/run/secrets/supabase-ca.crt',
    'postgres:17-alpine',
    'psql', '-X', '-q', '-A', '-t', '-v', 'ON_ERROR_STOP=1', '-W',
    '-h', $databaseHost, '-p', $databasePort, '-U', $databaseUser, '-d', $databaseName,
    '-c', $preflightSql
)

Write-Host 'Read-only database preflight: output must be exactly 1; this verifies staging database/schema and SET ROLE.'
& docker @preflightArgs
if ($LASTEXITCODE -ne 0) {
    throw 'Read-only database preflight failed; no Storage or database cleanup was attempted.'
}
$preflightConfirmed = Read-Host 'Did the preflight print exactly 1? Enter 1 to continue'
if ($preflightConfirmed -cne '1') {
    throw 'Database preflight result was not confirmed; no cleanup was attempted.'
}

$secureStorageKey = Read-Host 'Current rotated Supabase Storage service key' -AsSecureString
$storageKeyPointer = [IntPtr]::Zero
$storageKey = $null
$storageHeaders = @{}

try {
    $storageKeyPointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secureStorageKey)
    $storageKey = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($storageKeyPointer)
    if ([string]::IsNullOrWhiteSpace($storageKey)) {
        throw 'A Storage key is required; no Storage deletion was attempted.'
    }

    $storageHeaders['apikey'] = $storageKey
    if (-not $storageKey.StartsWith('sb_secret_', [StringComparison]::Ordinal)) {
        $storageHeaders['Authorization'] = 'Bearer ' + $storageKey
    }

    $bucketResponse = Invoke-WebRequest -UseBasicParsing -Method Get `
        -Uri "$storageOrigin/storage/v1/bucket/$storageBucket" `
        -Headers $storageHeaders -TimeoutSec 30
    $bucket = $bucketResponse.Content | ConvertFrom-Json
    if ($bucket.id -ne $storageBucket -or $bucket.public -ne $false) {
        throw 'Bucket identity/private-state preflight failed; no Storage deletion was attempted.'
    }

    $objectUri = "$storageOrigin/storage/v1/object/authenticated/$storageBucket/assignments/$storageObjectId"
    $objectResponse = Invoke-WebRequest -UseBasicParsing -Method Get `
        -Uri $objectUri -Headers $storageHeaders -TimeoutSec 30
    if ([int]$objectResponse.StatusCode -ne 200) {
        throw 'Exact object preflight failed; no Storage deletion was attempted.'
    }

    $deleteBody = @{ prefixes = @("assignments/$storageObjectId") } | ConvertTo-Json -Compress
    $deleteResponse = Invoke-WebRequest -UseBasicParsing -Method Delete `
        -Uri "$storageOrigin/storage/v1/object/$storageBucket" `
        -Headers $storageHeaders -ContentType 'application/json' -Body $deleteBody -TimeoutSec 30
    if ([int]$deleteResponse.StatusCode -lt 200 -or [int]$deleteResponse.StatusCode -ge 300) {
        throw 'Exact Storage deletion did not return success; database cleanup was not attempted.'
    }

    $objectMissing = $false
    try {
        $remainingObject = Invoke-WebRequest -UseBasicParsing -Method Get `
            -Uri $objectUri -Headers $storageHeaders -TimeoutSec 30
        if ([int]$remainingObject.StatusCode -eq 200) {
            throw 'The exact Storage object remains accessible.'
        }
    }
    catch {
        $response = $_.Exception.Response
        if ($response) {
            $statusCode = [int]$response.StatusCode
            $errorBody = $_.ErrorDetails.Message
            if ($statusCode -eq 404 -or
                ($statusCode -eq 400 -and $errorBody -match '(?i)(object not found|not_found|"statusCode"\s*:\s*"?404)')) {
                $objectMissing = $true
            }
        }
    }
    if (-not $objectMissing) {
        throw 'Storage absence was not verified; database cleanup was not attempted.'
    }
    Write-Host 'Exact private Storage object deleted; authorized readback confirms it is not found.'

    $verifySql = @'
BEGIN READ ONLY;
    SET LOCAL ROLE learnspace_staging_owner;
    SET LOCAL search_path = learnspace_staging;
DO $verify$
BEGIN
    IF EXISTS (
        SELECT 1 FROM learnspace_staging.users WHERE id IN (1, 2, 3, 4)
    ) OR EXISTS (
        SELECT 1 FROM learnspace_staging.assignment_work
        WHERE assignment_id = 1 AND student_id IN (3, 4)
    ) OR EXISTS (
        SELECT 1 FROM learnspace_staging.assignment_attachments
        WHERE assignment_id = 1 AND student_id IN (3, 4)
    ) OR EXISTS (
        SELECT 1 FROM learnspace_staging.legacy_enrollments AS e
        CROSS JOIN LATERAL jsonb_array_elements(e.records) AS item(value)
        WHERE e.id = 1 AND item.value ->> 'course_id' = '1'
          AND item.value ->> 'user_id' IN ('3', '4')
    ) OR EXISTS (
        SELECT 1 FROM learnspace_staging.legacy_assignments AS a
        CROSS JOIN LATERAL jsonb_array_elements(a.records) AS item(value)
        WHERE a.id = 1 AND item.value ->> 'id' = '1'
          AND item.value ->> 'course_id' = '1'
          AND item.value ->> 'teacher_id' = '2'
          AND item.value ->> 'title' = 'ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c assignment'
    ) OR EXISTS (
        SELECT 1 FROM learnspace_staging.legacy_courses AS c
        CROSS JOIN LATERAL jsonb_array_elements(c.records) AS item(value)
        WHERE c.id = 1 AND item.value ->> 'id' = '1'
          AND item.value ->> 'teacher_id' = '2'
          AND item.value ->> 'title' = 'ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c course'
    ) THEN
        RAISE EXCEPTION 'Synthetic cleanup postcondition failed';
    END IF;
END
$verify$;
ROLLBACK;
'@

    $cleanupArgs = @(
        'run', '--rm', '-it',
        '--mount', "type=bind,source=$caPath,target=/run/secrets/supabase-ca.crt,readonly",
        '--mount', "type=bind,source=$cleanupSql,target=/tmp/supabase-staging-synthetic-cleanup.sql,readonly",
        '--env', 'PGSSLMODE=verify-full',
        '--env', 'PGSSLROOTCERT=/run/secrets/supabase-ca.crt',
        'postgres:17-alpine',
        'psql', '-X', '-q', '-A', '-t', '-F', '|', '-v', 'ON_ERROR_STOP=1', '-W',
        '-h', $databaseHost, '-p', $databasePort, '-U', $databaseUser, '-d', $databaseName,
        '-v', "run_marker=$runMarker",
        '-v', 'administrator_id=1',
        '-v', 'teacher_id=2',
        '-v', 'student1_id=3',
        '-v', 'student2_id=4',
        '-v', 'course_id=1',
        '-v', 'assignment_id=1',
        '-v', "attachment_key=$storageObjectId",
        '-f', '/tmp/supabase-staging-synthetic-cleanup.sql',
        '-c', $verifySql
    )

    Write-Host 'Running the exact-ID database transaction and read-only postcondition check.'
    & docker @cleanupArgs
    if ($LASTEXITCODE -ne 0) {
        throw 'Database cleanup or its postcondition check failed. The Storage object is already deleted; stop and review the exact-ID transaction. Do not run broad cleanup.'
    }

    $finalObjectMissing = $false
    try {
        $finalObject = Invoke-WebRequest -UseBasicParsing -Method Get `
            -Uri $objectUri -Headers $storageHeaders -TimeoutSec 30
        if ([int]$finalObject.StatusCode -eq 200) {
            throw 'The exact Storage object reappeared after cleanup.'
        }
    }
    catch {
        $response = $_.Exception.Response
        if ($response) {
            $statusCode = [int]$response.StatusCode
            $errorBody = $_.ErrorDetails.Message
            if ($statusCode -eq 404 -or
                ($statusCode -eq 400 -and $errorBody -match '(?i)(object not found|not_found|"statusCode"\s*:\s*"?404)')) {
                $finalObjectMissing = $true
            }
        }
    }
    if (-not $finalObjectMissing) {
        throw 'Final Storage absence verification failed after database cleanup.'
    }

    Write-Host 'Synthetic database cleanup committed; SQL and private Storage postconditions passed.'
}
finally {
    if ($storageHeaders) {
        $storageHeaders.Clear()
    }
    $storageKey = $null
    if ($storageKeyPointer -ne [IntPtr]::Zero) {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($storageKeyPointer)
    }
    if ($secureStorageKey) {
        $secureStorageKey.Dispose()
    }
}
