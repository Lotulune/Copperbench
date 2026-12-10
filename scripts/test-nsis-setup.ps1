[CmdletBinding()]
param(
    [ValidateSet('all', 'compiler-missing', 'plugin-missing', 'complete', 'malformed', 'compiler-only', 'archive-missing', 'checksum-mismatch', 'plugin-malformed')]
    [string]$Scenario = 'all',
    [switch]$ExternalGradle
)

$ErrorActionPreference = 'Stop'
if (-not $IsWindows) { throw 'NSIS setup regression requires Windows.' }
$repository = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$runRoot = Join-Path $repository ('build/nsis-setup-regression/' + [Guid]::NewGuid().ToString('N'))
# platform/setup.gradle names the JBR folders from these gradle.properties values while it is configured.
# The fixture is its own Gradle root, so it gets the repository's current values instead of a copy here.
$repositoryProperties = Get-Content -LiteralPath (Join-Path $repository 'gradle.properties') -Encoding UTF8
$fixtureProperties = foreach ($name in @('jbr.version', 'jbr.build')) {
    $line = $repositoryProperties | Where-Object { $_ -match ('^\s*' + [regex]::Escape($name) + '\s*=\s*\S') } | Select-Object -First 1
    if (-not $line) { throw "gradle.properties has no value for $name, which platform/setup.gradle requires." }
    $line.Trim()
}
$scenarios = if ($Scenario -eq 'all') { @('compiler-missing', 'plugin-missing', 'complete', 'malformed', 'compiler-only', 'archive-missing', 'checksum-mismatch', 'plugin-malformed') } else { @($Scenario) }
$results = @()
foreach ($case in $scenarios) {
    $fixture = Join-Path $runRoot $case
    New-Item -ItemType Directory -Path $fixture | Out-Null
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'tests/nsis-setup-fixture.gradle') -Destination (Join-Path $fixture 'build.gradle')
    Copy-Item -LiteralPath (Join-Path $repository 'platform/setup.gradle') -Destination (Join-Path $fixture 'setup-under-test.gradle')
    "rootProject.name = 'nsis-setup-regression'" | Set-Content -LiteralPath (Join-Path $fixture 'settings.gradle') -Encoding UTF8
    $fixtureProperties | Set-Content -LiteralPath (Join-Path $fixture 'gradle.properties') -Encoding UTF8
    $log = Join-Path $fixture 'gradle.log'
    $arguments = @('--offline', '--no-daemon', '--max-workers=1', '--project-dir', $fixture,
        ('-Pscenario=' + $case), 'verifyNsisSetup')
    if ($ExternalGradle) {
        & pwsh -NoProfile -File (Join-Path $PSScriptRoot 'run-gradle-external.ps1') @arguments *> $log
    } else {
        & (Join-Path $repository 'gradlew.bat') @arguments *> $log
    }
    $exitCode = $LASTEXITCODE
    $logText = Get-Content -LiteralPath $log -Raw -Encoding UTF8
    $expectedFailures = @{
        malformed = 'NSIS compiler is missing after extraction'
        'checksum-mismatch' = 'NSIS 3.12 archive SHA-256 mismatch'
        'plugin-malformed' = 'NSIS LockedList plugin is missing after extraction'
    }
    $passed = if ($expectedFailures.ContainsKey($case)) {
        $exitCode -ne 0 -and $logText.Contains($expectedFailures[$case])
    } else {
        $exitCode -eq 0 -and $logText.Contains("NSIS fixture passed: $case;")
    }
    if ($case -eq 'checksum-mismatch') {
        $passed = $passed -and ((Get-Content -LiteralPath (Join-Path $fixture 'build/tools/nsis/makensis.exe') -Raw) -eq 'retained-compiler')
    }
    $results += [ordered]@{ scenario = $case; passed = $passed; exitCode = $exitCode; log = $log }
    $results | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $runRoot 'results.json') -Encoding UTF8
    if (-not $passed) {
        Get-Content -LiteralPath $log -Tail 60
        throw "NSIS setup regression failed: $case. Evidence: $runRoot"
    }
    Write-Output "NSIS setup passed: $case"
}
Write-Output "NSIS setup evidence: $runRoot"
