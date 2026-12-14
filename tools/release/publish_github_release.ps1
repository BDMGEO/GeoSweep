<#
.SYNOPSIS
    Builds, verifies (16 KB ELF + RELRO + zipalign + apksigner), hashes, and publishes
    a tagged GitHub Pre-Release or Release for GeoSweep (TR-022 / Phase 2 Item #3).
#>
param(
    [Parameter(Mandatory=$true)][string]$Tag,
    [switch]$PreRelease,
    [switch]$IncludePlayBundle,
    [string]$NotesFile = "tools/release/RELEASE_NOTES_v1.0.0-rc1.md"
)

$ErrorActionPreference = "Stop"

Write-Host "1. Running dual-flavor unit tests and release lint..."
& .\gradlew.bat :app:testPlayDebugUnitTest :app:testSideloadDebugUnitTest :app:lintVitalPlayRelease --console=plain

Write-Host "2. Building signed sideloadRelease APK..."
& .\gradlew.bat :app:assembleSideloadRelease --console=plain
$apkPath = "app\build\outputs\apk\sideload\release\app-sideload-release.apk"
if (-not (Test-Path $apkPath)) { throw "Missing signed APK: $apkPath" }

$artifacts = @($apkPath)
if ($IncludePlayBundle) {
    Write-Host "2b. Building signed playRelease AAB..."
    & .\gradlew.bat :app:bundlePlayRelease --console=plain
    $aabPath = "app\build\outputs\bundle\playRelease\app-play-release.aab"
    if (-not (Test-Path $aabPath)) { throw "Missing signed AAB: $aabPath" }
    $artifacts += $aabPath
}

Write-Host "3. Running strict 16 KB ELF (PT_LOAD + PT_GNU_RELRO + APK offset) verification..."
foreach ($art in $artifacts) {
    & python tools\verify_16kb_elf_alignment.py $art
    if ($LASTEXITCODE -ne 0) { throw "16 KB alignment verification failed for $art" }
}

Write-Host "4. Verifying APK Signature Scheme v2/v3 with apksigner..."
$apksigner = Join-Path $env:ANDROID_HOME "build-tools\36.0.0\apksigner.bat"
& $apksigner verify --verbose --print-certs $apkPath

Write-Host "5. Generating SHA256SUMS.txt..."
$outDir = "release-artifacts\$Tag"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$checksumFile = Join-Path $outDir "SHA256SUMS.txt"
"" | Set-Content $checksumFile -NoNewline
$releaseFiles = @()
foreach ($art in $artifacts) {
    $dest = Join-Path $outDir (Split-Path $art -Leaf)
    Copy-Item $art $dest -Force
    $hash = (Get-FileHash $dest -Algorithm SHA256).Hash.ToLowerInvariant()
    Add-Content $checksumFile "$hash  $(Split-Path $dest -Leaf)"
    $releaseFiles += $dest
}
$releaseFiles += $checksumFile

Write-Host "6. Publishing GitHub release $Tag via gh CLI..."
$ghArgs = @("release", "create", $Tag) + $releaseFiles + @("--title", "GeoSweep $Tag", "--notes-file", $NotesFile)
if ($PreRelease) { $ghArgs += "--prerelease" }
& gh @ghArgs

Write-Host "DONE: Published $Tag with signed artifacts and SHA256SUMS.txt."
