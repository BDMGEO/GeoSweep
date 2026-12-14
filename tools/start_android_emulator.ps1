$ErrorActionPreference = "Stop"

$envRoot = "$env:USERPROFILE\miniforge3\envs\geoauto-android"
$sdk = "$envRoot\Android\Sdk"
$env:JAVA_HOME = "$envRoot\Library\lib\jvm"
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk
$env:Path = "$envRoot\Library\bin;$sdk\cmdline-tools\latest\bin;$sdk\platform-tools;$sdk\emulator;$env:Path"

$emulator = "$sdk\emulator\emulator.exe"
$adb = "$sdk\platform-tools\adb.exe"
$avdName = "GeoAuto_API_35"

$connectedSerials = @(& $adb devices | Select-String '^\S+\s+device$' | ForEach-Object { ($_ -split '\s+')[0] })
if ($connectedSerials.Count -eq 0) {
    Write-Host "[1/4] Starting $avdName emulator..." -ForegroundColor Cyan
    Start-Process -FilePath $emulator -ArgumentList @(
        "-avd", $avdName,
        "-no-snapshot",
        "-no-audio",
        "-gpu", "swiftshader_indirect"
    )
    & $adb wait-for-device
    do {
        Start-Sleep -Seconds 2
        $boot = (& $adb shell getprop sys.boot_completed).Trim()
    } while ($boot -ne "1")
    $serial = (& $adb devices | Select-String '^\S+\s+device$' | ForEach-Object { ($_ -split '\s+')[0] } | Select-Object -First 1)
} else {
    $serial = $connectedSerials[0]
    Write-Host "[1/4] Using already-connected device: $serial" -ForegroundColor Green
}

Write-Host "[2/4] Building GeoSweep sideload debug APK..." -ForegroundColor Cyan
& "$PSScriptRoot\..\gradlew.bat" :app:assembleSideloadDebug
if ($LASTEXITCODE -ne 0) { throw "Gradle build failed" }

Write-Host "[3/4] Installing debug APK on $serial..." -ForegroundColor Cyan
$legacyPkg = (& $adb -s $serial shell pm list packages com.geoauto.app).Trim()
if ($legacyPkg -eq "package:com.geoauto.app") {
    Write-Host "Removing legacy com.geoauto.app package..." -ForegroundColor Yellow
    & $adb -s $serial uninstall com.geoauto.app | Out-Null
}
& $adb -s $serial install -r -d "$PSScriptRoot\..\app\build\outputs\apk\sideload\debug\app-sideload-debug.apk"
if ($LASTEXITCODE -ne 0) { throw "adb install failed" }

Write-Host "[4/4] Launching GeoSweep on $serial..." -ForegroundColor Cyan
& $adb -s $serial shell am start -S -n app.geosweep.debug/com.geoauto.app.ui.MainActivity
if ($LASTEXITCODE -ne 0) { throw "adb am start failed" }
