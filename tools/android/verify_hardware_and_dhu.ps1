<#
.SYNOPSIS
    GeoSweep Phase 2 Hardware & Android Auto DHU Verification Runner (TR-001, TR-004, TR-010, TR-014, TR-017, TR-021, TR-025).
.DESCRIPTION
    Probes upstream OGC/IEM/EDR endpoints, validates 16 KB ELF alignment, tests
    deep links and 2.0x font scale, captures memory/frame metrics for 6-hour radar playback
    and offline cutover, tests Android 16 RESTRICT_LOCAL_NETWORK, and launches Desktop Head Unit
    (DHU) forwarding for live Android Auto validation. Emits a timestamped Markdown evidence
    report under verification-reports/.
#>
param(
    [string]$Serial = "",
    [ValidateSet("play", "sideload")][string]$Flavor = "sideload",
    [string]$PackageId = "app.geosweep",
    [switch]$Run16KbCheck,
    [switch]$CheckDeepLinks,
    [switch]$CheckFontScale2x,
    [switch]$RunOfflineAndThermalSoak,
    [switch]$CheckLocalNetworkRestriction,
    [switch]$SkipEndpointProbes,
    [switch]$RunDhu,
    [int]$RadarSoakSeconds = 600
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:USERPROFILE\miniforge3\envs\geoauto-android\Android\Sdk" }
$adb = Join-Path $sdk "platform-tools\adb.exe"
$dhu = Join-Path $sdk "extras\google\auto\desktop-head-unit.exe"

if (-not (Test-Path $adb)) {
    throw "adb.exe not found at $adb. Set ANDROID_HOME or install Miniforge geoauto-android SDK."
}

. (Join-Path $PSScriptRoot "android_helpers.ps1")

$stamp = Get-Date -Format "yyyy-MM-dd_HHmmss"
$outDir = Join-Path $repoRoot "verification-reports\$stamp"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$report = Join-Path $outDir "VERIFICATION_EVIDENCE.md"

function Log-Line([string]$line) {
    Write-Host $line
    Add-Content -Path $report -Value $line -Encoding UTF8
}

Log-Line "# GeoSweep Hardware & Endpoint Verification Evidence ($stamp)"
Log-Line ""

# 1. Live Upstream Endpoint Probes
Log-Line "## 1. Upstream Endpoint Health Probes"
if ($SkipEndpointProbes) {
    Log-Line "- Skipped via ``-SkipEndpointProbes``."
} else {
    $endpoints = @(
        @{ Name = "GeoSweep EDR Bridge (US)"; Url = "https://edr.geosweep.app/collections/surface-weather/position?coords=POINT(-75.5602%2039.0707)&f=json" },
        @{ Name = "GeoSweep EDR Bridge (EU/Berlin)"; Url = "https://edr.geosweep.app/collections/surface-weather/position?coords=POINT(13.4050%2052.5200)&f=json" },
        @{ Name = "GeoSweep EDR Bridge (Canada/Toronto)"; Url = "https://edr.geosweep.app/collections/surface-weather/position?coords=POINT(-79.3832%2043.6532)&f=json" },
        @{ Name = "NOAA NWS Points (US)"; Url = "https://api.weather.gov/points/39.0707,-75.5602" },
        @{ Name = "IEM NEXRAD N0Q Tile"; Url = "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/4/4/6.png" },
        @{ Name = "IEM GOES-East Ch13 Tile"; Url = "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/goes_east_conus_ch13/4/4/6.png" },
        @{ Name = "OpenFreeMap Dark Style"; Url = "https://tiles.openfreemap.org/styles/dark" },
        @{ Name = "VersaTiles Eclipse Fallback"; Url = "https://tiles.versatiles.org/assets/styles/eclipse/style.json" }
    )
    foreach ($ep in $endpoints) {
        try {
            $resp = Invoke-WebRequest -Uri $ep.Url -Headers @{ "User-Agent" = "GeoSweep/1.0.1 (+https://geosweep.app; support@geosweep.app)" } -TimeoutSec 15 -UseBasicParsing
            Log-Line "- [PASS] $($ep.Name): HTTP $($resp.StatusCode) ($($resp.RawContentLength) bytes)"
        } catch {
            Log-Line "- [FAIL] $($ep.Name): $($_.Exception.Message)"
        }
    }
}

# 2. Optional 16 KB ELF Check (TR-001)
if ($Run16KbCheck) {
    Log-Line ""
    Log-Line "## 2. 16 KB ELF Alignment Check ($Flavor)"
    $apk = Join-Path $repoRoot "app\build\outputs\apk\$Flavor\release\app-$Flavor-release.apk"
    if (-not (Test-Path $apk)) {
        $apk = Join-Path $repoRoot "app\build\outputs\apk\$Flavor\debug\app-$Flavor-debug.apk"
    }
    $verifierScript = Join-Path $repoRoot "tools\checks\verify_16kb_elf_alignment.py"
    $elfOut = & python $verifierScript $apk 2>&1
    $elfOut | ForEach-Object { Log-Line $_ }
    if ($LASTEXITCODE -ne 0) { throw "16 KB ELF check failed for $apk" }
}

# 3. Detect Connected Android Device
if (-not $Serial) {
    $ready = @(Get-AdbDevicesByState "device")
    if ($ready.Count -eq 0) { throw "No connected ADB device found." }
    $Serial = $ready[0]
}
$adbArgs = @("-s", $Serial)

Log-Line ""
Log-Line "## 3. Connected Device Metadata ($Serial | Flavor: $Flavor)"
$model = (& $adb @adbArgs shell getprop ro.product.model).Trim()
$sdkVer = (& $adb @adbArgs shell getprop ro.build.version.sdk).Trim()
$pageSize = (& $adb @adbArgs shell getconf PAGE_SIZE).Trim()
Log-Line "- Model: ``$model`` | API Level: ``$sdkVer`` | Kernel Page Size: ``$pageSize`` bytes"

# 4. Deep Link Intent Resolution Check (TR-007)
if ($CheckDeepLinks) {
    Log-Line ""
    Log-Line "## 4. Deep Link Verification"
    $httpsRes = (& $adb @adbArgs shell am start -W -a android.intent.action.VIEW -d "https://geosweep.app/open?lat=39.0707&lon=-75.5602&zoom=9" $PackageId 2>&1) -join " "
    $schemeRes = (& $adb @adbArgs shell am start -W -a android.intent.action.VIEW -d "geosweep://open?lat=39.0707&lon=-75.5602&zoom=9" $PackageId 2>&1) -join " "
    Log-Line "- ``https://geosweep.app/open``: $httpsRes"
    Log-Line "- ``geosweep://open``: $schemeRes"
}

# 5. Accessibility 2.0x Font Scale Check (TR-025 / QA-04)
if ($CheckFontScale2x) {
    Log-Line ""
    Log-Line "## 5. Accessibility 2.0x Font Scale Check"
    & $adb @adbArgs shell settings put system font_scale 2.0
    try {
        Read-Host "Verify zero HUD/scrubber overlap at 2.0x font scale, then press Enter to restore 1.0x"
    } finally {
        & $adb @adbArgs shell settings put system font_scale 1.0
        Log-Line "- Restored ``font_scale`` to ``1.0`` after operator inspection."
    }
}

# 6. Radar Playback & Offline Soak (TR-014 / QA-06, QA-12, QA-13)
if ($RunOfflineAndThermalSoak -or (-not $Run16KbCheck -and -not $CheckDeepLinks -and -not $CheckFontScale2x -and -not $CheckLocalNetworkRestriction -and -not $RunDhu)) {
    Log-Line ""
    Log-Line "## 6. Radar Playback & Memory Soak ($RadarSoakSeconds s)"
    & $adb @adbArgs shell dumpsys gfxinfo $PackageId reset | Out-Null
    $memStart = & $adb @adbArgs shell dumpsys meminfo $PackageId
    $memStart | Out-File (Join-Path $outDir "meminfo_start.txt") -Encoding UTF8
    Log-Line "- Baseline meminfo saved to ``meminfo_start.txt``. Start 6h IEM N0Q radar loop / complete 100% offline download + Airplane Mode cutover on device now."
    Start-Sleep -Seconds $RadarSoakSeconds
    $memEnd = & $adb @adbArgs shell dumpsys meminfo $PackageId
    $memEnd | Out-File (Join-Path $outDir "meminfo_end.txt") -Encoding UTF8
    $gfx = & $adb @adbArgs shell dumpsys gfxinfo $PackageId
    $gfx | Out-File (Join-Path $outDir "gfxinfo_end.txt") -Encoding UTF8
    $thermal = (& $adb @adbArgs shell dumpsys thermalservice | Select-String "Current Status") -join "; "
    Log-Line "- End meminfo and gfxinfo saved to ``meminfo_end.txt`` and ``gfxinfo_end.txt``. Thermal: ``$thermal``"
}

# 7. Optional Android 16 RESTRICT_LOCAL_NETWORK Test Helper (TR-021)
if ($CheckLocalNetworkRestriction) {
    if ([int]$sdkVer -ge 36) {
        Log-Line ""
        Log-Line "## 7. Android 16 Local Network Restriction Check"
        & $adb @adbArgs shell am compat enable RESTRICT_LOCAL_NETWORK $PackageId
        try {
            Read-Host "Probe a local 192.168.x.x server in Custom OGC Server and confirm clear remediation hint appears, then press Enter to reset compat override"
        } finally {
            & $adb @adbArgs shell am compat reset RESTRICT_LOCAL_NETWORK $PackageId
            Log-Line "- Tested and reset ``RESTRICT_LOCAL_NETWORK`` compat override for ``$PackageId``."
        }
    } else {
        Log-Line ""
        Log-Line "## 7. Android 16 Local Network Restriction Check"
        Log-Line "- Skipped: device API level is ``$sdkVer`` (< 36)."
    }
}

# 8. Optional Android Auto DHU Binding (TR-004 / QA-17..QA-21)
if ($RunDhu) {
    Log-Line ""
    Log-Line "## 8. Android Auto DHU Binding (tcp:5277 | Flavor: $Flavor)"
    $aaPkg = (& $adb @adbArgs shell pm list packages com.google.android.projection.gearhead).Trim()
    if (-not $aaPkg) {
        Log-Line "- [BLOCKED] Full Android Auto (``com.google.android.projection.gearhead``) not installed on $Serial; stub images cannot host DHU."
        Write-Warning "Full Android Auto (com.google.android.projection.gearhead) not installed; stub images cannot host DHU."
        exit 2
    }
    & $adb @adbArgs forward tcp:5277 tcp:5277
    Log-Line "- Port forwarded ``tcp:5277``. In DHU console run:"
    Log-Line "  - ``sensor speed 0`` -> confirm Play 6h animates"
    Log-Line "  - ``sensor speed 15`` -> confirm ``play`` pauses to static frame; ``sideload`` continues"
    Log-Line "  - ``daynight night`` / ``daynight day`` -> confirm style & palette swap"
    Log-Line "  - ``screenshot dhu_capture.png`` -> capture clean 1280x720 asset"
    if (Test-Path $dhu) {
        & $dhu
    } else {
        Log-Line "- [WARN] desktop-head-unit.exe not found at ``$dhu``"
    }
}

Log-Line ""
Log-Line "Verification run completed. Review files in ``$outDir`` and update ``docs/QA_TEST_MATRIX.csv``, ``docs/implementation-status.md``, and ``README.md``."
