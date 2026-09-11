param([ValidateSet("full", "targeted", "device", "diagnostics")][string]$Mode = "full", [string]$Test, [ValidateSet("app", "phone", "core", "backup")][string]$Module = "app", [string]$Serial)
$ErrorActionPreference = "Stop"
Push-Location $PSScriptRoot
try {
    switch ($Mode) {
        full { & ./build.ps1 -Tasks verify }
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
