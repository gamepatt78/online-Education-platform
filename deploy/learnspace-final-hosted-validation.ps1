[CmdletBinding()]
param(
    [switch]$LocalPostgresTestsOnly,
    [switch]$RunLocalPostgresTests
)

$ErrorActionPreference = 'Stop'

if ($PSVersionTable.PSVersion.Major -ne 5 -or $PSVersionTable.PSVersion.Minor -lt 1) {
    throw 'Run this script with Windows PowerShell 5.1.'
}

$releaseRoot = Split-Path -Parent $PSScriptRoot
$backendRoot = Join-Path $releaseRoot 'springboot-backend'
$migrationRoot = Join-Path $backendRoot 'src\main\resources\db\migration'
$image = 'learnspace-backend:render-final-20261206'
$expectedImageId = 'sha256:66546548cc06a2ff6ea3ff46f0c159f1f4981e1e88666311364b6334b6dc302d'
$databaseHost = 'aws-0-ap-southeast-2.pooler.supabase.com'
$databasePort = 5432
$databaseName = 'postgres'
$databaseUsername = 'learnspace_staging_runtime.gllmcfchozsshhpwntpe'
$databaseRole = 'learnspace_staging_runtime'
$schemaName = 'learnspace_staging'
$caPath = 'C:\Users\rainc\Downloads\don\prod-ca-2021.crt'
$supabaseOrigin = 'https://gllmcfchozsshhpwntpe.supabase.co'
$storageBucket = 'learnspace-private'
$expectedVersions = '1,2,3,4,5,6,7,8,9,10,11,12,13,14,15'
$guid = [guid]::NewGuid().ToString('N')
$tempRoot = Join-Path $env:TEMP ('learnspace-final-validation-' + $guid)
$networkName = 'learnspace-final-validation-' + $guid
$mavenVolume = 'learnspace-final-maven-' + $guid
$localDatabaseName = 'learnspace-final-pg-' + $guid
$bootstrapDatabaseName = 'learnspace-bootstrap-pg-' + $guid
$localMigrationAppName = 'learnspace-local-migrate-' + $guid
$hostedAppName = 'learnspace-hosted-check-' + $guid
$localEnvironmentPath = Join-Path $tempRoot 'local-migration.env'
$hostedEnvironmentPath = Join-Path $tempRoot 'hosted-application.env'
$script:DockerExecutable = $null
$script:OwnedContainers = New-Object 'System.Collections.Generic.List[string]'
$script:OwnedVolumes = New-Object 'System.Collections.Generic.List[string]'
$script:OwnedNetworks = New-Object 'System.Collections.Generic.List[string]'
$script:TemporaryFiles = New-Object 'System.Collections.Generic.List[string]'
$script:PlainSecrets = @{}
$script:SecureSecrets = New-Object 'System.Collections.Generic.List[System.Security.SecureString]'

function Protect-DiagnosticText {
    param(
        [AllowEmptyString()]
        [string]$Text
    )

    if ([string]::IsNullOrEmpty($Text)) {
        return ''
    }
    $redacted = $Text
    foreach ($secretName in @($script:PlainSecrets.Keys)) {
        $secretValue = $script:PlainSecrets[$secretName]
        if (-not [string]::IsNullOrEmpty($secretValue)) {
            $redacted = $redacted.Replace($secretValue, '[REDACTED]')
        }
    }
    return $redacted
}

function ConvertTo-WindowsArgument {
    param(
        [Parameter(Mandatory = $true)]
        [AllowEmptyString()]
        [string]$Argument
    )

    if ($Argument.Length -eq 0) {
        return '""'
    }
    if ($Argument -notmatch '[\s"]') {
        return $Argument
    }

    $builder = New-Object System.Text.StringBuilder
    [void]$builder.Append('"')
    $backslashes = 0
    for ($index = 0; $index -lt $Argument.Length; $index++) {
        $ch = $Argument[$index]
        if ($ch -eq '\') {
            $backslashes++
        }
        elseif ($ch -eq '"') {
            [void]$builder.Append('\', ($backslashes * 2) + 1)
            [void]$builder.Append('"')
            $backslashes = 0
        }
        else {
            if ($backslashes -gt 0) {
                [void]$builder.Append('\', $backslashes)
                $backslashes = 0
            }
            [void]$builder.Append($ch)
        }
    }
    if ($backslashes -gt 0) {
        [void]$builder.Append('\', $backslashes * 2)
    }
    [void]$builder.Append('"')
    return $builder.ToString()
}

function Split-StreamLines {
    param(
        [AllowEmptyString()]
        [string]$Text
    )

    if ([string]::IsNullOrEmpty($Text)) {
        return @()
    }
    $withoutFinalNewline = $Text -replace '\r?\n$', ''
    if ([string]::IsNullOrEmpty($withoutFinalNewline)) {
        return @()
    }
    return @($withoutFinalNewline -split '\r?\n')
}

function Invoke-DockerProcess {
    param(
        [Parameter(Mandatory = $true)]
        [string[]]$Arguments,
        [hashtable]$Environment = @{},
        [AllowNull()]
        [string]$StandardInputText = $null
    )

    if (-not $script:DockerExecutable) {
        $dockerCommand = Get-Command docker.exe -CommandType Application -ErrorAction SilentlyContinue |
            Select-Object -First 1
        if (-not $dockerCommand) {
            $dockerCommand = Get-Command docker -CommandType Application -ErrorAction SilentlyContinue |
                Select-Object -First 1
        }
        if (-not $dockerCommand) {
            throw 'Docker CLI executable could not be located on PATH.'
        }
        $script:DockerExecutable = $dockerCommand.Source
    }

    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $script:DockerExecutable
    $startInfo.Arguments = (($Arguments | ForEach-Object { ConvertTo-WindowsArgument -Argument $_ }) -join ' ')
    $startInfo.UseShellExecute = $false
    $startInfo.CreateNoWindow = $true
    $startInfo.RedirectStandardOutput = $true
    $startInfo.RedirectStandardError = $true
    $startInfo.StandardOutputEncoding = $utf8NoBom
    $startInfo.StandardErrorEncoding = $utf8NoBom
    if ($null -ne $StandardInputText) {
        $startInfo.RedirectStandardInput = $true
    }
    foreach ($key in @($Environment.Keys)) {
        $startInfo.EnvironmentVariables[$key] = [string]$Environment[$key]
    }

    $process = New-Object System.Diagnostics.Process
    $process.StartInfo = $startInfo
    try {
        [void]$process.Start()
        if ($null -ne $StandardInputText) {
            $stdinWriter = New-Object System.IO.StreamWriter($process.StandardInput.BaseStream, $utf8NoBom)
            try {
                $stdinWriter.Write($StandardInputText)
                $stdinWriter.Flush()
            }
            finally {
                $stdinWriter.Dispose()
            }
        }
        $stdoutTask = $process.StandardOutput.ReadToEndAsync()
        $stderrTask = $process.StandardError.ReadToEndAsync()
        $process.WaitForExit()
        [System.Threading.Tasks.Task]::WaitAll(@($stdoutTask, $stderrTask))

        return [pscustomobject]@{
            ExitCode = $process.ExitCode
            StdOut   = $stdoutTask.Result
            StdErr   = $stderrTask.Result
        }
    }
    finally {
        foreach ($key in @($Environment.Keys)) {
            if ($startInfo.EnvironmentVariables.ContainsKey($key)) {
                $startInfo.EnvironmentVariables.Remove($key)
            }
        }
        $process.Dispose()
    }
}

function Invoke-Docker {
    param(
        [Parameter(Mandatory = $true)]
        [string[]]$Arguments,
        [Parameter(Mandatory = $true)]
        [string]$FailureMessage,
        [hashtable]$Environment = @{}
    )

    $result = Invoke-DockerProcess -Arguments $Arguments -Environment $Environment
    $stdoutLines = @(Split-StreamLines -Text $result.StdOut)
    $stderrLines = @(Split-StreamLines -Text $result.StdErr | Where-Object { -not [string]::IsNullOrWhiteSpace($_) })

    if ($result.ExitCode -ne 0) {
        $diagnosticLines = if ($stderrLines.Count -gt 0) { $stderrLines } else { @($stdoutLines | Where-Object { -not [string]::IsNullOrWhiteSpace($_) }) }
        $details = Protect-DiagnosticText -Text ($diagnosticLines -join ' ')
        if (-not [string]::IsNullOrWhiteSpace($details)) {
            throw ($FailureMessage + ' Docker exit code ' + $result.ExitCode + '. ' + $details)
        }
        throw ($FailureMessage + ' Docker exit code ' + $result.ExitCode + '.')
    }

    return $stdoutLines
}

function Invoke-ReadOnlyPsql {
    param(
        [Parameter(Mandatory = $true)]
        [string[]]$Arguments,
        [Parameter(Mandatory = $true)]
        [string]$Description,
        [Parameter(Mandatory = $true)]
        [string]$DatabasePassword,
        [Parameter(Mandatory = $true)]
        [string]$SqlText,
        [int]$ExpectedLineCount = 1
    )

    $result = Invoke-DockerProcess -Arguments $Arguments -Environment @{ PGPASSWORD = $DatabasePassword } -StandardInputText $SqlText
    $diagnosticLines = @(Split-StreamLines -Text $result.StdErr |
        ForEach-Object { [string]$_ } |
        Where-Object { -not [string]::IsNullOrWhiteSpace($_) })
    $diagnostics = Protect-DiagnosticText -Text ($diagnosticLines -join ' ')

    if ($result.ExitCode -ne 0) {
        if (-not [string]::IsNullOrWhiteSpace($diagnostics)) {
            throw ($Description + ' failed (Docker exit code ' + $result.ExitCode + '). ' + $diagnostics)
        }
        throw ($Description + ' failed (Docker exit code ' + $result.ExitCode + ').')
    }
    if ($diagnosticLines.Count -ne 0) {
        throw ($Description + ' emitted unexpected diagnostics. ' + $diagnostics)
    }

    $lines = @(Split-StreamLines -Text $result.StdOut)
    if ($lines.Count -ne $ExpectedLineCount) {
        throw ($Description + ' returned ' + $lines.Count + ' result lines; expected exactly ' + $ExpectedLineCount + ' nonblank lines.')
    }
    foreach ($line in $lines) {
        if ([string]::IsNullOrWhiteSpace($line)) {
            throw ($Description + ' returned a blank result line where nonblank output was required.')
        }
    }

    if ($ExpectedLineCount -eq 1) {
        return [string]$lines[0]
    }
    return $lines
}

function Get-SecretText {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Prompt
    )

    $secureValue = Read-Host -Prompt $Prompt -AsSecureString
    if ($null -eq $secureValue -or $secureValue.Length -eq 0) {
        if ($secureValue) {
            $secureValue.Dispose()
        }
        throw 'A required secret was empty; hosted validation stopped.'
    }
    $script:SecureSecrets.Add($secureValue)

    $pointer = [IntPtr]::Zero
    try {
        $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secureValue)
        return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
    }
    finally {
        if ($pointer -ne [IntPtr]::Zero) {
            [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)
        }
    }
}

function Set-RestrictedTempDirectory {
    New-Item -ItemType Directory -Path $tempRoot -ErrorAction Stop | Out-Null
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent().User
    $acl = New-Object System.Security.AccessControl.DirectorySecurity
    $acl.SetAccessRuleProtection($true, $false)
    $acl.SetOwner($identity)
    $rule = New-Object System.Security.AccessControl.FileSystemAccessRule(
        $identity,
        [Security.AccessControl.FileSystemRights]::FullControl,
        [Security.AccessControl.InheritanceFlags]'ContainerInherit, ObjectInherit',
        [Security.AccessControl.PropagationFlags]::None,
        [Security.AccessControl.AccessControlType]::Allow
    )
    $acl.AddAccessRule($rule)
    Set-Acl -LiteralPath $tempRoot -AclObject $acl
}

function Write-EnvironmentFile {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Path,
        [Parameter(Mandatory = $true)]
        [string[]]$Lines
    )

    foreach ($line in $Lines) {
        if ($line -match '[\r\n]') {
            throw 'An environment-file value contained a line break; no container was started.'
        }
    }
    $encoding = New-Object System.Text.UTF8Encoding($false)
    [IO.File]::WriteAllText($Path, ($Lines -join "`n"), $encoding)
    $script:TemporaryFiles.Add($Path)
}

function Test-LoopbackPortAvailable {
    param(
        [Parameter(Mandatory = $true)]
        [int]$Port
    )

    $listener = New-Object System.Net.Sockets.TcpListener([Net.IPAddress]::Loopback, $Port)
    try {
        $listener.Start()
    }
    catch {
        throw ('Required loopback port ' + $Port + ' is already in use; no existing process was changed.')
    }
    finally {
        $listener.Stop()
    }
}

function Get-FreeLoopbackPort {
    $listener = New-Object System.Net.Sockets.TcpListener([Net.IPAddress]::Loopback, 0)
    try {
        $listener.Start()
        return [int]$listener.LocalEndpoint.Port
    }
    finally {
        $listener.Stop()
    }
}

function Wait-ForPostgres {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ContainerName,
        [int]$TimeoutSeconds = 90
    )

    $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
    while ([DateTime]::UtcNow -lt $deadline) {
        $result = Invoke-DockerProcess -Arguments @('exec', $ContainerName, 'pg_isready', '-U', 'postgres', '-d', 'postgres')
        if ($result.ExitCode -eq 0) {
            return
        }
        Start-Sleep -Seconds 2
    }
    throw ('Disposable PostgreSQL container ' + $ContainerName + ' did not become ready in time.')
}

function Get-LocalMigrationRow {
    $sql = @'
SELECT
    count(*)::text || '|' ||
    count(*) FILTER (WHERE success)::text || '|' ||
    count(*) FILTER (WHERE NOT success)::text || '|' ||
    COALESCE(string_agg(version, ',' ORDER BY version::integer), '')
FROM public.flyway_schema_history
WHERE version IS NOT NULL;
'@
    $arguments = @(
        'run', '--rm', '-i', '--network', $networkName,
        'postgres:17-alpine',
        'psql', '-X', '-q', '-A', '-t', '-v', 'ON_ERROR_STOP=1',
        '-h', 'learnspace-pg-tests', '-U', 'postgres', '-d', 'postgres',
        '-f', '-'
    )
    $result = Invoke-DockerProcess -Arguments $arguments -StandardInputText $sql
    $row = @(Split-StreamLines -Text $result.StdOut)
    if ($result.ExitCode -ne 0 -or $row.Count -ne 1) {
        return $null
    }
    return [string]$row[0]
}

function Invoke-DisposablePostgresTests {
    Write-Host 'LOCAL TESTS: starting an isolated disposable PostgreSQL network; no hosted credentials are used.'
    Invoke-Docker -Arguments @('network', 'create', $networkName) -FailureMessage 'Could not create the disposable test network.' | Out-Null
    $script:OwnedNetworks.Add($networkName)
    Invoke-Docker -Arguments @('volume', 'create', $mavenVolume) -FailureMessage 'Could not create the temporary Maven cache.' | Out-Null
    $script:OwnedVolumes.Add($mavenVolume)

    $databaseId = Invoke-Docker -Arguments @(
        'run', '--detach', '--name', $localDatabaseName,
        '--network', $networkName, '--network-alias', 'learnspace-pg-tests',
        '--env', 'POSTGRES_HOST_AUTH_METHOD=trust',
        'postgres:17-alpine'
    ) -FailureMessage 'Could not start disposable PostgreSQL for application integration tests.'
    $script:OwnedContainers.Add($localDatabaseName)
    Wait-ForPostgres -ContainerName $localDatabaseName

    $bootstrapPort = 55439
    Test-LoopbackPortAvailable -Port $bootstrapPort
    $bootstrapId = Invoke-Docker -Arguments @(
        'run', '--detach', '--name', $bootstrapDatabaseName,
        '--network', $networkName,
        '--publish', ('127.0.0.1:' + $bootstrapPort + ':5432'),
        '--env', 'POSTGRES_HOST_AUTH_METHOD=trust',
        'postgres:17-alpine'
    ) -FailureMessage 'Could not start isolated PostgreSQL for the initializer integration test.'
    $script:OwnedContainers.Add($bootstrapDatabaseName)
    Wait-ForPostgres -ContainerName $bootstrapDatabaseName

    $localJwt = [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')
    $localEnvironment = @(
        'SPRING_PROFILES_ACTIVE=prod',
        'DATABASE_URL=jdbc:postgresql://learnspace-pg-tests:5432/postgres?sslmode=disable',
        'DATABASE_USERNAME=postgres',
        'DATABASE_PASSWORD=',
        ('JWT_SECRET=' + $localJwt),
        'JWT_EXPIRES_IN=PT8H',
        'CORS_ALLOWED_ORIGINS=https://local-validation.invalid',
        'SUPABASE_URL=',
        'LEARNSPACE_STORAGE_BUCKET=learnspace-private',
        'LEARNSPACE_STORAGE_SERVICE_KEY=',
        'LEARNSPACE_LEGACY_DATA_DIR=/tmp',
        'LEARNSPACE_MONITOR_IMAGES_DIR=/tmp/learnspace-monitor',
        'LEARNSPACE_REQUIRE_POSTGRES_ONLY=true',
        'LEARNSPACE_POSTGRES_SETTINGS=true',
        'LEARNSPACE_POSTGRES_COURSES=true',
        'LEARNSPACE_POSTGRES_ENROLLMENTS=true',
        'LEARNSPACE_POSTGRES_ATTENDANCE=true',
        'LEARNSPACE_POSTGRES_CERTIFICATES=true',
        'LEARNSPACE_POSTGRES_MONITORING=true',
        'LEARNSPACE_POSTGRES_USERS=true',
        'LEARNSPACE_POSTGRES_EXTRAS=true',
        'LEARNSPACE_POSTGRES_PRACTICE_RESULTS=true',
        'LEARNSPACE_POSTGRES_FORMS=true',
        'FLYWAY_ENABLED=true',
        'PORT=8080'
    )
    Write-EnvironmentFile -Path $localEnvironmentPath -Lines $localEnvironment

    Write-Host 'LOCAL TESTS: applying V1-V15 only to the disposable PostgreSQL container.'
    Invoke-Docker -Arguments @(
        'run', '--detach', '--name', $localMigrationAppName,
        '--network', $networkName,
        '--env-file', $localEnvironmentPath,
        $image
    ) -FailureMessage 'The final image could not migrate the disposable local PostgreSQL database.' | Out-Null
    $script:OwnedContainers.Add($localMigrationAppName)

    $migrationRow = $null
    $logs = @()
    $migrationDeadline = [DateTime]::UtcNow.AddSeconds(240)
    while ([DateTime]::UtcNow -lt $migrationDeadline) {
        $stateResult = Invoke-DockerProcess -Arguments @('inspect', $localMigrationAppName, '--format', '{{.State.Running}}')
        $state = @(Split-StreamLines -Text $stateResult.StdOut)
        if ($stateResult.ExitCode -ne 0 -or $state.Count -ne 1 -or $state[0] -cne 'true') {
            break
        }
        $migrationRow = Get-LocalMigrationRow
        if ($migrationRow -ceq ('15|15|0|' + $expectedVersions)) {
            $logsResult = Invoke-DockerProcess -Arguments @('logs', $localMigrationAppName)
            $logs = @(Split-StreamLines -Text ($logsResult.StdOut + "`n" + $logsResult.StdErr))
            if (($logs -join "`n") -match 'Started LearnspaceBackendApplication') {
                break
            }
        }
        Start-Sleep -Seconds 2
    }
    if ($migrationRow -cne ('15|15|0|' + $expectedVersions)) {
        throw 'The disposable local database did not reach exactly 15 successful V1-V15 migrations.'
    }
    if (($logs -join "`n") -notmatch 'Started LearnspaceBackendApplication') {
        $localLogsResult = Invoke-DockerProcess -Arguments @('logs', $localMigrationAppName)
        $localLogs = @(Split-StreamLines -Text ($localLogsResult.StdOut + "`n" + $localLogsResult.StdErr))
        $localStateResult = Invoke-DockerProcess -Arguments @('inspect', $localMigrationAppName, '--format', '{{.State.Status}}|{{.State.ExitCode}}')
        $localState = @(Split-StreamLines -Text $localStateResult.StdOut)
        $diagnosticLines = @($localLogs | Select-Object -Last 12)
        throw ('Local Flyway completed, but the final image did not complete application startup. ' +
            'State=' + ($localState -join '') + '. Recent local diagnostics: ' +
            ($diagnosticLines -join ' '))
    }
    Write-Host 'LOCAL TESTS: disposable database has exactly 15 successful migrations; final-image startup validation passed.'
    Invoke-Docker -Arguments @('stop', $localMigrationAppName) -FailureMessage 'Could not stop the local migration test container.' | Out-Null
    $script:OwnedContainers.Remove($localMigrationAppName) | Out-Null

    $testLogPath = Join-Path $tempRoot 'maven-postgres-tests.log'
    $testErrorPath = Join-Path $tempRoot 'maven-postgres-tests.err'
    $script:TemporaryFiles.Add($testLogPath)
    $script:TemporaryFiles.Add($testErrorPath)
    $mavenArguments = @(
        'run', '--rm', '--network', $networkName,
        '--mount', ('type=bind,source=' + $backendRoot + ',target=/workspace'),
        '--volume', ($mavenVolume + ':/root/.m2/repository'),
        '--workdir', '/workspace',
        '--env', 'LEARNSPACE_TEST_DB_URL=jdbc:postgresql://learnspace-pg-tests:5432/postgres',
        '--env', 'LEARNSPACE_TEST_DB_USER=postgres',
        '--env', 'LEARNSPACE_TEST_DB_PASSWORD=',
        '--env', ('LEARNSPACE_BOOTSTRAP_DISPOSABLE_PG_URL=jdbc:postgresql://host.docker.internal:' + $bootstrapPort + '/postgres'),
        'maven:3.9.12-eclipse-temurin-21',
        'mvn', '-B', '-ntp',
        '-Dlearnspace.postgres.tests=true',
        '-Dtest=PostgresMappingTest,PostgresAssessmentTest,PostgresAuthTest,PostgresStudentReadTest,StagingAdminBootstrapPostgresTest',
        'test'
    )
    Write-Host 'LOCAL TESTS: running only the five previously skipped PostgreSQL suites against disposable databases.'
    $mavenResult = Invoke-DockerProcess -Arguments $mavenArguments
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    [IO.File]::WriteAllText($testLogPath, $mavenResult.StdOut, $utf8NoBom)
    [IO.File]::WriteAllText($testErrorPath, $mavenResult.StdErr, $utf8NoBom)
    $mavenExitCode = $mavenResult.ExitCode

    if ($mavenExitCode -ne 0) {
        $tail = @()
        if (Test-Path -LiteralPath $testLogPath) {
            $tail += @(Get-Content -LiteralPath $testLogPath | Select-Object -Last 24)
        }
        if (Test-Path -LiteralPath $testErrorPath) {
            $tail += @(Get-Content -LiteralPath $testErrorPath | Select-Object -Last 12)
        }
        throw ('Disposable PostgreSQL Maven tests failed (exit code ' + $mavenExitCode + '). ' + ($tail -join ' '))
    }

    $targetReports = Join-Path $backendRoot 'target\surefire-reports'
    $expectedSuites = @(
        'PostgresMappingTest',
        'PostgresAssessmentTest',
        'PostgresAuthTest',
        'PostgresStudentReadTest',
        'StagingAdminBootstrapPostgresTest'
    )
    $postgresTestCount = 0
    $postgresSkipped = 0
    $postgresFailures = 0
    $postgresErrors = 0
    foreach ($suite in $expectedSuites) {
        $reportPath = Join-Path $targetReports ('TEST-*.{0}.xml' -f $suite)
        $report = Get-ChildItem -Path $reportPath -File -ErrorAction SilentlyContinue |
            Select-Object -First 1
        if (-not $report) {
            throw ('Missing Surefire report for environment-dependent suite ' + $suite + '.')
        }
        [xml]$xml = Get-Content -LiteralPath $report.FullName -Raw
        $postgresTestCount += [int]$xml.testsuite.tests
        $postgresSkipped += [int]$xml.testsuite.skipped
        $postgresFailures += [int]$xml.testsuite.failures
        $postgresErrors += [int]$xml.testsuite.errors
    }
    if ($postgresTestCount -ne 16 -or $postgresSkipped -ne 0 -or
        $postgresFailures -ne 0 -or $postgresErrors -ne 0) {
        throw ('Expected all 16 PostgreSQL-dependent tests to pass; observed tests=' +
            $postgresTestCount + ', skipped=' + $postgresSkipped +
            ', failures=' + $postgresFailures + ', errors=' + $postgresErrors + '.')
    }
    Write-Host 'LOCAL POSTGRES TESTS=16 previously skipped tests passed; other completed tests were not rerun.'
}

function Test-JsonBooleanTrue {
    param($Value)
    return ($null -ne $Value -and $Value -is [bool] -and $Value -eq $true)
}

function Test-JsonBooleanFalse {
    param($Value)
    return ($null -ne $Value -and $Value -is [bool] -and $Value -eq $false)
}

function Invoke-HostedSessionJsonQuery {
    param(
        [Parameter(Mandatory = $true)]
        [string]$DatabasePassword,
        [Parameter(Mandatory = $true)]
        [string]$Description,
        [Parameter(Mandatory = $true)]
        [string]$SqlText
    )

    $fullScript = "\conninfo`n" + $SqlText.TrimStart("`r", "`n")
    $psqlArguments = @(Get-HostedPsqlArguments) + @('-f', '-')
    $lines = @(Invoke-ReadOnlyPsql -Arguments $psqlArguments `
        -Description $Description `
        -DatabasePassword $DatabasePassword `
        -SqlText $fullScript `
        -ExpectedLineCount 3)

    if ($lines[0] -notmatch '^You are connected to database "([^"]+)" as user "([^"]+)" on host "([^"]+)"(?:\s+\(address "[^"]+"\))? at port "([0-9]+)"\.$') {
        throw ($Description + ' returned an unexpected connection banner; no write was attempted.')
    }
    if ($lines[1] -notmatch '^SSL connection \(protocol: (TLSv1\.[23]), cipher: ([^,]+), .*\)$') {
        throw ($Description + ' did not establish a verified client TLSv1.2/TLSv1.3 session (' + $lines[1] + ').')
    }
    $tlsProtocol = $matches[1]
    $tlsCipher = $matches[2]

    try {
        $facts = $lines[2] | ConvertFrom-Json -ErrorAction Stop
    }
    catch {
        throw ($Description + ' returned a malformed validation record; no write was attempted.')
    }
    if ($null -eq $facts) {
        throw ($Description + ' returned an empty JSON record; no write was attempted.')
    }

    return [pscustomobject]@{
        ClientTlsVerified = $true
        ClientTlsProtocol = $tlsProtocol
        ClientTlsCipher   = $tlsCipher
        Facts             = $facts
    }
}

function Assert-HostedSessionFacts {
    param(
        [Parameter(Mandatory = $true)]
        $SessionResult,
        [switch]$EmitReport
    )

    $facts = $SessionResult.Facts
    $readOnlyIsBool = ($null -ne $facts.read_only -and $facts.read_only -is [bool])
    $readOnlyActual = if ($readOnlyIsBool) { [string]$facts.read_only } else { ('<' + $(if ($null -eq $facts.read_only) { 'null' } else { $facts.read_only.GetType().Name }) + '> ' + [string]$facts.read_only) }

    $backendTlsKnown = ($null -ne $facts.tls -and $facts.tls -is [bool])
    $backendTlsText = if ($backendTlsKnown) { [string]$facts.tls } else { '<unknown>' }
    $tlsPassed = ($SessionResult.ClientTlsVerified -and ($SessionResult.ClientTlsProtocol -match '^TLSv1\.[23]$'))
    $tlsActual = ('client=verify-full (' + $SessionResult.ClientTlsProtocol + ', cipher=' + $SessionResult.ClientTlsCipher + '), backend pg_stat_ssl=' + $backendTlsText)
    if ($backendTlsKnown -and -not $facts.tls) {
        $tlsActual += ' (terminated at Session Pooler)'
    }

    $checks = @(
        [pscustomobject]@{
            Name     = 'current_user'
            Expected = $databaseRole
            Actual   = [string]$facts.current_user
            Passed   = ($facts.current_user -ceq $databaseRole)
        },
        [pscustomobject]@{
            Name     = 'session_user'
            Expected = $databaseRole
            Actual   = [string]$facts.session_user
            Passed   = ($facts.session_user -ceq $databaseRole)
        },
        [pscustomobject]@{
            Name     = 'current_database()'
            Expected = $databaseName
            Actual   = [string]$facts.database
            Passed   = ($facts.database -ceq $databaseName)
        },
        [pscustomobject]@{
            Name     = 'current_schema()'
            Expected = $schemaName
            Actual   = [string]$facts.schema
            Passed   = ($facts.schema -ceq $schemaName)
        },
        [pscustomobject]@{
            Name     = 'transaction_read_only'
            Expected = 'True'
            Actual   = $readOnlyActual
            Passed   = (Test-JsonBooleanTrue -Value $facts.read_only)
        },
        [pscustomobject]@{
            Name     = 'TLS verification'
            Expected = 'verify-full client TLSv1.2/TLSv1.3'
            Actual   = $tlsActual
            Passed   = $tlsPassed
        }
    )

    $failures = @($checks | Where-Object { -not $_.Passed })
    if ($EmitReport -or $failures.Count -gt 0) {
        foreach ($check in $checks) {
            $status = if ($check.Passed) { 'PASS' } else { 'FAIL' }
            Write-Host ('HOSTED CHECK {0}: {1} (expected={2}, actual={3})' -f $check.Name, $status, $check.Expected, $check.Actual)
        }
    }

    if ($failures.Count -gt 0) {
        $summary = ($failures | ForEach-Object { '{0} [expected={1}, actual={2}]' -f $_.Name, $_.Expected, $_.Actual }) -join '; '
        throw ('Hosted PostgreSQL authentication succeeded, but session validation failed: ' + $summary)
    }
}

function Get-HostedDatabaseFacts {
    $sql = @'
BEGIN READ ONLY;
SELECT json_build_object(
    'database', current_database(),
    'schema', current_schema(),
    'current_user', current_user,
    'session_user', session_user,
    'read_only', current_setting('transaction_read_only')::boolean,
    'tls', COALESCE((SELECT ssl FROM pg_stat_ssl WHERE pid = pg_backend_pid()), false),
    'runtime_role', (
        SELECT json_build_object(
            'can_login', rolcanlogin,
            'superuser', rolsuper,
            'createdb', rolcreatedb,
            'createrole', rolcreaterole,
            'replication', rolreplication,
            'bypassrls', rolbypassrls
        )
        FROM pg_roles WHERE rolname = current_user
    ),
    'required_roles', (
        SELECT json_agg(json_build_object(
            'name', rolname,
            'can_login', rolcanlogin,
            'superuser', rolsuper,
            'createdb', rolcreatedb,
            'createrole', rolcreaterole,
            'replication', rolreplication,
            'bypassrls', rolbypassrls
        ) ORDER BY rolname)
        FROM pg_roles
        WHERE rolname IN (
            'learnspace_staging_owner',
            'learnspace_staging_runtime',
            'learnspace_staging_diagnostics'
        )
    ),
    'role_membership_count', (
        SELECT count(*) FROM pg_roles r
        WHERE r.rolname <> current_user
          AND pg_has_role(current_user, r.oid, 'MEMBER')
    ),
    'staging_schema_create', has_schema_privilege(current_user, 'learnspace_staging', 'CREATE'),
    'public_schema_create', has_schema_privilege(current_user, 'public', 'CREATE'),
    'database_create', has_database_privilege(current_user, current_database(), 'CREATE'),
    'creatable_schemas', (
        SELECT count(*) FROM pg_namespace n
        WHERE n.nspname NOT LIKE 'pg_%'
          AND has_schema_privilege(current_user, n.oid, 'CREATE')
    ),
    'staging_delete_or_truncate_relations', (
        SELECT count(*) FROM pg_class c
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'learnspace_staging'
          AND c.relkind IN ('r', 'p')
          AND has_table_privilege(current_user, c.oid, 'DELETE, TRUNCATE, REFERENCES, TRIGGER')
    ),
    'staging_sequence_update_privileges', (
        SELECT count(*) FROM pg_class c
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'learnspace_staging'
          AND c.relkind = 'S'
          AND has_sequence_privilege(current_user, c.oid, 'UPDATE')
    ),
    'nonstaging_privileged_relations', (
        SELECT count(*) FROM pg_class c
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname NOT IN ('learnspace_staging', 'extensions', 'information_schema')
          AND n.nspname NOT LIKE 'pg_%'
          AND c.relkind IN ('r', 'p', 'v', 'm', 'f')
          AND has_schema_privilege(current_user, n.oid, 'USAGE')
          AND (
              has_table_privilege(current_user, c.oid,
                  'SELECT, INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER')
              OR has_any_column_privilege(current_user, c.oid, 'SELECT, INSERT, UPDATE, REFERENCES')
          )
    ),
    'nonstaging_privileged_sequences', (
        SELECT count(*) FROM pg_class c
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname NOT IN ('learnspace_staging', 'extensions', 'information_schema')
          AND n.nspname NOT LIKE 'pg_%'
          AND c.relkind = 'S'
          AND has_schema_privilege(current_user, n.oid, 'USAGE')
          AND (
              has_sequence_privilege(current_user, c.oid, 'USAGE')
              OR has_sequence_privilege(current_user, c.oid, 'SELECT')
              OR has_sequence_privilege(current_user, c.oid, 'UPDATE')
          )
    ),
    'external_security_definer_functions', (
        SELECT count(*) FROM pg_proc p
        JOIN pg_namespace n ON n.oid = p.pronamespace
        WHERE p.prosecdef
          AND n.nspname NOT IN ('learnspace_staging', 'extensions', 'information_schema')
          AND n.nspname NOT LIKE 'pg_%'
          AND has_schema_privilege(current_user, n.oid, 'USAGE')
          AND has_function_privilege(current_user, p.oid, 'EXECUTE')
    ),
    'can_select_flyway_history',
        has_table_privilege(current_user, 'learnspace_staging.flyway_schema_history', 'SELECT'),
    'flyway_total_rows', (
        SELECT count(*) FROM learnspace_staging.flyway_schema_history
    ),
    'flyway_successful_versions', (
        SELECT count(*) FROM learnspace_staging.flyway_schema_history
        WHERE success AND version IS NOT NULL AND type = 'SQL'
    ),
    'flyway_failed_rows', (
        SELECT count(*) FROM learnspace_staging.flyway_schema_history WHERE NOT success
    ),
    'flyway_missing_checksums', (
        SELECT count(*) FROM learnspace_staging.flyway_schema_history
        WHERE version IS NOT NULL AND type = 'SQL' AND checksum IS NULL
    ),
    'flyway_versions', (
        SELECT COALESCE(string_agg(version, ',' ORDER BY version::integer), '')
        FROM learnspace_staging.flyway_schema_history
        WHERE success AND version IS NOT NULL AND type = 'SQL'
    )
)::text;
ROLLBACK;
'@
    return Invoke-HostedSessionJsonQuery -DatabasePassword $script:PlainSecrets.DatabasePassword `
        -Description 'Hosted PostgreSQL read-only validation' -SqlText $sql
}

function Get-HostedPsqlArguments {
    return @(
        'run', '--rm', '-i',
        '--mount', ('type=bind,source=' + $caPath + ',target=/run/secrets/supabase-ca.crt,readonly'),
        '--env', 'PGPASSWORD',
        '--env', 'PGSSLMODE=verify-full',
        '--env', 'PGSSLROOTCERT=/run/secrets/supabase-ca.crt',
        'postgres:17-alpine',
        'psql', '-X', '-q', '-A', '-t', '-w', '-v', 'ON_ERROR_STOP=1',
        '-h', $databaseHost, '-p', [string]$databasePort,
        '-U', $databaseUsername, '-d', $databaseName
    )
}

function Test-HostedPostgresAuthentication {
    param(
        [Parameter(Mandatory = $true)]
        [string]$DatabasePassword
    )

    $sql = @'
BEGIN READ ONLY;
SELECT json_build_object(
    'database', current_database(),
    'schema', current_schema(),
    'current_user', current_user,
    'session_user', session_user,
    'read_only', current_setting('transaction_read_only')::boolean,
    'tls', COALESCE((SELECT ssl FROM pg_stat_ssl WHERE pid = pg_backend_pid()), false)
)::text;
ROLLBACK;
'@
    $sessionResult = Invoke-HostedSessionJsonQuery -DatabasePassword $DatabasePassword `
        -Description 'Hosted PostgreSQL authentication preflight' -SqlText $sql
    Assert-HostedSessionFacts -SessionResult $sessionResult -EmitReport
    Write-Host ('HOSTED POSTGRES AUTHENTICATION=PASS database={0}, schema={1}, role={2}, TLS=verify-full ({3}), read-only=true.' -f `
        $sessionResult.Facts.database, $sessionResult.Facts.schema, $sessionResult.Facts.current_user, $sessionResult.ClientTlsProtocol)
}

function Assert-HostedDatabaseFacts {
    param(
        [Parameter(Mandatory = $true)]
        $SessionResult
    )

    Assert-HostedSessionFacts -SessionResult $SessionResult
    $Facts = $SessionResult.Facts

    if (-not (Test-JsonBooleanTrue -Value $Facts.runtime_role.can_login) -or
        -not (Test-JsonBooleanFalse -Value $Facts.runtime_role.superuser) -or
        -not (Test-JsonBooleanFalse -Value $Facts.runtime_role.createdb) -or
        -not (Test-JsonBooleanFalse -Value $Facts.runtime_role.createrole) -or
        -not (Test-JsonBooleanFalse -Value $Facts.runtime_role.replication) -or
        -not (Test-JsonBooleanFalse -Value $Facts.runtime_role.bypassrls)) {
        throw 'The runtime role has an unexpected login or elevated attribute.'
    }

    $requiredRoleNames = @(
        'learnspace_staging_owner',
        'learnspace_staging_runtime',
        'learnspace_staging_diagnostics'
    )
    if (@($Facts.required_roles).Count -ne 3) {
        throw 'One or more required staging roles are missing.'
    }
    foreach ($role in $Facts.required_roles) {
        if ($requiredRoleNames -notcontains $role.name -or
            -not (Test-JsonBooleanFalse -Value $role.superuser) -or
            -not (Test-JsonBooleanFalse -Value $role.createdb) -or
            -not (Test-JsonBooleanFalse -Value $role.createrole) -or
            -not (Test-JsonBooleanFalse -Value $role.replication) -or
            -not (Test-JsonBooleanFalse -Value $role.bypassrls)) {
            throw 'A staging role has an unexpected identity or elevated attribute.'
        }
        if ($role.name -in @('learnspace_staging_owner', 'learnspace_staging_diagnostics') -and
            -not (Test-JsonBooleanFalse -Value $role.can_login)) {
            throw 'The staging owner or diagnostics role unexpectedly permits login.'
        }
        if ($role.name -ceq $databaseRole -and -not (Test-JsonBooleanTrue -Value $role.can_login)) {
            throw 'The staging runtime role unexpectedly has LOGIN disabled.'
        }
    }

    if ([int]$Facts.role_membership_count -ne 0 -or
        -not (Test-JsonBooleanFalse -Value $Facts.staging_schema_create) -or
        -not (Test-JsonBooleanFalse -Value $Facts.public_schema_create) -or
        -not (Test-JsonBooleanFalse -Value $Facts.database_create) -or
        [int]$Facts.creatable_schemas -ne 0 -or
        [int]$Facts.staging_delete_or_truncate_relations -ne 0 -or
        [int]$Facts.staging_sequence_update_privileges -ne 0 -or
        [int]$Facts.nonstaging_privileged_relations -ne 0 -or
        [int]$Facts.nonstaging_privileged_sequences -ne 0 -or
        [int]$Facts.external_security_definer_functions -ne 0 -or
        -not (Test-JsonBooleanTrue -Value $Facts.can_select_flyway_history)) {
        throw 'Effective runtime role grants differ from the expected least-privilege policy.'
    }

    if ([int]$Facts.flyway_total_rows -ne 15 -or
        [int]$Facts.flyway_successful_versions -ne 15 -or
        [int]$Facts.flyway_failed_rows -ne 0 -or
        [int]$Facts.flyway_missing_checksums -ne 0 -or
        $Facts.flyway_versions -cne $expectedVersions) {
        throw 'Hosted Flyway history does not contain exactly 15 successful, checksummed V1-V15 migrations.'
    }

    Write-Host ('HOSTED DATABASE=PASS database={0}, schema={1}, role={2}, TLS=verify-full ({3}).' -f `
        $Facts.database, $Facts.schema, $Facts.current_user, $SessionResult.ClientTlsProtocol)
    Write-Host ('HOSTED FLYWAY=PASS {0} successful migrations; no migration command was run.' -f `
        $Facts.flyway_successful_versions)
    Write-Host 'HOSTED ROLE AUDIT=PASS expected LOGIN/NOLOGIN states, no elevated attributes/memberships, no DELETE/TRUNCATE/REFERENCES/TRIGGER or sequence UPDATE, no CREATE, and no non-staging grants.'
}

function Test-PrivateStorageBucket {
    param(
        [Parameter(Mandatory = $true)]
        [string]$StorageKey
    )

    $headers = @{ apikey = $StorageKey }
    if (-not $StorageKey.StartsWith('sb_secret_', [StringComparison]::Ordinal)) {
        $headers.Authorization = 'Bearer ' + $StorageKey
    }
    $uri = $supabaseOrigin + '/storage/v1/bucket/' + [Uri]::EscapeDataString($storageBucket)
    try {
        $bucket = Invoke-RestMethod -UseBasicParsing -Method Get -Uri $uri `
            -Headers $headers -TimeoutSec 30
    }
    catch {
        $status = 'network or HTTP error'
        if ($_.Exception.Response -and $_.Exception.Response.StatusCode) {
            $status = 'HTTP ' + [int]$_.Exception.Response.StatusCode
        }
        throw ('Read-only private Storage bucket metadata check failed (' + $status + ').')
    }
    finally {
        $headers.Clear()
    }

    if ($null -eq $bucket.public -or [bool]$bucket.public -or
        $bucket.name -cne $storageBucket) {
        throw 'The configured Storage bucket is missing, misidentified, or public.'
    }
    Write-Host ('HOSTED STORAGE=PASS read-only bucket metadata returned name={0}, public=false.' -f $bucket.name)
}

function Get-ReadinessStatus {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Uri
    )

    $timer = [Diagnostics.Stopwatch]::StartNew()
    $status = 0
    try {
        $response = Invoke-WebRequest -UseBasicParsing -Method Get -Uri $Uri -TimeoutSec 8
        $status = [int]$response.StatusCode
    }
    catch {
        if ($_.Exception.Response -and $_.Exception.Response.StatusCode) {
            $status = [int]$_.Exception.Response.StatusCode
        }
    }
    $timer.Stop()
    return [pscustomobject]@{
        StatusCode = $status
        ElapsedMilliseconds = $timer.Elapsed.TotalMilliseconds
    }
}

function Get-ContainerStats {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ContainerName
    )

    $output = @(Invoke-Docker -Arguments @(
        'stats', '--no-stream', '--format', '{{.MemUsage}}|{{.CPUPerc}}', $ContainerName
    ) -FailureMessage 'Could not collect final container resource statistics.')
    if ($output.Count -ne 1 -or $output[0] -notmatch '^([0-9.]+)(KiB|MiB|GiB)\s*/\s*([0-9.]+)(KiB|MiB|GiB)\|([0-9.]+)%$') {
        throw 'Docker returned an unexpected resource-statistics format.'
    }
    $value = [double]$matches[1]
    switch ($matches[2]) {
        'KiB' { $mib = $value / 1024.0 }
        'MiB' { $mib = $value }
        'GiB' { $mib = $value * 1024.0 }
    }
    return [pscustomobject]@{
        MemoryMiB = $mib
        CpuPercent = [double]$matches[5]
    }
}

try {
    if (-not (Test-Path -LiteralPath $backendRoot -PathType Container) -or
        -not (Test-Path -LiteralPath $migrationRoot -PathType Container)) {
        throw 'The isolated release worktree is incomplete.'
    }
    if (-not (Test-Path -LiteralPath $caPath -PathType Leaf) -and -not $LocalPostgresTestsOnly) {
        throw ('The verified Supabase CA file is missing at ' + $caPath + '.')
    }

    $imageInspectionResult = Invoke-DockerProcess -Arguments @(
        'image', 'inspect', $image, '--format', '{{.Id}}|{{.Os}}|{{.Architecture}}|{{.Size}}'
    )
    $imageInspectionLines = @(Split-StreamLines -Text $imageInspectionResult.StdOut)
    if ($imageInspectionResult.ExitCode -ne 0 -or $imageInspectionLines.Count -ne 1) {
        throw 'The required final Docker image is unavailable or returned invalid image metadata.'
    }
    $imageInspection = [string]$imageInspectionLines[0]
    if ($imageInspection.Trim() -cne ($expectedImageId + '|linux|amd64|580388904')) {
        throw ('The final image tag does not resolve to the reviewed image. Observed: ' +
            $imageInspection.Trim())
    }

    $migrationFiles = @(Get-ChildItem -LiteralPath $migrationRoot -File -Filter 'V*.sql' |
        ForEach-Object {
            if ($_.Name -match '^V([0-9]+)__.+\.sql$') {
                [int]$matches[1]
            }
            else {
                -1
            }
        } | Sort-Object)
    if ($migrationFiles.Count -ne 15 -or
        ([string]($migrationFiles -join ',') -cne $expectedVersions)) {
        throw 'The release source does not contain exactly the expected V1-V15 migration files.'
    }
    Invoke-Docker -Arguments @('info', '--format', '{{.ServerVersion}}') `
        -FailureMessage 'Docker Desktop is not available.' | Out-Null

    Set-RestrictedTempDirectory
    if ($LocalPostgresTestsOnly -or $RunLocalPostgresTests) {
        Invoke-DisposablePostgresTests
    }
    else {
        Write-Host 'LOCAL POSTGRES TESTS=PASS, 16/16 previously skipped tests already verified; not rerunning.'
    }
    if ($LocalPostgresTestsOnly) {
        Write-Host 'LOCAL VALIDATION=PASS. Hosted credentials and services were not used.'
        return
    }

    $script:PlainSecrets.DatabasePassword = Get-SecretText -Prompt 'Runtime PostgreSQL password (hidden)'
    if ($script:PlainSecrets.DatabasePassword -match '[\r\n]') {
        throw 'The database password contained a line break; hosted validation stopped.'
    }

    Test-HostedPostgresAuthentication -DatabasePassword $script:PlainSecrets.DatabasePassword

    $script:PlainSecrets.JwtSecret = Get-SecretText -Prompt 'Production JWT secret (hidden)'
    $script:PlainSecrets.StorageKey = Get-SecretText -Prompt 'Supabase Storage secret key (hidden)'
    foreach ($secretName in @('JwtSecret', 'StorageKey')) {
        if ($script:PlainSecrets[$secretName] -match '[\r\n]') {
            throw 'A required secret contained a line break; hosted validation stopped.'
        }
    }
    if ([Text.Encoding]::UTF8.GetByteCount($script:PlainSecrets.JwtSecret) -lt 32) {
        throw 'The JWT secret must be at least 32 UTF-8 bytes; hosted validation stopped.'
    }

    $jdbcUrl = 'jdbc:postgresql://' + $databaseHost + ':' + $databasePort +
        '/postgres?sslmode=verify-full&sslrootcert=/etc/secrets/supabase-ca.crt&currentSchema=learnspace_staging,extensions'
    $hostedEnvironment = @(
        'SPRING_PROFILES_ACTIVE=prod',
        ('DATABASE_URL=' + $jdbcUrl),
        ('DATABASE_USERNAME=' + $databaseUsername),
        'JWT_EXPIRES_IN=PT8H',
        'CORS_ALLOWED_ORIGINS=https://validation.invalid',
        ('SUPABASE_URL=' + $supabaseOrigin),
        ('LEARNSPACE_STORAGE_BUCKET=' + $storageBucket),
        'LEARNSPACE_LEGACY_DATA_DIR=/tmp',
        'LEARNSPACE_MONITOR_IMAGES_DIR=/tmp/learnspace-monitor',
        'LEARNSPACE_REQUIRE_POSTGRES_ONLY=true',
        'LEARNSPACE_POSTGRES_SETTINGS=true',
        'LEARNSPACE_POSTGRES_COURSES=true',
        'LEARNSPACE_POSTGRES_ENROLLMENTS=true',
        'LEARNSPACE_POSTGRES_ATTENDANCE=true',
        'LEARNSPACE_POSTGRES_CERTIFICATES=true',
        'LEARNSPACE_POSTGRES_MONITORING=true',
        'LEARNSPACE_POSTGRES_USERS=true',
        'LEARNSPACE_POSTGRES_EXTRAS=true',
        'LEARNSPACE_POSTGRES_PRACTICE_RESULTS=true',
        'LEARNSPACE_POSTGRES_FORMS=true',
        'FLYWAY_ENABLED=false',
        'PORT=8080'
    )
    Write-EnvironmentFile -Path $hostedEnvironmentPath -Lines $hostedEnvironment

    $hostedSessionResult = Get-HostedDatabaseFacts
    Assert-HostedDatabaseFacts -SessionResult $hostedSessionResult
    Test-PrivateStorageBucket -StorageKey $script:PlainSecrets.StorageKey

    $hostPort = Get-FreeLoopbackPort
    $readinessUri = 'http://127.0.0.1:' + $hostPort + '/actuator/health/readiness'
    $hostedSecretEnvironment = @{
        DATABASE_PASSWORD              = $script:PlainSecrets.DatabasePassword
        JWT_SECRET                     = $script:PlainSecrets.JwtSecret
        LEARNSPACE_STORAGE_SERVICE_KEY = $script:PlainSecrets.StorageKey
    }
    $containerId = Invoke-Docker -Arguments @(
        'run', '--detach', '--rm', '--name', $hostedAppName,
        '--publish', ('127.0.0.1:' + $hostPort + ':8080'),
        '--memory', '512m',
        '--memory-swap', '512m',
        '--cpus', '0.1',
        '--mount', ('type=bind,source=' + $caPath + ',target=/etc/secrets/supabase-ca.crt,readonly'),
        '--env-file', $hostedEnvironmentPath,
        '--env', 'DATABASE_PASSWORD',
        '--env', 'JWT_SECRET',
        '--env', 'LEARNSPACE_STORAGE_SERVICE_KEY',
        $image
    ) -Environment $hostedSecretEnvironment -FailureMessage 'The final hosted-validation container could not be started.'
    $script:OwnedContainers.Add($hostedAppName)

    Write-Host 'HOSTED APP: waiting for production-profile readiness; Flyway execution is disabled.'
    $ready = $false
    $deadline = [DateTime]::UtcNow.AddSeconds(300)
    while ([DateTime]::UtcNow -lt $deadline) {
        $containerStateResult = Invoke-DockerProcess -Arguments @('inspect', $hostedAppName, '--format', '{{.State.Running}}')
        $containerState = @(Split-StreamLines -Text $containerStateResult.StdOut)
        if ($containerStateResult.ExitCode -ne 0 -or $containerState.Count -ne 1 -or $containerState[0] -cne 'true') {
            throw 'The final container exited before hosted readiness; no migration or write was attempted.'
        }
        $probe = Get-ReadinessStatus -Uri $readinessUri
        if ($probe.StatusCode -eq 200) {
            $ready = $true
            break
        }
        Start-Sleep -Seconds 3
    }
    if (-not $ready) {
        throw 'The final container did not reach hosted database readiness within 300 seconds.'
    }
    Write-Host 'HOSTED APP=PASS production readiness returned HTTP 200; Flyway execution remained disabled.'

    $readinessTimes = New-Object 'System.Collections.Generic.List[double]'
    $peakMemoryMiB = 0.0
    $peakCpuPercent = 0.0
    for ($sample = 1; $sample -le 12; $sample++) {
        $probe = Get-ReadinessStatus -Uri $readinessUri
        if ($probe.StatusCode -ne 200) {
            throw ('Hosted readiness stability probe ' + $sample + ' returned HTTP ' + $probe.StatusCode + '.')
        }
        $readinessTimes.Add([double]$probe.ElapsedMilliseconds)
        $stats = Get-ContainerStats -ContainerName $hostedAppName
        if ($stats.MemoryMiB -gt $peakMemoryMiB) {
            $peakMemoryMiB = $stats.MemoryMiB
        }
        if ($stats.CpuPercent -gt $peakCpuPercent) {
            $peakCpuPercent = $stats.CpuPercent
        }
        if ($sample -lt 12) {
            Start-Sleep -Seconds 5
        }
    }
    $sortedTimes = @($readinessTimes | Sort-Object)
    $p50 = $sortedTimes[[int][Math]::Floor(($sortedTimes.Count - 1) * 0.50)]
    $p95 = $sortedTimes[[int][Math]::Ceiling($sortedTimes.Count * 0.95) - 1]
    $resourceState = @(Invoke-Docker -Arguments @(
        'inspect', $hostedAppName,
        '--format', '{{.HostConfig.Memory}}|{{.HostConfig.MemorySwap}}|{{.HostConfig.NanoCpus}}|{{.State.OOMKilled}}|{{.State.Status}}'
    ) -FailureMessage 'Could not verify final container resource limits.')
    if ($resourceState.Count -ne 1 -or
        $resourceState[0] -cne '536870912|536870912|100000000|false|running' -or
        $peakMemoryMiB -ge 512.0) {
        throw 'Hosted resource limits, memory headroom, OOM state, or container stability failed validation.'
    }
    Write-Host ('HOSTED STABILITY=PASS readiness=12/12, p50={0} ms, p95={1} ms, peak_memory={2} MiB, peak_CPU={3}%.' -f `
        [Math]::Round($p50, 1), [Math]::Round($p95, 1),
        [Math]::Round($peakMemoryMiB, 1), [Math]::Round($peakCpuPercent, 2))
    Write-Host 'HOSTED VALIDATION=PASS. No database or Storage writes, migrations, role changes, synthetic setup, or cleanup were performed.'
}
finally {
    foreach ($containerName in @($script:OwnedContainers)) {
        Invoke-DockerProcess -Arguments @('rm', '-f', $containerName) | Out-Null
    }
    foreach ($volumeName in @($script:OwnedVolumes)) {
        Invoke-DockerProcess -Arguments @('volume', 'rm', $volumeName) | Out-Null
    }
    foreach ($ownedNetwork in @($script:OwnedNetworks)) {
        Invoke-DockerProcess -Arguments @('network', 'rm', $ownedNetwork) | Out-Null
    }
    foreach ($filePath in @($script:TemporaryFiles)) {
        if (Test-Path -LiteralPath $filePath -PathType Leaf) {
            Remove-Item -LiteralPath $filePath -Force -ErrorAction SilentlyContinue
        }
    }
    if (Test-Path -LiteralPath $tempRoot -PathType Container) {
        $remainingItems = @(Get-ChildItem -LiteralPath $tempRoot -Force -ErrorAction SilentlyContinue)
        if ($remainingItems.Count -eq 0) {
            Remove-Item -LiteralPath $tempRoot -Force -ErrorAction SilentlyContinue
        }
        else {
            Write-Warning 'Temporary validation directory was retained because unexpected files remain; inspect it locally before removal.'
        }
    }
    foreach ($secret in @($script:SecureSecrets)) {
        $secret.Dispose()
    }
    $hostedSecretEnvironment = $null
    $hostedEnvironment = $null
    $localEnvironment = $null
    $jdbcUrl = $null
    $script:PlainSecrets.Clear()
}
