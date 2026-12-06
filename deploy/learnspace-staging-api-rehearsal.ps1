#requires -Version 5.1
[CmdletBinding()]
param()

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
Add-Type -AssemblyName System.Net.Http

$script:BaseUrl = 'http://127.0.0.1:18123'
$script:RunMarker = 'ls-staging-rehearsal-7b23a149-8c42-4f31-9d65-a182e75b904c'
$script:AdminId = 1
$script:AdminEmail = "$($script:RunMarker).admin@example.invalid"
$script:TeacherEmail = "$($script:RunMarker).teacher@example.invalid"
$script:Student1Email = "$($script:RunMarker).student1@example.invalid"
$script:Student2Email = "$($script:RunMarker).student2@example.invalid"
$script:CourseTitle = "$($script:RunMarker) course"
$script:AssignmentTitle = "$($script:RunMarker) assignment"
$script:StatePath = Join-Path $env:TEMP "$($script:RunMarker)-api-results.json"
$script:CleanupPath = Join-Path $env:TEMP "$($script:RunMarker)-cleanup-parameters.json"
$script:KeyQueryPath = Join-Path $env:TEMP "$($script:RunMarker)-attachment-key-read-only.sql"
$script:PdfPath = $null
$script:HttpClient = $null
$script:FailureStage = 'initial preflight'
$script:FailureMessage = $null
$script:AdminToken = $null
$script:TeacherToken = $null
$script:Student1Token = $null
$script:Student2Token = $null
$script:AdminPasswordPlain = $null
$script:AdminPasswordBstr = [IntPtr]::Zero
$script:AdminPasswordSecure = $null
$script:TeacherPassword = $null
$script:Student1Password = $null
$script:Student2Password = $null
$script:ExitCode = 1
$script:CanWriteArtifacts = $false
$script:ArtifactPersistenceFailure = $false

$script:State = [ordered]@{
    outcome = 'IN_PROGRESS'
    backend = $script:BaseUrl
    runMarker = $script:RunMarker
    administratorId = $script:AdminId
    syntheticIds = [ordered]@{
        teacherId = $null
        student1Id = $null
        student2Id = $null
        courseId = $null
        assignmentId = $null
        attachmentObjectKey = $null
    }
    httpStatuses = New-Object System.Collections.ArrayList
    checks = New-Object System.Collections.ArrayList
    sha256 = [ordered]@{
        upload = $null
        studentDownload = $null
        teacherDownload = $null
        allMatch = $false
    }
    cleanup = [ordered]@{
        cleanupExecuted = $false
        separateApprovalRequired = $true
        attachmentKeyQueryPath = $script:KeyQueryPath
        attachmentKeyStatus = 'Not returned by the Java API; retrieve with the supplied read-only query.'
    }
}

function Save-State {
    $json = ConvertTo-Json -InputObject $script:State -Depth 12
    $encoding = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($script:StatePath, $json, $encoding)
}

function Add-HttpStatus {
    param(
        [Parameter(Mandatory = $true)][string]$Name,
        [Nullable[int]]$StatusCode
    )

    $entry = [ordered]@{
        check = $Name
        statusCode = $StatusCode
    }
    [void]$script:State.httpStatuses.Add($entry)
    Save-State
}

function Add-Check {
    param(
        [Parameter(Mandatory = $true)][string]$Name,
        [Parameter(Mandatory = $true)][bool]$Passed
    )

    [void]$script:State.checks.Add([ordered]@{
        check = $Name
        passed = $Passed
    })
    Save-State
    if (-not $Passed) {
        $script:FailureStage = $Name
        throw "Check failed: $Name."
    }
}

function Set-Stage {
    param([Parameter(Mandatory = $true)][string]$Name)
    $script:FailureStage = $Name
}

function Invoke-HttpRequest {
    param(
        [Parameter(Mandatory = $true)][string]$Name,
        [Parameter(Mandatory = $true)][ValidateSet('GET', 'POST', 'PUT')][string]$Method,
        [Parameter(Mandatory = $true)][string]$Path,
        [string]$Token,
        [object]$JsonBody,
        [System.Net.Http.HttpContent]$Content,
        [Parameter(Mandatory = $true)][int[]]$ExpectedStatus
    )

    Set-Stage $Name
    $request = $null
    $response = $null
    try {
        $uri = [Uri]::new($script:BaseUrl.TrimEnd('/') + $Path)
        $request = [System.Net.Http.HttpRequestMessage]::new(
            [System.Net.Http.HttpMethod]::new($Method),
            $uri)
        [void]$request.Headers.Accept.Add(
            [System.Net.Http.Headers.MediaTypeWithQualityHeaderValue]::new('application/json'))

        if (-not [string]::IsNullOrWhiteSpace($Token)) {
            $request.Headers.Authorization =
                [System.Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer', $Token)
        }

        if ($PSBoundParameters.ContainsKey('JsonBody')) {
            $jsonText = ConvertTo-Json -InputObject $JsonBody -Depth 12 -Compress
            $request.Content = [System.Net.Http.StringContent]::new(
                $jsonText,
                [System.Text.Encoding]::UTF8,
                'application/json')
        }
        elseif ($PSBoundParameters.ContainsKey('Content')) {
            $request.Content = $Content
        }

        $response = $script:HttpClient.SendAsync($request).GetAwaiter().GetResult()
        $statusCode = [int]$response.StatusCode
        Add-HttpStatus -Name $Name -StatusCode $statusCode
        $responseBytes = $response.Content.ReadAsByteArrayAsync().GetAwaiter().GetResult()

        if ($ExpectedStatus -notcontains $statusCode) {
            $script:FailureMessage = "$Name returned unexpected HTTP $statusCode."
            throw $script:FailureMessage
        }

        return [PSCustomObject]@{
            StatusCode = $statusCode
            Bytes = $responseBytes
            Text = [System.Text.Encoding]::UTF8.GetString($responseBytes)
        }
    }
    catch {
        if ($null -eq $response) {
            Add-HttpStatus -Name $Name -StatusCode $null
            $script:FailureMessage = "The request failed during $Name."
        }
        if ([string]::IsNullOrWhiteSpace($script:FailureMessage)) {
            $script:FailureMessage = "The request failed during $Name."
        }
        throw $script:FailureMessage
    }
    finally {
        if ($null -ne $response) {
            $response.Dispose()
        }
        if ($null -ne $request) {
            $request.Dispose()
        }
        if ($null -ne $Content -and $null -eq $request) {
            $Content.Dispose()
        }
    }
}

function Invoke-JsonRequest {
    param(
        [Parameter(Mandatory = $true)][string]$Name,
        [Parameter(Mandatory = $true)][ValidateSet('GET', 'POST', 'PUT')][string]$Method,
        [Parameter(Mandatory = $true)][string]$Path,
        [string]$Token,
        [object]$JsonBody,
        [int[]]$ExpectedStatus = @(200)
    )

    $requestArgs = @{
        Name = $Name
        Method = $Method
        Path = $Path
        ExpectedStatus = $ExpectedStatus
    }
    if (-not [string]::IsNullOrWhiteSpace($Token)) {
        $requestArgs.Token = $Token
    }
    if ($PSBoundParameters.ContainsKey('JsonBody')) {
        $requestArgs.JsonBody = $JsonBody
    }

    $reply = Invoke-HttpRequest @requestArgs
    if ($reply.Bytes.Length -eq 0) {
        $script:FailureStage = $Name
        $script:FailureMessage = "$Name returned an empty JSON response."
        throw $script:FailureMessage
    }

    try {
        $parsed = ConvertFrom-Json -InputObject $reply.Text -ErrorAction Stop
    }
    catch {
        $script:FailureStage = $Name
        $script:FailureMessage = "$Name returned invalid JSON."
        throw $script:FailureMessage
    }

    return [PSCustomObject]@{
        StatusCode = $reply.StatusCode
        Json = $parsed
    }
}

function Assert-That {
    param(
        [Parameter(Mandatory = $true)][bool]$Condition,
        [Parameter(Mandatory = $true)][string]$Name
    )

    Add-Check -Name $Name -Passed $Condition
}

function Get-Array {
    param([object]$Value)
    if ($null -eq $Value) {
        return @()
    }
    return @($Value)
}

function Get-Sha256 {
    param([Parameter(Mandatory = $true)][byte[]]$Bytes)
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        return ([BitConverter]::ToString($sha.ComputeHash($Bytes))).Replace('-', '').ToLowerInvariant()
    }
    finally {
        $sha.Dispose()
    }
}

function New-SyntheticPhone {
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $bytes = New-Object byte[] 10
    $builder = New-Object System.Text.StringBuilder
    try {
        $rng.GetBytes($bytes)
        $firstDigit = 6 + ($bytes[0] % 4)
        [void]$builder.Append([char]([int][char]'0' + $firstDigit))
        for ($index = 1; $index -lt 10; $index++) {
            [void]$builder.Append([char]([int][char]'0' + ($bytes[$index] % 10)))
        }
        return $builder.ToString()
    }
    finally {
        [Array]::Clear($bytes, 0, $bytes.Length)
        $rng.Dispose()
    }
}

function New-MinimalPdfBytes {
    $ascii = [System.Text.Encoding]::ASCII
    $builder = New-Object System.Text.StringBuilder
    $offsets = New-Object System.Collections.ArrayList
    [void]$offsets.Add(0)
    [void]$builder.Append("%PDF-1.4`n")

    $objects = @(
        "1 0 obj`n<< /Type /Catalog /Pages 2 0 R >>`nendobj`n",
        "2 0 obj`n<< /Type /Pages /Kids [3 0 R] /Count 1 >>`nendobj`n",
        "3 0 obj`n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 144] /Resources << /Font << /F1 5 0 R >> >> /Contents 4 0 R >>`nendobj`n",
        $null,
        "5 0 obj`n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>`nendobj`n"
    )

    $streamText = "BT /F1 12 Tf 24 96 Td (Learnspace synthetic staging attachment) Tj ET`n"
    $streamLength = $ascii.GetByteCount($streamText)
    $objects[3] = "4 0 obj`n<< /Length $streamLength >>`nstream`n$streamText" + "endstream`nendobj`n"

    foreach ($objectText in $objects) {
        [void]$offsets.Add($ascii.GetByteCount($builder.ToString()))
        [void]$builder.Append($objectText)
    }

    $xrefOffset = $ascii.GetByteCount($builder.ToString())
    [void]$builder.Append("xref`n0 6`n")
    [void]$builder.Append("0000000000 65535 f `n")
    for ($index = 1; $index -le 5; $index++) {
        [void]$builder.Append(([int]$offsets[$index]).ToString('D10'))
        [void]$builder.Append(" 00000 n `n")
    }
    [void]$builder.Append("trailer`n<< /Size 6 /Root 1 0 R >>`n")
    [void]$builder.Append("startxref`n$xrefOffset`n%%EOF`n")
    return $ascii.GetBytes($builder.ToString())
}

function Get-Id {
    param([object]$Object)
    if ($null -eq $Object -or $null -eq $Object.id) {
        return $null
    }
    $number = 0L
    if ([long]::TryParse([string]$Object.id, [ref]$number) -and $number -gt 0) {
        return $number
    }
    return $null
}

function Find-Record {
    param(
        [object[]]$Records,
        [string]$Field,
        [string]$Value
    )
    foreach ($record in $Records) {
        if ($null -ne $record -and [string]$record.$Field -ieq $Value) {
            return $record
        }
    }
    return $null
}

function Write-CleanupArtifacts {
    $ids = $script:State.syntheticIds
    $keyQuery = $null
    if ($null -ne $ids.assignmentId -and $null -ne $ids.student1Id) {
        $keyQuery = @"
SELECT object_key::text
FROM learnspace_staging.assignment_attachments
WHERE assignment_id = $($ids.assignmentId)
  AND student_id = $($ids.student1Id);
"@
        $encoding = New-Object System.Text.UTF8Encoding($false)
        [System.IO.File]::WriteAllText($script:KeyQueryPath, $keyQuery, $encoding)
    }

    $script:State.cleanup = [ordered]@{
        cleanupExecuted = $false
        separateApprovalRequired = $true
        runMarker = $script:RunMarker
        administratorId = $script:AdminId
        teacherId = $ids.teacherId
        student1Id = $ids.student1Id
        student2Id = $ids.student2Id
        courseId = $ids.courseId
        assignmentId = $ids.assignmentId
        attachmentObjectKey = $null
        attachmentKeyQueryPath = if ($null -ne $keyQuery) { $script:KeyQueryPath } else { $null }
        attachmentKeyStatus = if ($null -ne $keyQuery) {
            'The Java API does not expose object_key; retrieve it with this read-only query before populating cleanup.'
        }
        else {
            'Attachment not created; no object_key query is available.'
        }
        sqlTemplate = 'deploy/supabase-staging-synthetic-cleanup.sql'
    }

    $encoding = New-Object System.Text.UTF8Encoding($false)
    $cleanupJson = ConvertTo-Json -InputObject $script:State.cleanup -Depth 8
    [System.IO.File]::WriteAllText($script:CleanupPath, $cleanupJson, $encoding)
    Save-State
}

function Recover-PartialIds {
    if ([string]::IsNullOrWhiteSpace($script:AdminToken)) {
        return
    }

    try {
        if ($null -eq $script:State.syntheticIds.teacherId) {
            $reply = Invoke-JsonRequest -Name 'partial recovery: admin teachers' -Method GET `
                -Path '/api/admin/teachers' -Token $script:AdminToken
            $records = Get-Array $reply.Json.data
            $record = Find-Record -Records $records -Field 'email' -Value $script:TeacherEmail
            if ($null -ne $record) {
                $script:State.syntheticIds.teacherId = Get-Id $record
            }
        }
        if ($null -eq $script:State.syntheticIds.student1Id -or
            $null -eq $script:State.syntheticIds.student2Id) {
            $reply = Invoke-JsonRequest -Name 'partial recovery: admin students' -Method GET `
                -Path '/api/admin/students' -Token $script:AdminToken
            $records = Get-Array $reply.Json.data
            if ($null -eq $script:State.syntheticIds.student1Id) {
                $record = Find-Record -Records $records -Field 'email' -Value $script:Student1Email
                if ($null -ne $record) {
                    $script:State.syntheticIds.student1Id = Get-Id $record
                }
            }
            if ($null -eq $script:State.syntheticIds.student2Id) {
                $record = Find-Record -Records $records -Field 'email' -Value $script:Student2Email
                if ($null -ne $record) {
                    $script:State.syntheticIds.student2Id = Get-Id $record
                }
            }
        }
        if ($null -eq $script:State.syntheticIds.courseId) {
            $reply = Invoke-JsonRequest -Name 'partial recovery: admin courses' -Method GET `
                -Path '/api/admin/courses' -Token $script:AdminToken
            $records = Get-Array $reply.Json.data
            foreach ($record in $records) {
                if ($record.title -ceq $script:CourseTitle -and
                    ($null -eq $script:State.syntheticIds.teacherId -or
                        $record.teacher_id -eq $script:State.syntheticIds.teacherId)) {
                    $script:State.syntheticIds.courseId = Get-Id $record
                    break
                }
            }
        }
        if ($null -eq $script:State.syntheticIds.assignmentId) {
            $reply = Invoke-JsonRequest -Name 'partial recovery: admin assignments' -Method GET `
                -Path '/api/admin/assignments' -Token $script:AdminToken
            $records = Get-Array $reply.Json.data
            foreach ($record in $records) {
                if ($record.title -ceq $script:AssignmentTitle -and
                    ($null -eq $script:State.syntheticIds.courseId -or
                        $record.course_id -eq $script:State.syntheticIds.courseId) -and
                    ($null -eq $script:State.syntheticIds.teacherId -or
                        $record.teacher_id -eq $script:State.syntheticIds.teacherId)) {
                    $script:State.syntheticIds.assignmentId = Get-Id $record
                    break
                }
            }
        }
        Save-State
    }
    catch {
        $script:State.partialIdRecovery = 'INCOMPLETE'
        $script:State.partialIdRecoveryNote =
            'One or more readback requests failed; previously captured IDs remain in the results file.'
    }
}

function Write-Summary {
    $outcome = [string]$script:State.outcome
    Write-Host ''
    Write-Host "Learnspace staging API rehearsal: $outcome"
    if (-not [string]::IsNullOrWhiteSpace($script:FailureStage)) {
        Write-Host "Last stage: $($script:FailureStage)"
    }
    if (-not [string]::IsNullOrWhiteSpace($script:FailureMessage)) {
        Write-Host "Failure: $($script:FailureMessage)"
    }

    Write-Host 'Sanitized HTTP status codes:'
    foreach ($entry in $script:State.httpStatuses) {
        $code = if ($null -eq $entry.statusCode) { 'no response' } else { [string]$entry.statusCode }
        Write-Host ("  {0}: {1}" -f $entry.check, $code)
    }

    $ids = $script:State.syntheticIds
    Write-Host 'Synthetic IDs (passwords and JWTs are not recorded):'
    Write-Host ("  administrator={0}; teacher={1}; student1={2}; student2={3}; course={4}; assignment={5}" -f `
        $script:AdminId, $ids.teacherId, $ids.student1Id, $ids.student2Id, $ids.courseId, $ids.assignmentId)
    if ($null -ne $script:State.sha256.upload) {
        Write-Host ("SHA-256 upload={0}" -f $script:State.sha256.upload)
        Write-Host ("SHA-256 student-download={0}" -f $script:State.sha256.studentDownload)
        Write-Host ("SHA-256 teacher-download={0}" -f $script:State.sha256.teacherDownload)
        Write-Host ("SHA-256 integrity match={0}" -f $script:State.sha256.allMatch)
    }
    Write-Host "Sanitized results: $($script:StatePath)"
    Write-Host "Cleanup parameters (not executed): $($script:CleanupPath)"
    if (Test-Path -LiteralPath $script:KeyQueryPath) {
        Write-Host "Read-only attachment-key query: $($script:KeyQueryPath)"
    }
    Write-Host 'Hosted cleanup was not executed. Separate administrator approval is required.'
}

try {
    if ($PSVersionTable.PSVersion.Major -lt 5) {
        throw 'PowerShell 5.1 or later is required.'
    }
    if ((Test-Path -LiteralPath $script:StatePath) -or
        (Test-Path -LiteralPath $script:CleanupPath) -or
        (Test-Path -LiteralPath $script:KeyQueryPath)) {
        $script:FailureStage = 'output-file preflight'
        $script:FailureMessage =
            'An output file for this run marker already exists; refusing to overwrite or repeat the rehearsal.'
        throw $script:FailureMessage
    }

    $script:CanWriteArtifacts = $true
    $script:HttpClient = [System.Net.Http.HttpClient]::new()
    $script:HttpClient.Timeout = [TimeSpan]::FromSeconds(60)
    Save-State

    $ready = Invoke-JsonRequest -Name 'backend readiness' -Method GET `
        -Path '/actuator/health/readiness' -ExpectedStatus @(200)
    Assert-That -Condition ($ready.Json.status -eq 'UP') -Name 'backend readiness is UP'

    $script:AdminPasswordSecure = Read-Host `
        -Prompt 'Synthetic staging administrator password (no echo)' -AsSecureString
    if ($null -eq $script:AdminPasswordSecure -or $script:AdminPasswordSecure.Length -lt 1) {
        $script:FailureStage = 'administrator password prompt'
        throw 'No administrator password was entered.'
    }

    $script:AdminPasswordBstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR(
        $script:AdminPasswordSecure)
    $script:AdminPasswordPlain = [Runtime.InteropServices.Marshal]::PtrToStringBSTR(
        $script:AdminPasswordBstr)
    try {
        $adminLogin = Invoke-JsonRequest -Name 'administrator login' -Method POST `
            -Path '/api/admin/login' -ExpectedStatus @(200) -JsonBody @{
                email = $script:AdminEmail
                password = $script:AdminPasswordPlain
            }
    }
    finally {
        if ($script:AdminPasswordBstr -ne [IntPtr]::Zero) {
            [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($script:AdminPasswordBstr)
            $script:AdminPasswordBstr = [IntPtr]::Zero
        }
        if ($null -ne $script:AdminPasswordSecure) {
            $script:AdminPasswordSecure.Dispose()
            $script:AdminPasswordSecure = $null
        }
        $script:AdminPasswordPlain = $null
    }

    $script:AdminToken = [string]$adminLogin.Json.token
    Assert-That -Condition (
        $adminLogin.Json.success -eq $true -and
        $adminLogin.Json.user.id -eq $script:AdminId -and
        $adminLogin.Json.user.role -eq 'admin' -and
        $adminLogin.Json.user.email -ieq $script:AdminEmail -and
        -not [string]::IsNullOrWhiteSpace($script:AdminToken)
    ) -Name 'administrator identity and role'

    $settings = Invoke-JsonRequest -Name 'registration setting readback' -Method GET `
        -Path '/api/admin/settings' -Token $script:AdminToken
    Assert-That -Condition ($settings.Json.data.registration_open -eq $true) `
        -Name 'registration is already open (no setting changed)'

    $existingTeachers = Invoke-JsonRequest -Name 'teacher marker preflight' -Method GET `
        -Path '/api/admin/teachers' -Token $script:AdminToken
    $existingStudents = Invoke-JsonRequest -Name 'student marker preflight' -Method GET `
        -Path '/api/admin/students' -Token $script:AdminToken
    $existingCourses = Invoke-JsonRequest -Name 'course marker preflight' -Method GET `
        -Path '/api/admin/courses' -Token $script:AdminToken
    $existingAssignments = Invoke-JsonRequest -Name 'assignment marker preflight' -Method GET `
        -Path '/api/admin/assignments' -Token $script:AdminToken

    $teacherCollision = Find-Record -Records (Get-Array $existingTeachers.Json.data) `
        -Field 'email' -Value $script:TeacherEmail
    $student1Collision = Find-Record -Records (Get-Array $existingStudents.Json.data) `
        -Field 'email' -Value $script:Student1Email
    $student2Collision = Find-Record -Records (Get-Array $existingStudents.Json.data) `
        -Field 'email' -Value $script:Student2Email
    $courseCollision = Find-Record -Records (Get-Array $existingCourses.Json.data) `
        -Field 'title' -Value $script:CourseTitle
    $assignmentCollision = Find-Record -Records (Get-Array $existingAssignments.Json.data) `
        -Field 'title' -Value $script:AssignmentTitle
    Assert-That -Condition (
        $null -eq $teacherCollision -and $null -eq $student1Collision -and
        $null -eq $student2Collision -and $null -eq $courseCollision -and
        $null -eq $assignmentCollision
    ) -Name 'unique synthetic marker is unused'

    $script:FailureStage = 'teacher registration'
    $script:TeacherPassword = [Guid]::NewGuid().ToString('N') + 'Stg!9'
    $teacherRegistration = Invoke-JsonRequest -Name 'synthetic teacher registration' `
        -Method POST -Path '/api/auth/register-teacher' -ExpectedStatus @(201) -JsonBody @{
            name = 'Staging Rehearsal Teacher'
            email = $script:TeacherEmail
            phone = (New-SyntheticPhone)
            dob = '1988-01-01'
            designation = 'Staging rehearsal instructor'
            password = $script:TeacherPassword
        }
    $teacherId = Get-Id $teacherRegistration.Json.user
    $script:State.syntheticIds.teacherId = $teacherId
    Save-State
    Assert-That -Condition (
        $teacherRegistration.Json.success -eq $true -and
        $teacherRegistration.Json.user.role -eq 'teacher' -and
        $teacherRegistration.Json.user.email -ieq $script:TeacherEmail -and
        $teacherRegistration.Json.user.is_active -eq $false -and
        $null -ne $teacherId
    ) -Name 'teacher registered inactive with exact synthetic identity'

    $teacherActivation = Invoke-JsonRequest -Name 'admin teacher approval' -Method POST `
        -Path '/api/admin/teachers/toggle-status' -Token $script:AdminToken `
        -ExpectedStatus @(200) -JsonBody @{ id = $teacherId }
    Assert-That -Condition ($teacherActivation.Json.is_active -eq $true) `
        -Name 'synthetic teacher activated by administrator'

    $teacherList = Invoke-JsonRequest -Name 'teacher account PostgreSQL readback' `
        -Method GET -Path '/api/admin/teachers' -Token $script:AdminToken
    $teacherRecord = $null
    foreach ($record in (Get-Array $teacherList.Json.data)) {
        if ($record.id -eq $teacherId -and $record.email -ieq $script:TeacherEmail -and
            $record.is_active -eq $true) {
            $teacherRecord = $record
            break
        }
    }
    Assert-That -Condition ($null -ne $teacherRecord) `
        -Name 'teacher account read back as active'

    $teacherLogin = Invoke-JsonRequest -Name 'teacher login' -Method POST `
        -Path '/api/auth/login' -ExpectedStatus @(200) -JsonBody @{
            email = $script:TeacherEmail
            password = $script:TeacherPassword
        }
    $script:TeacherToken = [string]$teacherLogin.Json.token
    Assert-That -Condition (
        $teacherLogin.Json.success -eq $true -and
        $teacherLogin.Json.user.id -eq $teacherId -and
        $teacherLogin.Json.user.role -eq 'teacher' -and
        -not [string]::IsNullOrWhiteSpace($script:TeacherToken)
    ) -Name 'teacher authentication identity and role'
    $script:TeacherPassword = $null

    $courseResponse = Invoke-JsonRequest -Name 'teacher course creation' -Method POST `
        -Path '/api/teachers/courses' -Token $script:TeacherToken -ExpectedStatus @(201) `
        -JsonBody @{
            title = $script:CourseTitle
            category = 'Staging rehearsal'
            level = 'Beginner'
            duration = '1 hour'
            description = 'Synthetic attachment authorization rehearsal.'
        }
    $courseId = Get-Id $courseResponse.Json.data
    $script:State.syntheticIds.courseId = $courseId
    Save-State
    Assert-That -Condition (
        $courseResponse.Json.success -eq $true -and
        $courseResponse.Json.data.teacher_id -eq $teacherId -and
        $courseResponse.Json.data.status -eq 'pending' -and
        $null -ne $courseId
    ) -Name 'teacher-created course is pending and owned by synthetic teacher'

    $courseApproval = Invoke-JsonRequest -Name 'admin course publication' -Method PUT `
        -Path "/api/admin/courses/$courseId/status" -Token $script:AdminToken `
        -ExpectedStatus @(200) -JsonBody @{ status = 'published' }
    Assert-That -Condition ($courseApproval.Json.data.status -eq 'published') `
        -Name 'synthetic course published by administrator'

    $courseList = Invoke-JsonRequest -Name 'course PostgreSQL readback' -Method GET `
        -Path '/api/admin/courses' -Token $script:AdminToken
    $courseRecord = $null
    foreach ($record in (Get-Array $courseList.Json.data)) {
        if ($record.id -eq $courseId -and $record.teacher_id -eq $teacherId -and
            $record.title -ceq $script:CourseTitle -and $record.status -eq 'published') {
            $courseRecord = $record
            break
        }
    }
    Assert-That -Condition ($null -ne $courseRecord) -Name 'course read back as published'

    $script:Student1Password = [Guid]::NewGuid().ToString('N') + 'Stg!9'
    $student1Registration = Invoke-JsonRequest -Name 'synthetic student one registration' `
        -Method POST -Path '/api/auth/register' -ExpectedStatus @(201) -JsonBody @{
            name = 'Staging Rehearsal Student One'
            email = $script:Student1Email
            phone = (New-SyntheticPhone)
            dob = '2000-01-01'
            password = $script:Student1Password
        }
    $student1Id = Get-Id $student1Registration.Json.user
    $script:State.syntheticIds.student1Id = $student1Id
    Save-State
    Assert-That -Condition (
        $student1Registration.Json.success -eq $true -and
        $student1Registration.Json.user.role -eq 'student' -and
        $student1Registration.Json.user.email -ieq $script:Student1Email -and
        $null -ne $student1Id
    ) -Name 'student one registered with exact synthetic identity'

    $script:Student2Password = [Guid]::NewGuid().ToString('N') + 'Stg!9'
    $student2Registration = Invoke-JsonRequest -Name 'synthetic student two registration' `
        -Method POST -Path '/api/auth/register' -ExpectedStatus @(201) -JsonBody @{
            name = 'Staging Rehearsal Student Two'
            email = $script:Student2Email
            phone = (New-SyntheticPhone)
            dob = '2000-01-02'
            password = $script:Student2Password
        }
    $student2Id = Get-Id $student2Registration.Json.user
    $script:State.syntheticIds.student2Id = $student2Id
    Save-State
    Assert-That -Condition (
        $student2Registration.Json.success -eq $true -and
        $student2Registration.Json.user.role -eq 'student' -and
        $student2Registration.Json.user.email -ieq $script:Student2Email -and
        $null -ne $student2Id
    ) -Name 'student two registered with exact synthetic identity'

    $student1Login = Invoke-JsonRequest -Name 'student one login' -Method POST `
        -Path '/api/auth/login' -ExpectedStatus @(200) -JsonBody @{
            email = $script:Student1Email
            password = $script:Student1Password
        }
    $script:Student1Token = [string]$student1Login.Json.token
    Assert-That -Condition (
        $student1Login.Json.success -eq $true -and
        $student1Login.Json.user.id -eq $student1Id -and
        $student1Login.Json.user.role -eq 'student' -and
        -not [string]::IsNullOrWhiteSpace($script:Student1Token)
    ) -Name 'student one authentication identity and role'
    $script:Student1Password = $null

    $student2Login = Invoke-JsonRequest -Name 'student two login' -Method POST `
        -Path '/api/auth/login' -ExpectedStatus @(200) -JsonBody @{
            email = $script:Student2Email
            password = $script:Student2Password
        }
    $script:Student2Token = [string]$student2Login.Json.token
    Assert-That -Condition (
        $student2Login.Json.success -eq $true -and
        $student2Login.Json.user.id -eq $student2Id -and
        $student2Login.Json.user.role -eq 'student' -and
        -not [string]::IsNullOrWhiteSpace($script:Student2Token)
    ) -Name 'student two authentication identity and role'
    $script:Student2Password = $null

    $enrollment1 = Invoke-JsonRequest -Name 'student one course enrollment' -Method POST `
        -Path '/api/students/enroll' -Token $script:Student1Token -ExpectedStatus @(201) `
        -JsonBody @{ courseId = $courseId }
    Assert-That -Condition (
        $enrollment1.Json.success -eq $true -and
        $enrollment1.Json.data.user_id -eq $student1Id -and
        $enrollment1.Json.data.course_id -eq $courseId
    ) -Name 'student one enrolled in synthetic course'

    $enrollment2 = Invoke-JsonRequest -Name 'student two course enrollment' -Method POST `
        -Path '/api/students/enroll' -Token $script:Student2Token -ExpectedStatus @(201) `
        -JsonBody @{ courseId = $courseId }
    Assert-That -Condition (
        $enrollment2.Json.success -eq $true -and
        $enrollment2.Json.data.user_id -eq $student2Id -and
        $enrollment2.Json.data.course_id -eq $courseId
    ) -Name 'student two enrolled in synthetic course'

    $enrollmentReadback = Invoke-JsonRequest -Name 'enrollment PostgreSQL readback' `
        -Method GET -Path '/api/admin/enrollments' -Token $script:AdminToken
    $enrollmentRows = Get-Array $enrollmentReadback.Json.data
    $hasEnrollment1 = $false
    $hasEnrollment2 = $false
    foreach ($record in $enrollmentRows) {
        if ($record.course_id -eq $courseId -and $record.user_id -eq $student1Id -and
            $record.user_email -ieq $script:Student1Email) {
            $hasEnrollment1 = $true
        }
        if ($record.course_id -eq $courseId -and $record.user_id -eq $student2Id -and
            $record.user_email -ieq $script:Student2Email) {
            $hasEnrollment2 = $true
        }
    }
    Assert-That -Condition ($hasEnrollment1 -and $hasEnrollment2) `
        -Name 'both enrollments read back from PostgreSQL-backed store'

    $deadline = [DateTime]::UtcNow.Date.AddDays(30).ToString('yyyy-MM-dd')
    $assignmentResponse = Invoke-JsonRequest -Name 'teacher assignment creation' `
        -Method POST -Path '/api/teachers/assignments' -Token $script:TeacherToken `
        -ExpectedStatus @(201) -JsonBody @{
            course_id = $courseId
            title = $script:AssignmentTitle
            deadline = $deadline
            total_marks = 10
            description = 'Synthetic private attachment access rehearsal.'
        }
    $assignmentId = Get-Id $assignmentResponse.Json.data
    $script:State.syntheticIds.assignmentId = $assignmentId
    Save-State
    Assert-That -Condition (
        $assignmentResponse.Json.success -eq $true -and
        $assignmentResponse.Json.data.course_id -eq $courseId -and
        $assignmentResponse.Json.data.teacher_id -eq $teacherId -and
        $assignmentResponse.Json.data.status -eq 'open' -and
        $null -ne $assignmentId
    ) -Name 'assignment created for synthetic course and teacher'

    $assignmentReadback = Invoke-JsonRequest -Name 'assignment PostgreSQL readback' `
        -Method GET -Path '/api/admin/assignments' -Token $script:AdminToken
    $assignmentRecord = $null
    foreach ($record in (Get-Array $assignmentReadback.Json.data)) {
        if ($record.id -eq $assignmentId -and $record.course_id -eq $courseId -and
            $record.teacher_id -eq $teacherId -and $record.title -ceq $script:AssignmentTitle) {
            $assignmentRecord = $record
            break
        }
    }
    Assert-That -Condition ($null -ne $assignmentRecord) `
        -Name 'assignment read back from PostgreSQL-backed store'

    $student1Assignments = Invoke-JsonRequest -Name 'student one assignment visibility' `
        -Method GET -Path '/api/students/assignments' -Token $script:Student1Token
    $student2Assignments = Invoke-JsonRequest -Name 'student two assignment visibility' `
        -Method GET -Path '/api/students/assignments' -Token $script:Student2Token
    $student1CanSeeAssignment = $false
    foreach ($record in (Get-Array $student1Assignments.Json)) {
        if ($record.id -eq $assignmentId) { $student1CanSeeAssignment = $true }
    }
    $student2CanSeeAssignment = $false
    foreach ($record in (Get-Array $student2Assignments.Json)) {
        if ($record.id -eq $assignmentId) { $student2CanSeeAssignment = $true }
    }
    Assert-That -Condition ($student1CanSeeAssignment -and $student2CanSeeAssignment) `
        -Name 'both enrolled students can see the published assignment'

    $beforeWork1 = Invoke-JsonRequest -Name 'student one pre-upload work check' `
        -Method GET -Path '/api/students/assignment-work' -Token $script:Student1Token
    $beforeWork2 = Invoke-JsonRequest -Name 'student two pre-upload work check' `
        -Method GET -Path '/api/students/assignment-work' -Token $script:Student2Token
    $beforeRows1 = @((Get-Array $beforeWork1.Json) | Where-Object {
        [string]$_.assignment_id -eq [string]$assignmentId
    })
    $beforeRows2 = @((Get-Array $beforeWork2.Json) | Where-Object {
        [string]$_.assignment_id -eq [string]$assignmentId
    })
    Assert-That -Condition ($beforeRows1.Count -eq 0 -and $beforeRows2.Count -eq 0) `
        -Name 'no existing submission or attachment for either student'

    $beforeAttachment1 = Invoke-HttpRequest -Name 'student one pre-upload attachment check' `
        -Method GET -Path "/api/students/assignments/$assignmentId/attachment" `
        -Token $script:Student1Token -ExpectedStatus @(404)
    $beforeAttachment2 = Invoke-HttpRequest -Name 'student two pre-upload attachment check' `
        -Method GET -Path "/api/students/assignments/$assignmentId/attachment" `
        -Token $script:Student2Token -ExpectedStatus @(404)
    Assert-That -Condition (
        $beforeAttachment1.StatusCode -eq 404 -and $beforeAttachment2.StatusCode -eq 404
    ) -Name 'no existing attachment metadata or object for either student'

    $pdfBytes = New-MinimalPdfBytes
    Assert-That -Condition (
        $pdfBytes.Length -gt 100 -and
        [System.Text.Encoding]::ASCII.GetString($pdfBytes, 0, 5) -eq '%PDF-'
    ) -Name 'generated a minimal valid PDF test attachment'
    $script:PdfPath = Join-Path $env:TEMP ("learnspace-attachment-" + [Guid]::NewGuid().ToString('N') + '.pdf')
    [System.IO.File]::WriteAllBytes($script:PdfPath, $pdfBytes)
    $script:State.sha256.upload = Get-Sha256 -Bytes $pdfBytes
    Save-State

    $multipart = [System.Net.Http.MultipartFormDataContent]::new()
    $fileStream = [System.IO.File]::OpenRead($script:PdfPath)
    $fileContent = [System.Net.Http.StreamContent]::new($fileStream)
    $fileContent.Headers.ContentType =
        [System.Net.Http.Headers.MediaTypeHeaderValue]::Parse('application/pdf')
    $multipart.Add($fileContent, 'file', [System.IO.Path]::GetFileName($script:PdfPath))
    $submissionText = "$($script:RunMarker) synthetic assignment attachment rehearsal."
    $multipart.Add(
        [System.Net.Http.StringContent]::new($submissionText, [System.Text.Encoding]::UTF8),
        'text')

    $upload = Invoke-HttpRequest -Name 'student one assignment upload' -Method POST `
        -Path "/api/students/assignments/$assignmentId/submissions" `
        -Token $script:Student1Token -Content $multipart -ExpectedStatus @(201)
    Assert-That -Condition ($upload.StatusCode -eq 201) -Name 'authenticated multipart upload accepted'

    $afterWork1 = Invoke-JsonRequest -Name 'student one PostgreSQL work readback' `
        -Method GET -Path '/api/students/assignment-work' -Token $script:Student1Token
    $afterRows1 = @((Get-Array $afterWork1.Json) | Where-Object {
        [string]$_.assignment_id -eq [string]$assignmentId
    })
    Assert-That -Condition (
        $afterRows1.Count -eq 1 -and $afterRows1[0].has_attachment -eq $true -and
        $afterRows1[0].submission_text -eq $submissionText
    ) -Name 'PostgreSQL work row and attachment metadata read back'

    $afterWork2 = Invoke-JsonRequest -Name 'student two PostgreSQL work readback' `
        -Method GET -Path '/api/students/assignment-work' -Token $script:Student2Token
    $afterRows2 = @((Get-Array $afterWork2.Json) | Where-Object {
        [string]$_.assignment_id -eq [string]$assignmentId
    })
    Assert-That -Condition ($afterRows2.Count -eq 0) `
        -Name 'student two has no submission for student one work'

    $teacherReview = Invoke-JsonRequest -Name 'teacher assignment review readback' `
        -Method GET -Path "/api/teachers/assignments/$assignmentId/submissions" `
        -Token $script:TeacherToken
    $reviewRows = Get-Array $teacherReview.Json
    $reviewRecord = $null
    foreach ($record in $reviewRows) {
        if ($record.student_id -eq $student1Id -and $record.has_attachment -eq $true) {
            $reviewRecord = $record
            break
        }
    }
    Assert-That -Condition ($null -ne $reviewRecord) `
        -Name 'authorized teacher sees attachment metadata in assignment review'

    $studentDownload = Invoke-HttpRequest -Name 'student one attachment download' -Method GET `
        -Path "/api/students/assignments/$assignmentId/attachment" `
        -Token $script:Student1Token -ExpectedStatus @(200)
    $script:State.sha256.studentDownload = Get-Sha256 -Bytes $studentDownload.Bytes
    Assert-That -Condition (
        $studentDownload.Bytes.Length -eq $pdfBytes.Length -and
        $script:State.sha256.studentDownload -eq $script:State.sha256.upload
    ) -Name 'student download matches uploaded attachment SHA-256'

    $teacherDownload = Invoke-HttpRequest -Name 'authorized teacher attachment download' `
        -Method GET -Path "/api/teachers/assignments/$assignmentId/submissions/$student1Id/attachment" `
        -Token $script:TeacherToken -ExpectedStatus @(200)
    $script:State.sha256.teacherDownload = Get-Sha256 -Bytes $teacherDownload.Bytes
    Assert-That -Condition (
        $teacherDownload.Bytes.Length -eq $pdfBytes.Length -and
        $script:State.sha256.teacherDownload -eq $script:State.sha256.upload
    ) -Name 'authorized teacher download matches uploaded attachment SHA-256'

    $script:State.sha256.allMatch = (
        $script:State.sha256.upload -eq $script:State.sha256.studentDownload -and
        $script:State.sha256.upload -eq $script:State.sha256.teacherDownload
    )
    Assert-That -Condition $script:State.sha256.allMatch `
        -Name 'upload, student download, and teacher download SHA-256 values match'

    $anonymousDownload = Invoke-HttpRequest -Name 'anonymous attachment access rejection' `
        -Method GET -Path "/api/students/assignments/$assignmentId/attachment" `
        -ExpectedStatus @(401)
    Assert-That -Condition ($anonymousDownload.StatusCode -eq 401) `
        -Name 'anonymous attachment request rejected with HTTP 401'

    $crossStudentDownload = Invoke-HttpRequest -Name 'cross-student attachment access rejection' `
        -Method GET -Path "/api/students/assignments/$assignmentId/attachment" `
        -Token $script:Student2Token -ExpectedStatus @(404)
    Assert-That -Condition ($crossStudentDownload.StatusCode -eq 404) `
        -Name 'student two cannot retrieve student one attachment'

    $script:State.outcome = 'PASS'
    $script:ExitCode = 0
    $script:FailureStage = $null
    $script:FailureMessage = $null
}
catch {
    if ([string]::IsNullOrWhiteSpace($script:FailureMessage)) {
        $script:FailureMessage = 'The rehearsal stopped safely after an unexpected failure.'
    }
    $originalFailureMessage = $script:FailureMessage
    $originalFailureStage = $script:FailureStage
    Recover-PartialIds
    $script:FailureMessage = $originalFailureMessage
    $script:FailureStage = $originalFailureStage
    $script:State.outcome = 'FAIL'
    $script:ExitCode = 1
}
finally {
    if ($script:CanWriteArtifacts) {
        try {
            Write-CleanupArtifacts
        }
        catch {
            $script:State.outcome = 'FAIL'
            $script:ExitCode = 1
            $script:FailureMessage = 'Unable to save sanitized cleanup parameters.'
            $script:ArtifactPersistenceFailure = $true
        }
    }

    if ($null -ne $script:AdminPasswordBstr -and $script:AdminPasswordBstr -ne [IntPtr]::Zero) {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($script:AdminPasswordBstr)
        $script:AdminPasswordBstr = [IntPtr]::Zero
    }
    if ($null -ne $script:AdminPasswordSecure) {
        $script:AdminPasswordSecure.Dispose()
    }
    $script:AdminPasswordPlain = $null
    $script:TeacherPassword = $null
    $script:Student1Password = $null
    $script:Student2Password = $null
    $script:AdminToken = $null
    $script:TeacherToken = $null
    $script:Student1Token = $null
    $script:Student2Token = $null

    if ($null -ne $script:HttpClient) {
        $script:HttpClient.Dispose()
    }
    if (-not [string]::IsNullOrWhiteSpace($script:PdfPath) -and
        (Test-Path -LiteralPath $script:PdfPath)) {
        try {
            Remove-Item -LiteralPath $script:PdfPath -Force -ErrorAction Stop
            $script:State.localPdfDeleted = $true
        }
        catch {
            $script:State.localPdfDeleted = $false
            $script:State.outcome = 'FAIL'
            $script:ExitCode = 1
            $script:FailureMessage = 'The temporary local PDF could not be deleted.'
        }
    }
    if ($script:CanWriteArtifacts) {
        try {
            Save-State
        }
        catch {
            $script:State.outcome = 'FAIL'
            $script:ExitCode = 1
            $script:FailureMessage = 'Unable to save the final sanitized results file.'
            $script:ArtifactPersistenceFailure = $true
        }
    }
}

Write-Summary
if ($script:ArtifactPersistenceFailure) {
    Write-Host 'Result-file persistence failed; use the sanitized IDs printed above for recovery.'
}
exit $script:ExitCode
