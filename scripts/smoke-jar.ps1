param(
    [string]$JarPath = "backend\learnloop-admin\target\learnloop-admin-1.0.0-SNAPSHOT.jar",
    [string]$PgContainer = "learnloop-postgres",
    [string]$RedisContainer = "learnloop-redis",
    [int]$PgPort = 5434,
    [string]$PgUser = "learnloop",
    [string]$PgPassword = "",
    [int]$RedisDatabase = 15,
    [int]$DevPort1 = 18084,
    [int]$DevPort2 = 18085,
    [int]$ProdFailPort = 18086,
    [int]$StartupTimeoutSeconds = 90
)

$ErrorActionPreference = "Stop"

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$resolvedJar = $JarPath
if (-not [System.IO.Path]::IsPathRooted($resolvedJar)) {
    $resolvedJar = Join-Path $repoRoot $resolvedJar
}
if (-not (Test-Path $resolvedJar)) {
    throw "Packaged JAR not found: $resolvedJar"
}
$resolvedJar = (Resolve-Path $resolvedJar).Path

$extSqlPath = Join-Path $repoRoot "sql\00_init_extensions.sql"
if (-not (Test-Path $extSqlPath)) {
    throw "Extension init SQL not found: $extSqlPath"
}

if ([string]::IsNullOrEmpty($PgPassword)) {
    if (-not [string]::IsNullOrEmpty($env:DB_PASSWORD)) {
        $PgPassword = $env:DB_PASSWORD
    } else {
        $PgPassword = "learnloop_dev_only"
    }
}

$timestamp = Get-Date -Format "yyyyMMddHHmmss"
$suffix = [Guid]::NewGuid().ToString("N").Substring(0, 4)
$dbName = "learnloop_smoke_${timestamp}_${suffix}"
$demoPwd = "DemoSmoke_" + [Guid]::NewGuid().ToString("N").Substring(0, 12) + "!"

$logDir = Join-Path ([System.IO.Path]::GetTempPath()) ("learnloop-smoke-" + $timestamp + "-" + $suffix)
New-Item -ItemType Directory -Path $logDir -Force | Out-Null

$trackedProcs = New-Object System.Collections.Generic.List[System.Diagnostics.Process]
$logFiles = New-Object System.Collections.Generic.List[string]

$envKeys = @(
    "DB_URL",
    "DB_USERNAME",
    "DB_PASSWORD",
    "REDIS_DATABASE",
    "SPRING_PROFILES_ACTIVE",
    "LEARNLOOP_DEMO_ENABLED",
    "LEARNLOOP_DEMO_PASSWORD"
)
$savedEnv = @{}
foreach ($k in $envKeys) {
    $savedEnv[$k] = [System.Environment]::GetEnvironmentVariable($k, "Process")
}

function Invoke-Psql {
    param(
        [string]$Database,
        [string]$Sql = "",
        [string]$SqlFile = "",
        [switch]$TuplesOnly
    )
    $argsList = @("exec", "-i", $PgContainer, "psql", "-U", $PgUser, "-d", $Database, "-v", "ON_ERROR_STOP=1")
    if ($TuplesOnly) {
        $argsList += @("-t", "-A")
    }
    if (-not [string]::IsNullOrEmpty($SqlFile)) {
        $content = Get-Content -Path $SqlFile -Raw -Encoding UTF8
        $output = $content | & docker @argsList
    } else {
        $output = $Sql | & docker @argsList
    }
    if ($LASTEXITCODE -ne 0) {
        throw "psql failed against database '$Database' (exit=$LASTEXITCODE)"
    }
    return ($output | Out-String).Trim()
}

function Read-SharedFileText {
    param(
        [string]$Path
    )
    if (-not (Test-Path $Path)) {
        return ""
    }
    $fs = New-Object System.IO.FileStream($Path, [System.IO.FileMode]::Open, [System.IO.FileAccess]::Read, [System.IO.FileShare]::ReadWrite)
    $sr = New-Object System.IO.StreamReader($fs, [System.Text.Encoding]::UTF8)
    try {
        return $sr.ReadToEnd()
    } finally {
        $sr.Dispose()
        $fs.Dispose()
    }
}

function Get-CombinedLogText {
    param(
        [string]$OutFile,
        [string]$ErrFile
    )
    $parts = @()
    foreach ($f in @($OutFile, $ErrFile)) {
        if (Test-Path $f) {
            try {
                $parts += Read-SharedFileText -Path $f
            } catch {
                # Ignore transient read race while process is starting
            }
        }
    }
    return ($parts -join "`n")
}

function Stop-TrackedProcess {
    param(
        [System.Diagnostics.Process]$Proc
    )
    if ($null -eq $Proc) {
        return
    }
    try {
        if (-not $Proc.HasExited) {
            $procInfo = Get-Process -Id $Proc.Id -ErrorAction SilentlyContinue
            if ($null -ne $procInfo -and $procInfo.ProcessName -eq "java") {
                Stop-Process -Id $Proc.Id -Force -ErrorAction SilentlyContinue
                [void]$Proc.WaitForExit(10000)
            }
        }
    } catch {
        # Best-effort cleanup
    } finally {
        try {
            $Proc.Close()
            $Proc.Dispose()
        } catch {
            # Already disposed
        }
    }
}

function Start-JarAndWait {
    param(
        [string]$Label,
        [int]$Port,
        [string[]]$RequiredMarkers,
        [int]$TimeoutSeconds
    )
    $outFile = Join-Path $logDir "${Label}.out.log"
    $errFile = Join-Path $logDir "${Label}.err.log"
    $logFiles.Add($outFile)
    $logFiles.Add($errFile)

    $proc = Start-Process -FilePath "java" `
        -ArgumentList @("-jar", $resolvedJar, "--server.port=$Port") `
        -PassThru `
        -NoNewWindow `
        -RedirectStandardOutput $outFile `
        -RedirectStandardError $errFile
    $null = $proc.Handle
    $trackedProcs.Add($proc)

    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    $healthOk = $false
    $markersOk = $false
    while ((Get-Date) -lt $deadline) {
        if ($proc.HasExited) {
            $logText = Get-CombinedLogText -OutFile $outFile -ErrFile $errFile
            throw "$Label exited prematurely with code $($proc.ExitCode). Tail:`n$($logText.Substring([Math]::Max(0, $logText.Length - 1500)))"
        }
        if (-not $healthOk) {
            try {
                $resp = Invoke-RestMethod -Uri "http://127.0.0.1:$Port/api/health" -TimeoutSec 2
                if ($resp.code -eq 0 -and $resp.data.status -eq "UP") {
                    $healthOk = $true
                }
            } catch {
                # Not ready yet
            }
        }
        if ($healthOk) {
            $logText = Get-CombinedLogText -OutFile $outFile -ErrFile $errFile
            $allPresent = $true
            foreach ($m in $RequiredMarkers) {
                if (-not $logText.Contains($m)) {
                    $allPresent = $false
                    break
                }
            }
            if ($allPresent) {
                $markersOk = $true
                break
            }
        }
        Start-Sleep -Milliseconds 500
    }

    if (-not $healthOk -or -not $markersOk) {
        $logText = Get-CombinedLogText -OutFile $outFile -ErrFile $errFile
        throw "$Label timed out (healthOk=$healthOk, markersOk=$markersOk). Tail:`n$($logText.Substring([Math]::Max(0, $logText.Length - 1500)))"
    }

    return @{
        Process = $proc
        OutFile = $outFile
        ErrFile = $errFile
    }
}

function Get-RowCounts {
    param(
        [string]$Database
    )
    $sql = @"
SELECT
  (SELECT COUNT(*) FROM flyway_schema_history WHERE success = true)::text || '|' ||
  (SELECT COUNT(*) FROM sys_user WHERE deleted = false)::text || '|' ||
  (SELECT COUNT(*) FROM course WHERE deleted = false)::text || '|' ||
  (SELECT COUNT(*) FROM course_member)::text || '|' ||
  (SELECT COUNT(*) FROM knowledge_point WHERE deleted = false)::text || '|' ||
  (SELECT COUNT(*) FROM course_task WHERE deleted = false)::text || '|' ||
  (SELECT COUNT(*) FROM course_task_assignment)::text || '|' ||
  (SELECT COUNT(*) FROM course_task_progress)::text || '|' ||
  (SELECT COUNT(*) FROM course_task_progress_event)::text || '|' ||
  (SELECT COUNT(*) FROM course_analytics_snapshot)::text || '|' ||
  (SELECT COUNT(*) FROM course_analytics_snapshot_detail)::text;
"@
    return Invoke-Psql -Database $Database -Sql $sql -TuplesOnly
}

$dbCreated = $false
try {
    Write-Output "SMOKE_DB: $dbName"
    Write-Output "REDIS_DB: $RedisDatabase"

    # Step A: Init isolated DB and flush Redis DB
    Invoke-Psql -Database "postgres" -Sql "CREATE DATABASE `"$dbName`";" | Out-Null
    $dbCreated = $true
    Invoke-Psql -Database $dbName -SqlFile $extSqlPath | Out-Null
    & docker exec $RedisContainer redis-cli -n $RedisDatabase FLUSHDB | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw "Redis FLUSHDB failed on DB $RedisDatabase"
    }

    # Configure shared DB/Redis env
    $env:DB_URL = "jdbc:postgresql://127.0.0.1:${PgPort}/${dbName}"
    $env:DB_USERNAME = $PgUser
    $env:DB_PASSWORD = $PgPassword
    $env:REDIS_DATABASE = "$RedisDatabase"
    $env:LEARNLOOP_DEMO_PASSWORD = $demoPwd

    # Step B: DEV1 fresh start
    $env:SPRING_PROFILES_ACTIVE = "dev"
    $env:LEARNLOOP_DEMO_ENABLED = "true"
    $dev1 = Start-JarAndWait -Label "dev1" -Port $DevPort1 `
        -RequiredMarkers @("Demo teaching data initialization completed", "[course-analytics][baseline backfill completed") `
        -TimeoutSeconds $StartupTimeoutSeconds
    $dev1Counts = Get-RowCounts -Database $dbName
    Stop-TrackedProcess -Proc $dev1.Process

    $parts1 = $dev1Counts.Split("|")
    $flywayCount = [int]$parts1[0]
    $courseCount = [int]$parts1[2]
    $snapshotCount = [int]$parts1[9]
    if ($flywayCount -le 0 -or $courseCount -lt 4 -or $snapshotCount -lt 1) {
        throw "DEV1 row-count assertion failed: $dev1Counts"
    }
    Write-Output "DEV1_COUNTS: $dev1Counts"

    # Step C: DEV2 idempotent restart
    $dev2 = Start-JarAndWait -Label "dev2" -Port $DevPort2 `
        -RequiredMarkers @("Demo teaching data initialization completed (createdRows=0).") `
        -TimeoutSeconds $StartupTimeoutSeconds
    $dev2Log = Get-CombinedLogText -OutFile $dev2.OutFile -ErrFile $dev2.ErrFile
    if (-not $dev2Log.Contains("is up to date")) {
        Stop-TrackedProcess -Proc $dev2.Process
        throw "DEV2 Flyway log did not confirm schema 'is up to date'"
    }
    Start-Sleep -Seconds 1
    $dev2Counts = Get-RowCounts -Database $dbName
    Stop-TrackedProcess -Proc $dev2.Process

    $idempotent = ($dev1Counts -eq $dev2Counts)
    Write-Output "DEV2_COUNTS: $dev2Counts"
    Write-Output "IDEMPOTENT_MATCH: $idempotent"
    if (-not $idempotent) {
        throw "DEV1 and DEV2 row counts differ! DEV1=$dev1Counts DEV2=$dev2Counts"
    }

    # Step D: Prod fail-fast guard with demo enabled
    $env:SPRING_PROFILES_ACTIVE = "prod"
    $env:LEARNLOOP_DEMO_ENABLED = "true"
    $prodOut = Join-Path $logDir "prod-fail.out.log"
    $prodErr = Join-Path $logDir "prod-fail.err.log"
    $logFiles.Add($prodOut)
    $logFiles.Add($prodErr)

    $prodProc = Start-Process -FilePath "java" `
        -ArgumentList @("-jar", $resolvedJar, "--server.port=$ProdFailPort") `
        -PassThru `
        -NoNewWindow `
        -RedirectStandardOutput $prodOut `
        -RedirectStandardError $prodErr
    $null = $prodProc.Handle
    $trackedProcs.Add($prodProc)

    $exited = $prodProc.WaitForExit(45000)
    if (-not $exited) {
        Stop-TrackedProcess -Proc $prodProc
        throw "Prod fail-fast check did not exit within 45s"
    }
    [void]$prodProc.WaitForExit()
    $prodProc.Refresh()
    $prodExitCode = $prodProc.ExitCode
    if ($null -eq $prodExitCode -or $prodExitCode -eq 0) {
        throw "Prod profile exited with unexpected code '$prodExitCode' when LEARNLOOP_DEMO_ENABLED=true"
    }
    $prodLog = Get-CombinedLogText -OutFile $prodOut -ErrFile $prodErr
    if (-not $prodLog.Contains("learnloop.demo.enabled must be false in prod")) {
        throw "Prod fail-fast log missing expected guard message"
    }
    Write-Output "PROD_FAIL_FAST: PASS (exit=$prodExitCode)"

    # Step E: Secret leak scan across all captured logs
    $secretHits = 0
    foreach ($f in $logFiles) {
        if (Test-Path $f) {
            $txt = Read-SharedFileText -Path $f
            if ($txt.Contains($demoPwd)) {
                $secretHits += 1
            }
        }
    }
    Write-Output "SECRET_SCAN: $secretHits hits"
    if ($secretHits -gt 0) {
        throw "Secret scan detected runtime demo password in $secretHits log file(s)"
    }
} finally {
    foreach ($p in $trackedProcs) {
        Stop-TrackedProcess -Proc $p
    }
    foreach ($k in $envKeys) {
        [System.Environment]::SetEnvironmentVariable($k, $savedEnv[$k], "Process")
    }
    if ($dbCreated) {
        try {
            $dropSql = "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '$dbName' AND pid <> pg_backend_pid(); DROP DATABASE IF EXISTS `"$dbName`";"
            Invoke-Psql -Database "postgres" -Sql $dropSql | Out-Null
            Write-Output "CLEANUP_DB: dropped $dbName"
        } catch {
            Write-Warning "Failed to drop temp DB ${dbName}: $_"
        }
    }
    try {
        & docker exec $RedisContainer redis-cli -n $RedisDatabase FLUSHDB | Out-Null
    } catch {
        Write-Warning "Failed to flush Redis DB ${RedisDatabase}: $_"
    }
    if (Test-Path $logDir) {
        Remove-Item -Path $logDir -Recurse -Force -ErrorAction SilentlyContinue
    }
}
