<#
.SYNOPSIS
    GeoSweep Phase 2 Hardware & Android Auto DHU Verification Runner (TR-016..TR-021).
.DESCRIPTION
    Probes upstream OGC/IEM/SatCORPS/EDR endpoints, runs ADB diagnostics, captures
    memory/frame metrics for 6-hour radar playback, tests Android 16 RESTRICT_LOCAL_NETWORK,
    and launches Desktop Head Unit (DHU) forwarding for live Android Auto validation.
    Emits a timestamped Markdown evidence report under verification-reports/.
#>
param(
    [string]$Serial = "",
    [string]$PackageId = "app.geosweep",
    [switch]$RunDhu,
    [int]$RadarSoakSeconds = 600
)

$ErrorActionPreference = "Stop"
$stamp = Get-Date -Format "yyyy-MM-dd_HHmmss"
$outDir = Join-Path "verification-reports" $stamp
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$report = Join-Path $outDir "VERIFICATION_EVIDENCE.md"

function Log-Line([string]$line) {
    Write-Host $line
    Add-Content -Path $report -Value $line -Encoding UTF8
}

Log-Line "# GeoSweep Hardware & Endpoint Verification Evidence ($stamp)"
Log-Line ""

# 1. Live Upstream Endpoint Probes (TR-001, TR-003, TR-004, TR-005)
Log-Line "## 1. Upstream Endpoint Health Probes"
$endpoints = @(
    @{ Name = "GeoSweep EDR Bridge (US)"; Url = "https://edr.geosweep.app/collections/surface-weather/position?coords=POINT(-75.5602%2039.0707)&f=json" },
    @{ Name = "GeoSweep EDR Bridge (EU/Berlin)"; Url = "https://edr.geosweep.app/collections/surface-weather/position?coords=POINT(13.4050%2052.5200)&f=json" },
    @{ Name = "NOAA NWS Points (US)"; Url = "https://api.weather.gov/points/39.0707,-75.5602" },
    @{ Name = "IEM NEXRAD N0Q Tile"; Url = "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/4/4/6.png" },
    @{ Name = "IEM GOES-East Ch13 Tile"; Url = "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/goes_east_conus_ch13/4/4/6.png" },
    @{ Name = "OpenFreeMap Dark Style"; Url = "https://tiles.openfreemap.org/styles/dark" },
    @{ Name = "VersaTiles Eclipse Fallback"; Url = "https://tiles.versatiles.org/assets/styles/eclipse/style.json" }
)
foreach ($ep in $endpoints) {
    try {
        $resp = Invoke-WebRequest -Uri $ep.Url -Headers @{ "User-Agent" = "GeoSweep/1.0.0 (+https://geosweep.app; support@geosweep.app)" } -TimeoutSec 15 -UseBasicParsing
        Log-Line "- [PASS] $($ep.Name): HTTP $($resp.StatusCode) ($($resp.RawContentLength) bytes)"
    } catch {
        Log-Line "- [FAIL] $($ep.Name): $($_.Exception.Message)"
    }
}

# 2. Detect Connected Android Device
$adbArgs = @()
if ($Serial -ne "") { $adbArgs += @("-s", $Serial) }

Log-Line ""
Log-Line "## 2. Connected Device Metadata"
$model = (& adb @adbArgs shell getprop ro.product.model).Trim()
$sdk = (& adb @adbArgs shell getprop ro.build.version.sdk).Trim()
$pagesize = (& adb @adbArgs shell getconf PAGE_SIZE).Trim()
Log-Line "- Model: ``$model`` | API Level: ``$sdk`` | Kernel Page Size: ``$pagesize`` bytes"

# 3. Reset gfxinfo and capture baseline meminfo before 6-hour Radar Playback Soak (TR-017)
Log-Line ""
Log-Line "## 3. Radar Playback & Memory Soak ($RadarSoakSeconds s)"
& adb @adbArgs shell dumpsys gfxinfo $PackageId reset | Out-Null
$memStart = & adb @adbArgs shell dumpsys meminfo $PackageId
$memStart | Out-File (Join-Path $outDir "meminfo_start.txt") -Encoding UTF8
Log-Line "- Baseline meminfo saved to ``meminfo_start.txt``. Start 6h IEM N0Q radar loop on device now."
Start-Sleep -Seconds $RadarSoakSeconds
$memEnd = & adb @adbArgs shell dumpsys meminfo $PackageId
$memEnd | Out-File (Join-Path $outDir "meminfo_end.txt") -Encoding UTF8
$gfx = & adb @adbArgs shell dumpsys gfxinfo $PackageId
$gfx | Out-File (Join-Path $outDir "gfxinfo_end.txt") -Encoding UTF8
Log-Line "- End meminfo and gfxinfo saved to ``meminfo_end.txt`` and ``gfxinfo_end.txt``."

# 4. Android 16 RESTRICT_LOCAL_NETWORK Test Helper (TR-013)
if ([int]$sdk -ge 36) {
    Log-Line ""
    Log-Line "## 4. Android 16 Local Network Restriction Check"
    & adb @adbArgs shell am compat enable RESTRICT_LOCAL_NETWORK $PackageId
    Log-Line "- Enabled ``RESTRICT_LOCAL_NETWORK`` for ``$PackageId``. Probe a local 192.168.x.x server in Custom OGC Server and confirm clear remediation hint appears."
}

# 5. Optional Android Auto DHU Binding (TR-020)
if ($RunDhu) {
    Log-Line ""
    Log-Line "## 5. Android Auto DHU Binding (tcp:5277)"
    & adb @adbArgs forward tcp:5277 tcp:5277
    Log-Line "- Port forwarded ``tcp:5277``. In DHU console run:"
    Log-Line "  - ``sensor speed 0`` -> confirm Play 6h animates"
    Log-Line "  - ``sensor speed 15`` -> confirm ``play`` pauses to static frame; ``sideload`` continues"
    Log-Line "  - ``daynight night`` / ``daynight day`` -> confirm style & palette swap"
    Log-Line "  - ``screenshot dhu_capture.png`` -> capture clean 1280x720 asset"
    $dhuPath = Join-Path $env:ANDROID_HOME "extras\google\auto\desktop-head-unit.exe"
    if (Test-Path $dhuPath) {
        & $dhuPath
    } else {
        Log-Line "- [WARN] desktop-head-unit.exe not found at ``$dhuPath``"
    }
}

Log-Line ""
Log-Line "Verification run completed. Review files in ``$outDir`` and update ``docs/QA_TEST_MATRIX.csv``, ``docs/implementation-status.md``, and ``README.md``."
