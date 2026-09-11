param([string[]]$Tasks = @("assembleDebug", "testDebugUnitTest"))
$ErrorActionPreference = "Stop"
# Keep the historical unqualified instrumentation command scoped to the watch.
$Tasks = @($Tasks | ForEach-Object { if ($_ -eq 'connectedDebugAndroidTest') { ':app:connectedDebugAndroidTest' } else { $_ } })
$deviceTasks = @($Tasks | Where-Object { $_ -match '(^|:)(connected.*AndroidTest|connectedCheck)$' })
if ($deviceTasks.Count -gt 0) {
    $kinds = @($deviceTasks | ForEach-Object {
        if ($_ -like ':app:*') { 'watch' } elseif ($_ -like ':phone:*') { 'phone' }
        else { throw 'Scope instrumentation explicitly to :app or :phone.' }
    } | Select-Object -Unique)
    if ($kinds.Count -ne 1) { throw 'Run watch and phone instrumentation in separate invocations.' }
    if (-not $env:ANDROID_SERIAL) { throw 'Set ANDROID_SERIAL to the intended test device.' }
    $sdkRoot = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { $env:ANDROID_SDK_ROOT }
    $adbTool = if ($sdkRoot) { Join-Path $sdkRoot 'platform-tools/adb.exe' } else { (Get-Command adb -ErrorAction Stop).Source }
    $features = & $adbTool -s $env:ANDROID_SERIAL shell pm list features
    if ($LASTEXITCODE -ne 0 -or -not ($features -match '^feature:')) { throw 'Could not verify the instrumentation target.' }
    $isWatch = [bool]($features -match '^feature:android.hardware.type.watch$')
    if (($kinds[0] -eq 'watch') -ne $isWatch) { throw "The selected device does not match the $($kinds[0]) instrumentation module." }
}
if (-not (Test-Path (Join-Path $PSScriptRoot 'gradlew.bat'))) { throw 'Gradle wrapper missing.' }
if (-not $env:JAVA_HOME -and -not (Get-Command java -ErrorAction SilentlyContinue)) { throw 'Install JDK 17 and set JAVA_HOME or add java to PATH.' }
Push-Location $PSScriptRoot
try { & ./gradlew.bat --no-daemon '-Pkotlin.compiler.execution.strategy=in-process' --console=plain @Tasks; if ($LASTEXITCODE -ne 0) { throw "Gradle failed: $LASTEXITCODE" } } finally { Pop-Location }
