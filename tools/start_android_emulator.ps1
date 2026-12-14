param(
    [ValidateSet("sideload", "play")][string]$Flavor = "sideload"
)

$ErrorActionPreference = "Stop"

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$envRoot = "$env:USERPROFILE\miniforge3\envs\geoauto-android"
$sdk = "$envRoot\Android\Sdk"
$env:JAVA_HOME = "$envRoot\Library\lib\jvm"
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk
$env:Path = "$env:JAVA_HOME\bin;$envRoot\Library\bin;$sdk\cmdline-tools\latest\bin;$sdk\platform-tools;$sdk\emulator;$env:Path"

$gradlew = Join-Path $repoRoot "gradlew.bat"
$emulator = "$sdk\emulator\emulator.exe"
$adb = "$sdk\platform-tools\adb.exe"
$avdName = "GeoAuto_API_35"
$appId = "app.geosweep.debug"
$mainActivity = "$appId/com.geoauto.app.ui.MainActivity"

foreach ($requiredPath in @($gradlew, $emulator, $adb)) {
    if (-not (Test-Path $requiredPath)) {
        throw "Required toolchain file not found: $requiredPath"
    }
}

function Invoke-AdbLines([string[]]$Arguments) {
    $previousPreference = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $raw = & $adb @Arguments 2>$null
    } finally {
        $ErrorActionPreference = $previousPreference
    }
    $lines = @()
    foreach ($item in @($raw)) {
        if ($null -eq $item) { continue }
        $trimmed = "$item".Trim()
        if ($trimmed.Length -gt 0) {
            $lines += $trimmed
        }
    }
    return $lines
}

function Get-AdbDevicesByState([string]$StateRegex) {
    $serials = @()
    foreach ($line in (Invoke-AdbLines @("devices"))) {
        if ($line -match "^(\S+)\s+$StateRegex$") {
            $serials += $Matches[1]
        }
    }
    return $serials
}

function Wait-EmulatorReady([string]$Serial, $EmulatorProcess, [int]$TimeoutSeconds = 180) {
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    $targetSerial = $Serial

    while ((Get-Date) -lt $deadline) {
        if ($null -ne $EmulatorProcess -and $EmulatorProcess.HasExited) {
            throw "Emulator process exited early with code $($EmulatorProcess.ExitCode)."
        }

        if (-not $targetSerial) {
            $ready = @(Get-AdbDevicesByState "device")
            if ($ready.Count -gt 0) {
                $targetSerial = $ready[0]
            }
        }

        if ($targetSerial) {
            $readyNow = @(Get-AdbDevicesByState "device")
            if ($readyNow -contains $targetSerial) {
                $bootProps = @(Invoke-AdbLines @("-s", $targetSerial, "shell", "getprop", "sys.boot_completed"))
                $pmPath = @(Invoke-AdbLines @("-s", $targetSerial, "shell", "pm", "path", "android"))
                if (($bootProps -contains "1") -and ($pmPath.Count -gt 0)) {
                    return $targetSerial
                }
            }
        }

        Start-Sleep -Seconds 2
    }

    throw "Timed out after $TimeoutSeconds seconds waiting for Android emulator/device to finish booting."
}

$assembleTask = if ($Flavor -eq "play") { ":app:assemblePlayDebug" } else { ":app:assembleSideloadDebug" }
$apkPath = Join-Path $repoRoot "app\build\outputs\apk\$Flavor\debug\app-$Flavor-debug.apk"

Push-Location $repoRoot
try {
    Write-Host "[1/4] Running full clean build ($assembleTask)..." -ForegroundColor Cyan
    & $gradlew :app:clean $assembleTask --no-build-cache
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed" }
    if (-not (Test-Path $apkPath)) { throw "Expected APK was not produced at $apkPath" }

    $apkInfo = Get-Item $apkPath
    Write-Host ("Built APK: {0} ({1:N0} bytes, {2})" -f $apkInfo.FullName, $apkInfo.Length, $apkInfo.LastWriteTime) -ForegroundColor Green

    $readySerials = @(Get-AdbDevicesByState "device")
    $offlineSerials = @(Get-AdbDevicesByState "offline")

    if ($readySerials.Count -gt 0) {
        $serial = $readySerials[0]
        Write-Host "[2/4] Using already-connected device: $serial" -ForegroundColor Green
        $serial = Wait-EmulatorReady -Serial $serial -EmulatorProcess $null
    } elseif ($offlineSerials.Count -gt 0) {
        $serial = $offlineSerials[0]
        Write-Host "[2/4] Waiting for booting device: $serial" -ForegroundColor Yellow
        $serial = Wait-EmulatorReady -Serial $serial -EmulatorProcess $null
    } else {
        Write-Host "[2/4] Starting $avdName emulator..." -ForegroundColor Cyan
        $emuProc = Start-Process -FilePath $emulator -ArgumentList @(
            "-avd", $avdName,
            "-no-snapshot",
            "-no-audio",
            "-gpu", "swiftshader_indirect"
        ) -PassThru
        $serial = Wait-EmulatorReady -Serial "" -EmulatorProcess $emuProc
    }

    Write-Host "[3/4] Installing fresh $Flavor debug APK on $serial..." -ForegroundColor Cyan
    $installedPackages = @(Invoke-AdbLines @("-s", $serial, "shell", "pm", "list", "packages"))
    foreach ($legacyId in @("com.geoauto.app", "com.geoauto.app.debug")) {
        if ($installedPackages -contains "package:$legacyId") {
            Write-Host "Removing legacy $legacyId package..." -ForegroundColor Yellow
            & $adb -s $serial uninstall $legacyId | Out-Null
        }
    }

    Invoke-AdbLines @("-s", $serial, "shell", "am", "force-stop", $appId) | Out-Null
    & $adb -s $serial install -r -d $apkPath
    if ($LASTEXITCODE -ne 0) { throw "adb install failed" }

    $updateLine = Invoke-AdbLines @("-s", $serial, "shell", "dumpsys", "package", $appId) | Where-Object { $_ -match "^lastUpdateTime=" } | Select-Object -First 1
    if ($updateLine) {
        Write-Host ("Installed {0} ({1})" -f $appId, $updateLine) -ForegroundColor Green
    }

    Write-Host "[4/4] Launching GeoSweep on $serial..." -ForegroundColor Cyan
    & $adb -s $serial shell am start -W -S -n $mainActivity
    if ($LASTEXITCODE -ne 0) { throw "adb am start failed" }
} finally {
    Pop-Location
}
