$ErrorActionPreference = "Stop"

$envRoot = "$env:USERPROFILE\miniforge3\envs\geoauto-android"
$sdk = "$envRoot\Android\Sdk"
$env:JAVA_HOME = "$envRoot\Library\lib\jvm"
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk
$env:Path = "$envRoot\Library\bin;$sdk\cmdline-tools\latest\bin;$sdk\platform-tools;$sdk\emulator;$env:Path"

$sdkmanager = "$sdk\cmdline-tools\latest\bin\sdkmanager.bat"
$avdmanager = "$sdk\cmdline-tools\latest\bin\avdmanager.bat"
$emulator = "$sdk\emulator\emulator.exe"
$adb = "$sdk\platform-tools\adb.exe"
$dhu = "$sdk\extras\google\auto\desktop-head-unit.exe"

$avdName = "GeoAuto_Play_API_35"
$systemImageId = "system-images;android-35;google_apis_playstore;x86_64"
$systemImageDir = "$sdk\system-images\android-35\google_apis_playstore\x86_64"

if (-not (Test-Path $systemImageDir)) {
    Write-Host "[1/6] Installing Google Play API 35 system image..." -ForegroundColor Cyan
    cmd /c "echo y | `"$sdkmanager`" --sdk_root=`"$sdk`" `"$systemImageId`""
    if ($LASTEXITCODE -ne 0) { throw "sdkmanager failed to install $systemImageId" }
} else {
    Write-Host "[1/6] Google Play API 35 system image already installed." -ForegroundColor Green
}

$avds = & $emulator -list-avds
if ($avds -notcontains $avdName) {
    Write-Host "[2/6] Creating AVD $avdName..." -ForegroundColor Cyan
    cmd /c "echo no | `"$avdmanager`" create avd -n $avdName -k `"$systemImageId`""
    if ($LASTEXITCODE -ne 0) { throw "avdmanager failed to create $avdName" }
} else {
    Write-Host "[2/6] AVD $avdName already exists." -ForegroundColor Green
}

$connectedSerials = @(& $adb devices | Select-String '^\S+\s+device$' | ForEach-Object { ($_ -split '\s+')[0] })
if ($connectedSerials.Count -eq 0) {
    Write-Host "[3/6] Starting $avdName emulator..." -ForegroundColor Cyan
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
    Write-Host "[3/6] Using already-connected device: $serial" -ForegroundColor Green
}

Write-Host "[4/6] Building and installing GeoSweep sideload debug APK on $serial..." -ForegroundColor Cyan
& "$PSScriptRoot\..\gradlew.bat" :app:assembleSideloadDebug
if ($LASTEXITCODE -ne 0) { throw "Gradle build failed" }
$legacyPkg = (& $adb -s $serial shell pm list packages com.geoauto.app).Trim()
if ($legacyPkg -eq "package:com.geoauto.app") {
    Write-Host "Removing legacy com.geoauto.app package..." -ForegroundColor Yellow
    & $adb -s $serial uninstall com.geoauto.app | Out-Null
}
& $adb -s $serial install -r -d "$PSScriptRoot\..\app\build\outputs\apk\sideload\debug\app-sideload-debug.apk"
if ($LASTEXITCODE -ne 0) { throw "adb install failed" }

$aaPackage = (& $adb -s $serial shell pm list packages com.google.android.projection.gearhead).Trim()
if (-not $aaPackage) {
    Write-Warning "Android Auto (com.google.android.projection.gearhead) was not detected on $serial."
    Write-Warning "On the emulator/phone: sign into Play Store, install/update Android Auto, enable Android Auto Developer Mode (tap Version 10x), enable Unknown sources, and tap 'Start head unit server'."
} else {
    Write-Host "[5/6] Android Auto package found ($aaPackage). Make sure 'Start head unit server' is running in Android Auto Developer settings." -ForegroundColor Yellow
}

Write-Host "[6/6] Forwarding tcp:5277 and launching Desktop Head Unit (DHU)..." -ForegroundColor Cyan
& $adb -s $serial forward tcp:5277 tcp:5277
if ($LASTEXITCODE -ne 0) { throw "adb forward tcp:5277 failed" }

Push-Location (Split-Path $dhu -Parent)
try {
    & $dhu
} finally {
    Pop-Location
}
