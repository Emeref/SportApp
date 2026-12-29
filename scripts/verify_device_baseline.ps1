param(
    [ValidateSet("Snapshot", "Verify", "CleanCheck")]
    [string]$Mode = "CleanCheck",
    [string]$PhoneSerial = "",
    [string]$WatchSerial = "",
    [string]$BaselinePath = "$env:TEMP\sportapp-device-baseline\baseline.json",
    [switch]$AllowDirtyBaseline
)

$ErrorActionPreference = "Stop"

function Resolve-DeviceSerials {
    param([string]$PhoneArg, [string]$WatchArg)
    if ($PhoneArg -and $WatchArg) {
        return @{ Phone = $PhoneArg; Watch = $WatchArg }
    }
    $lines = & adb devices -l
    if ($LASTEXITCODE -ne 0) {
        throw "adb devices -l failed with exit code $LASTEXITCODE"
    }
    $devices = @()
    foreach ($line in $lines) {
        if ($line -match '^\s*(\S+)\s+device\s+(.*)$') {
            $serial = $Matches[1]
            $meta = $Matches[2]
            $isWatch = $meta -match '(?i)(Watch|wear|kenari|eos|selene)'
            $devices += [PSCustomObject]@{ Serial = $serial; Meta = $meta; IsWatch = $isWatch }
        }
    }
    $resolvedPhone = if ($PhoneArg) { $PhoneArg } else { ($devices | Where-Object { -not $_.IsWatch } | Select-Object -First 1).Serial }
    $resolvedWatch = if ($WatchArg) { $WatchArg } else { ($devices | Where-Object { $_.IsWatch } | Select-Object -First 1).Serial }
    if (-not $resolvedPhone) { throw "Could not find an online phone device via adb." }
    if (-not $resolvedWatch) { throw "Could not find an online Wear OS device via adb." }
    return @{ Phone = $resolvedPhone; Watch = $resolvedWatch }
}

function Copy-DeviceDb {
    param([string]$Serial, [string]$TargetPrefix)
    $remoteFiles = & adb -s $Serial shell "run-as com.example.sportapp ls databases" 2>$null
    if ($LASTEXITCODE -ne 0) {
        throw "Failed to list databases on $Serial"
    }
    foreach ($suffix in @("", "-wal", "-shm")) {
        $name = "sportapp_db$suffix"
        if ($remoteFiles -match "(?m)^$([regex]::Escape($name))\r?$") {
            $dest = "$TargetPrefix$suffix"
            cmd /c "adb -s $Serial exec-out run-as com.example.sportapp cat databases/$name > `"$dest`""
            if ($LASTEXITCODE -ne 0) {
                throw "Failed to copy $name from $Serial"
            }
        }
    }
}

$serials = Resolve-DeviceSerials -PhoneArg $PhoneSerial -WatchArg $WatchSerial
Write-Host "Phone serial: $($serials.Phone)"
Write-Host "Watch serial: $($serials.Watch)"

$tmpDir = Join-Path $env:TEMP "sportapp-device-baseline\tmp_$PID"
New-Item -ItemType Directory -Force -Path $tmpDir | Out-Null

try {
    $phoneDb = Join-Path $tmpDir "phone.db"
    $watchDb = Join-Path $tmpDir "watch.db"
    Copy-DeviceDb -Serial $serials.Phone -TargetPrefix $phoneDb
    Copy-DeviceDb -Serial $serials.Watch -TargetPrefix $watchDb

    $pyScript = @'
import json, re, sqlite3, sys

phone_db, watch_db = sys.argv[1], sys.argv[2]
test_re = re.compile(r"(?i)(^TEST_|^Tmp|_TEST$)")

def inspect(path):
    con = sqlite3.connect(path)
    try:
        defs = [
            {"id": r[0], "name": r[1], "sortOrder": r[2], "baseType": r[3], "isDefault": r[4]}
            for r in con.execute("SELECT id, name, sortOrder, baseType, isDefault FROM workout_definitions ORDER BY sortOrder ASC, id ASC")
        ]
        workout_count, max_start = con.execute("SELECT COUNT(*), COALESCE(MAX(startTime), 0) FROM workouts").fetchone()
        test_defs = [d for d in defs if test_re.search(d["name"] or "")]
        test_workouts = [
            {"id": r[0], "activityName": r[1], "startTime": r[2]}
            for r in con.execute("SELECT id, activityName, startTime FROM workouts")
            if test_re.search(r[1] or "")
        ]
        tables = {r[0] for r in con.execute("SELECT name FROM sqlite_master WHERE type='table'")}
        live_samples = con.execute("SELECT COUNT(*) FROM live_metric_samples").fetchone()[0] if "live_metric_samples" in tables else 0
        return {
            "definitions": defs,
            "definitionPairs": [[d["id"], d["name"], d["sortOrder"]] for d in defs],
            "workoutCount": workout_count,
            "maxStartTime": max_start,
            "liveMetricSamples": live_samples,
            "testDefinitions": test_defs,
            "testWorkouts": test_workouts,
        }
    finally:
        con.close()

print(json.dumps({"phone": inspect(phone_db), "watch": inspect(watch_db)}, ensure_ascii=False))
'@

    $rawJson = $pyScript | python - $phoneDb $watchDb
    if ($LASTEXITCODE -ne 0) {
        throw "Python SQLite inspection failed."
    }
    $current = $rawJson | ConvertFrom-Json

    Write-Host ""
    Write-Host "PHONE: definitions=$($current.phone.definitions.Count) (test=$($current.phone.testDefinitions.Count)), workouts=$($current.phone.workoutCount) (test=$($current.phone.testWorkouts.Count), maxStartTime=$($current.phone.maxStartTime)), live_metric_samples=$($current.phone.liveMetricSamples)"
    Write-Host "WATCH: definitions=$($current.watch.definitions.Count) (test=$($current.watch.testDefinitions.Count)), workouts=$($current.watch.workoutCount) (test=$($current.watch.testWorkouts.Count), maxStartTime=$($current.watch.maxStartTime))"

    $errors = @()
    if ($current.phone.testDefinitions.Count -gt 0) {
        $names = ($current.phone.testDefinitions | ForEach-Object { "$($_.id):$($_.name)" }) -join ", "
        $errors += "PHONE has leftover test definitions: $names"
    }
    if ($current.watch.testDefinitions.Count -gt 0) {
        $names = ($current.watch.testDefinitions | ForEach-Object { "$($_.id):$($_.name)" }) -join ", "
        $errors += "WATCH has leftover test definitions: $names"
    }
    if ($current.phone.testWorkouts.Count -gt 0) {
        $names = ($current.phone.testWorkouts | ForEach-Object { "$($_.id):$($_.activityName)" }) -join ", "
        $errors += "PHONE has leftover test workouts: $names"
    }
    if ($current.watch.testWorkouts.Count -gt 0) {
        $names = ($current.watch.testWorkouts | ForEach-Object { "$($_.id):$($_.activityName)" }) -join ", "
        $errors += "WATCH has leftover test workouts: $names"
    }
    if ($current.phone.liveMetricSamples -gt 0) {
        $errors += "PHONE has $($current.phone.liveMetricSamples) leftover live_metric_samples rows"
    }

    $phonePairsJson = ($current.phone.definitionPairs | ConvertTo-Json -Compress)
    $watchPairsJson = ($current.watch.definitionPairs | ConvertTo-Json -Compress)
    if ($phonePairsJson -ne $watchPairsJson) {
        $errors += "PHONE and WATCH workout_definitions do not match: PHONE=$phonePairsJson vs WATCH=$watchPairsJson"
    }

    if ($Mode -eq "Snapshot") {
        if ($errors.Count -gt 0 -and -not $AllowDirtyBaseline) {
            foreach ($e in $errors) { Write-Error $e -ErrorAction Continue }
            exit 1
        }
        $baselineDir = Split-Path -Parent $BaselinePath
        New-Item -ItemType Directory -Force -Path $baselineDir | Out-Null
        $rawJson | Set-Content -Path $BaselinePath -Encoding UTF8
        Write-Host "Snapshot saved to $BaselinePath"
        exit 0
    }

    if ($Mode -eq "Verify") {
        if (-not (Test-Path $BaselinePath)) {
            throw "Baseline snapshot not found at $BaselinePath. Run with -Mode Snapshot first."
        }
        $baseline = (Get-Content -Path $BaselinePath -Raw -Encoding UTF8) | ConvertFrom-Json
        foreach ($side in @("phone", "watch")) {
            $bPairs = ($baseline.$side.definitionPairs | ConvertTo-Json -Compress)
            $cPairs = ($current.$side.definitionPairs | ConvertTo-Json -Compress)
            if ($bPairs -ne $cPairs) {
                $errors += "$($side.ToUpper()) workout_definitions differ from baseline: expected=$bPairs actual=$cPairs"
            }
            if ($baseline.$side.workoutCount -ne $current.$side.workoutCount) {
                $errors += "$($side.ToUpper()) workoutCount differs from baseline: expected=$($baseline.$side.workoutCount) actual=$($current.$side.workoutCount)"
            }
            if ($baseline.$side.maxStartTime -ne $current.$side.maxStartTime) {
                $errors += "$($side.ToUpper()) maxStartTime differs from baseline: expected=$($baseline.$side.maxStartTime) actual=$($current.$side.maxStartTime)"
            }
        }
    }

    if ($errors.Count -gt 0) {
        Write-Host ""
        Write-Host "BASELINE CHECK FAILED:" -ForegroundColor Red
        foreach ($e in $errors) { Write-Host "  - $e" -ForegroundColor Red }
        exit 1
    }

    Write-Host ""
    Write-Host "BASELINE CHECK PASSED ($Mode): both devices are clean and synced." -ForegroundColor Green
    exit 0
}
finally {
    if (Test-Path $tmpDir) {
        Remove-Item -Path $tmpDir -Recurse -Force -ErrorAction SilentlyContinue
    }
}
