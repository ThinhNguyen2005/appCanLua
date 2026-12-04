param(
    [switch]$IncludeRelease,
    [switch]$SkipBuild,
    [int]$MaxWorkers = 2
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Continue'

$RepoRoot = Split-Path -Parent $PSScriptRoot
$Stopwatch = [System.Diagnostics.Stopwatch]::StartNew()
$StageResults = New-Object 'System.Collections.Generic.List[object]'
$ScriptFailed = $false

function Add-StageResult {
    param(
        [string]$Name,
        [bool]$Passed,
        [string]$Details
    )
    $StageResults.Add([PSCustomObject]@{
        Stage   = $Name
        Status  = if ($Passed) { 'PASS' } else { 'FAIL' }
        Details = $Details
    })
}

function Invoke-Stage1GitHygiene {
    $stageName = '1. Git Hygiene'
    Write-Host "`n=== [$stageName] ===" -ForegroundColor Cyan

    if (-not (Test-Path 'gradlew.bat')) {
        Add-StageResult -Name $stageName -Passed $false -Details 'gradlew.bat not found in repo root.'
        return $false
    }

    $trackedFiles = @(git ls-files)
    if ($LASTEXITCODE -ne 0) {
        Add-StageResult -Name $stageName -Passed $false -Details 'git ls-files failed.'
        return $false
    }
    $stagedFiles = @(git diff --cached --name-only)
    if ($LASTEXITCODE -ne 0) {
        Add-StageResult -Name $stageName -Passed $false -Details 'git diff --cached --name-only failed.'
        return $false
    }

    $candidateFiles = @($trackedFiles + $stagedFiles | Sort-Object -Unique)
    $forbiddenPatterns = @(
        '^local\.properties$',
        '^app/google-services\.json$',
        '\.(jks|keystore|p12)$',
        '(^|/)\.env(\..+)?$'
    )

    $violations = New-Object 'System.Collections.Generic.List[string]'
    foreach ($file in $candidateFiles) {
        if ([string]::IsNullOrWhiteSpace($file)) { continue }
        if ($file -match '\.env\.example$') { continue }
        foreach ($pattern in $forbiddenPatterns) {
            if ($file -match $pattern) {
                $violations.Add($file)
                break
            }
        }
    }

    if ($violations.Count -gt 0) {
        Write-Host "Forbidden tracked/staged files detected:" -ForegroundColor Red
        $violations | ForEach-Object { Write-Host "  - $_" -ForegroundColor Red }
        Add-StageResult -Name $stageName -Passed $false -Details "$($violations.Count) forbidden tracked/staged file(s)"
        return $false
    }

    Write-Host "[PASS] No sensitive/build-secret files tracked or staged." -ForegroundColor Green
    Add-StageResult -Name $stageName -Passed $true -Details 'Clean tracked and staged paths'
    return $true
}

function Invoke-Stage2SecretScan {
    $stageName = '2. Secret Scan'
    Write-Host "`n=== [$stageName] ===" -ForegroundColor Cyan

    $diffLines = New-Object 'System.Collections.Generic.List[string]'

    $hasOriginMaster = $false
    $null = git rev-parse --verify origin/master 2>$null
    if ($LASTEXITCODE -eq 0) { $hasOriginMaster = $true }

    if ($hasOriginMaster) {
        $branchDiff = @(git diff origin/master...HEAD -- . ':!scripts/ci_check.ps1')
        if ($LASTEXITCODE -eq 0) {
            foreach ($line in $branchDiff) {
                if ($line -match '^\+[^+]') { $diffLines.Add($line.Substring(1)) }
            }
        }
    }

    foreach ($extraDiff in @(@(git diff --cached -- . ':!scripts/ci_check.ps1'), @(git diff -- . ':!scripts/ci_check.ps1'))) {
        if ($LASTEXITCODE -eq 0) {
            foreach ($line in $extraDiff) {
                if ($line -match '^\+[^+]') { $diffLines.Add($line.Substring(1)) }
            }
        }
    }

    $secretRules = @(
        @{ Name = 'Google/Firebase API Key'; Pattern = 'AIza[0-9A-Za-z_-]{35}' },
        @{ Name = 'PEM Private Key'; Pattern = '-----BEGIN (RSA |EC |DSA |OPENSSH |PGP )?PRIVATE KEY-----' },
        @{ Name = 'OpenRouter API Key'; Pattern = 'sk-or-v1-[0-9a-fA-F]{32,}' },
        @{ Name = 'GitHub Classic/Scoped Token'; Pattern = 'gh[pousr]_[A-Za-z0-9_]{36,}' },
        @{ Name = 'GitHub Fine-Grained PAT'; Pattern = 'github_pat_[A-Za-z0-9_]{22,}' },
        @{ Name = 'HS256 JWT Secret'; Pattern = 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9\.[A-Za-z0-9_-]{20,}\.[A-Za-z0-9_-]{20,}' },
        @{ Name = 'Telegram Bot Token'; Pattern = '\b[0-9]{8,10}:AA[0-9A-Za-z_-]{33}\b' }
    )

    $findings = New-Object 'System.Collections.Generic.List[string]'
    foreach ($rule in $secretRules) {
        $matchCount = 0
        foreach ($line in $diffLines) {
            if ($line -match $rule.Pattern) {
                $matchCount++
            }
        }
        if ($matchCount -gt 0) {
            $findings.Add("$($rule.Name): $matchCount match(es)")
        }
    }

    $truffleCmd = Get-Command trufflehog -ErrorAction SilentlyContinue
    if ($null -ne $truffleCmd) {
        Write-Host "Running local trufflehog scan..." -ForegroundColor DarkGray
        if ($hasOriginMaster) {
            & trufflehog git file://. --since-commit origin/master --results=verified,unknown --fail
        } else {
            & trufflehog filesystem . --results=verified,unknown --fail
        }
        if ($LASTEXITCODE -ne 0) {
            $findings.Add('trufflehog reported verified/unknown secret(s)')
        }
    }

    if ($findings.Count -gt 0) {
        Write-Host "Potential secrets detected in added lines (values redacted):" -ForegroundColor Red
        $findings | ForEach-Object { Write-Host "  - $_" -ForegroundColor Red }
        Add-StageResult -Name $stageName -Passed $false -Details ($findings -join '; ')
        return $false
    }

    Write-Host "[PASS] Scanned $($diffLines.Count) added diff line(s); 0 secret patterns matched." -ForegroundColor Green
    Add-StageResult -Name $stageName -Passed $true -Details "$($diffLines.Count) added line(s) clean"
    return $true
}

function Invoke-Stage3XmlAndLocaleParity {
    $stageName = '3. XML & Locale Parity'
    Write-Host "`n=== [$stageName] ===" -ForegroundColor Cyan

    $locales = @('values', 'values-en', 'values-km', 'values-lo', 'values-zh-rCN')
    $xmlFilesToValidate = New-Object 'System.Collections.Generic.List[string]'
    $xmlFilesToValidate.Add('app\src\main\AndroidManifest.xml')
    foreach ($loc in $locales) {
        $xmlFilesToValidate.Add("app\src\main\res\$loc\strings.xml")
    }

    $parsedStringsDocs = @{}
    foreach ($xmlPath in $xmlFilesToValidate) {
        if (-not (Test-Path $xmlPath)) {
            Add-StageResult -Name $stageName -Passed $false -Details "Missing required XML file: $xmlPath"
            return $false
        }
        try {
            $doc = [xml](Get-Content -Path $xmlPath -Raw -Encoding UTF8)
            if ($xmlPath -like '*strings.xml') {
                $parsedStringsDocs[$xmlPath] = $doc
            }
        } catch {
            Write-Host "XML parse error in ${xmlPath}: $($_.Exception.Message)" -ForegroundColor Red
            Add-StageResult -Name $stageName -Passed $false -Details "Invalid XML: $xmlPath"
            return $false
        }
    }

    $basePath = 'app\src\main\res\values\strings.xml'
    $baseDoc = $parsedStringsDocs[$basePath]

    $baseStringKeys = New-Object 'System.Collections.Generic.List[string]'
    if ($null -ne $baseDoc.resources.PSObject.Properties['string']) {
        foreach ($node in @($baseDoc.resources.string)) {
            if ($node.GetAttribute('translatable') -ne 'false') {
                $baseStringKeys.Add($node.GetAttribute('name'))
            }
        }
    }

    $basePluralKeys = New-Object 'System.Collections.Generic.List[string]'
    if ($null -ne $baseDoc.resources.PSObject.Properties['plurals']) {
        foreach ($node in @($baseDoc.resources.plurals)) {
            if ($node.GetAttribute('translatable') -ne 'false') {
                $basePluralKeys.Add($node.GetAttribute('name'))
            }
        }
    }

    $missingSummary = New-Object 'System.Collections.Generic.List[string]'
    foreach ($loc in @('values-en', 'values-km', 'values-lo', 'values-zh-rCN')) {
        $locPath = "app\src\main\res\$loc\strings.xml"
        $locDoc = $parsedStringsDocs[$locPath]

        $locStrings = New-Object 'System.Collections.Generic.HashSet[string]'
        if ($null -ne $locDoc.resources.PSObject.Properties['string']) {
            foreach ($node in @($locDoc.resources.string)) {
                $null = $locStrings.Add($node.GetAttribute('name'))
            }
        }

        $locPlurals = New-Object 'System.Collections.Generic.HashSet[string]'
        if ($null -ne $locDoc.resources.PSObject.Properties['plurals']) {
            foreach ($node in @($locDoc.resources.plurals)) {
                $null = $locPlurals.Add($node.GetAttribute('name'))
            }
        }

        $missing = New-Object 'System.Collections.Generic.List[string]'
        foreach ($k in $baseStringKeys) {
            if (-not $locStrings.Contains($k)) { $missing.Add("string/$k") }
        }
        foreach ($k in $basePluralKeys) {
            if (-not $locPlurals.Contains($k)) { $missing.Add("plurals/$k") }
        }

        if ($missing.Count -gt 0) {
            Write-Host "Missing translations in $locPath ($($missing.Count)):" -ForegroundColor Red
            $missing | Select-Object -First 15 | ForEach-Object { Write-Host "  - $_" -ForegroundColor Red }
            $missingSummary.Add("${loc}: $($missing.Count)")
        }
    }

    if ($missingSummary.Count -gt 0) {
        Add-StageResult -Name $stageName -Passed $false -Details ($missingSummary -join ', ')
        return $false
    }

    Write-Host "[PASS] Validated Manifest + all 5 strings.xml files ($($baseStringKeys.Count) strings, $($basePluralKeys.Count) plurals, 0 missing)." -ForegroundColor Green
    Add-StageResult -Name $stageName -Passed $true -Details "$($baseStringKeys.Count) strings synced across 5 locales"
    return $true
}

function Invoke-Stage4GradleCi {
    $stageName = '4. Gradle CI Suite'
    Write-Host "`n=== [$stageName] ===" -ForegroundColor Cyan

    $googleServicesPath = 'app\google-services.json'
    $createdMockGoogleServices = $false

    try {
        if (-not (Test-Path $googleServicesPath)) {
            $appDir = Split-Path -Parent $googleServicesPath
            if (-not (Test-Path $appDir)) {
                $null = New-Item -ItemType Directory -Path $appDir -Force
            }
            $mockJson = '{"project_info":{"project_number":"12345","project_id":"mock-id","storage_bucket":"mock-bucket"},"client":[{"client_info":{"mobilesdk_app_id":"1:123:android:123","android_client_info":{"package_name":"com.giathinh.canlua"}},"oauth_client":[{"client_id":"1234567890-dummy.apps.googleusercontent.com","client_type":3}],"api_key":[{"current_key":"mock-key"}],"services":{}}],"configuration_version":"1"}'
            $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
            [System.IO.File]::WriteAllText((Join-Path $RepoRoot $googleServicesPath), $mockJson, $utf8NoBom)
            $createdMockGoogleServices = $true
            Write-Host "Created temporary dummy app/google-services.json for CI parity check." -ForegroundColor DarkGray
        }

        $tasks = New-Object 'System.Collections.Generic.List[string]'
        $tasks.Add('detekt')
        $tasks.Add('lintDebug')
        $tasks.Add('testDebugUnitTest')
        if (-not $SkipBuild) {
            $tasks.Add('assembleDebug')
        }
        if ($IncludeRelease) {
            $tasks.Add(':app:assembleRelease')
        }

        $gradleArgs = @($tasks.ToArray()) + @(
            '--continue',
            '--stacktrace',
            '--no-daemon',
            "--max-workers=$MaxWorkers",
            '--console=plain'
        )

        Write-Host "Executing: .\gradlew.bat $($gradleArgs -join ' ')" -ForegroundColor DarkGray
        & .\gradlew.bat @gradleArgs
        $gradleExit = $LASTEXITCODE

        $totalTests = 0
        $totalFailures = 0
        $totalErrors = 0
        $totalSkipped = 0
        $xmlReports = @(Get-ChildItem -Path 'app\build\test-results\testDebugUnitTest\TEST-*.xml' -ErrorAction SilentlyContinue)
        foreach ($report in $xmlReports) {
            $xml = [xml](Get-Content -Path $report.FullName -Raw -Encoding UTF8)
            $suite = $xml.testsuite
            $totalTests += [int]$suite.tests
            $totalFailures += [int]$suite.failures
            $totalErrors += [int]$suite.errors
            $totalSkipped += [int]$suite.skipped
        }

        $junitLine = "JUnit: $totalTests tests, $totalFailures failures, $totalErrors errors, $totalSkipped skipped"
        Write-Host $junitLine -ForegroundColor Cyan

        if ($gradleExit -ne 0 -or $totalFailures -gt 0 -or $totalErrors -gt 0 -or $totalTests -eq 0) {
            Add-StageResult -Name $stageName -Passed $false -Details "Exit=$gradleExit; $junitLine"
            return $false
        }

        if (-not $SkipBuild) {
            $debugApk = 'app\build\outputs\apk\debug\app-debug.apk'
            if (-not (Test-Path $debugApk)) {
                Add-StageResult -Name $stageName -Passed $false -Details "Missing $debugApk"
                return $false
            }
        }

        if ($IncludeRelease) {
            $releaseApk = 'app\build\outputs\apk\release\app-release.apk'
            if (-not (Test-Path $releaseApk)) {
                Add-StageResult -Name $stageName -Passed $false -Details "Missing $releaseApk"
                return $false
            }
        }

        Write-Host "[PASS] Gradle CI suite succeeded ($junitLine)." -ForegroundColor Green
        Add-StageResult -Name $stageName -Passed $true -Details $junitLine
        return $true
    } finally {
        if ($createdMockGoogleServices -and (Test-Path $googleServicesPath)) {
            Remove-Item -Path $googleServicesPath -Force -ErrorAction SilentlyContinue
        }
    }
}

Push-Location $RepoRoot
try {
    Write-Host "Running local GitHub-CI mirror verification in: $RepoRoot" -ForegroundColor White

    if (-not (Invoke-Stage1GitHygiene)) { $ScriptFailed = $true }
    if (-not (Invoke-Stage2SecretScan)) { $ScriptFailed = $true }
    if (-not (Invoke-Stage3XmlAndLocaleParity)) { $ScriptFailed = $true }
    if (-not (Invoke-Stage4GradleCi)) { $ScriptFailed = $true }

    $Stopwatch.Stop()
    Write-Host "`n==================== CI CHECK SUMMARY ====================" -ForegroundColor White
    foreach ($res in $StageResults) {
        $color = if ($res.Status -eq 'PASS') { 'Green' } else { 'Red' }
        Write-Host ("[{0}] {1} - {2}" -f $res.Status, $res.Stage, $res.Details) -ForegroundColor $color
    }
    Write-Host ("Total Duration: {0:N1}s" -f $Stopwatch.Elapsed.TotalSeconds) -ForegroundColor White

    if ($ScriptFailed) {
        Write-Host "`nReports (if generated):" -ForegroundColor Yellow
        Write-Host "  - Detekt: app\build\reports\detekt\detekt.html" -ForegroundColor Yellow
        Write-Host "  - Lint:   app\build\reports\lint-results-debug.html" -ForegroundColor Yellow
        Write-Host "  - Tests:  app\build\reports\tests\testDebugUnitTest\index.html" -ForegroundColor Yellow
        exit 1
    }

    exit 0
} finally {
    Pop-Location
}
