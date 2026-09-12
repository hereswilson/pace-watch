param([ValidateSet("full", "targeted", "device", "diagnostics")][string]$Mode = "full", [string]$Test, [ValidateSet("app", "phone", "core", "backup")][string]$Module = "app", [string]$Serial)
$ErrorActionPreference = "Stop"
Push-Location $PSScriptRoot
try {
    switch ($Mode) {
        full {
            $pythonTool = if ($env:PACE_PYTHON) { $env:PACE_PYTHON } else { (Get-Command python -ErrorAction Stop).Source }
            & $pythonTool tools/check_repository.py
            if ($LASTEXITCODE -ne 0) { throw 'Repository guard failed.' }
            & $pythonTool -m unittest discover -s tools -p 'test_*.py'
            if ($LASTEXITCODE -ne 0) { throw 'Verification tool tests failed.' }
            & ./build.ps1 -Tasks verify
            & $pythonTool tools/report_tests.py
            if ($LASTEXITCODE -ne 0) { throw 'Test reporting failed.' }
        }
        targeted {
            if (-not $Test) { throw 'Provide -Test with the JVM test class or method name.' }
            $task = if ($Module -in @('core', 'backup')) { ":${Module}:test" } else { ":${Module}:testDebugUnitTest" }
            & ./build.ps1 -Tasks $task, '--tests', $Test
        }
        device {
            if (-not $Serial) { throw 'Provide -Serial for the intended watch/emulator.' }
            $env:ANDROID_SERIAL = $Serial
            & ./build.ps1 -Tasks ':app:connectedDebugAndroidTest'
        }
        diagnostics { & ./build.ps1 -Tasks ':app:testDebugUnitTest', '-Pdiagnostics', '--tests', '*PerformanceProbeTest' }
    }
} finally { Pop-Location }
