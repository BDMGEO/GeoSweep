<#
.SYNOPSIS
    Builds, verifies (16 KB ELF + RELRO + zipalign + apksigner), hashes, and publishes
    a tagged GitHub Pre-Release or Release for GeoSweep (TR-006 / Phase 2).
#>
param(
    [string]$Tag = "v1.0.0-rc1",
    [switch]$DryRun,
    [switch]$PreRelease,
    [switch]$IncludePlayBundle,
    [string]$NotesFile = "tools/release/RELEASE_NOTES_v1.0.0-rc1.md"
)

$ErrorActionPreference = "Stop"
$outDir = Join-Path (Get-Location) "build-output\release-$Tag"

$sideloadSrc = "app\build\outputs\apk\sideload\release\app-sideload-release.apk"
$playSrc = "app\build\outputs\apk\play\release\app-play-release.apk"
$playBundleSrc = "app\build\outputs\bundle\playRelease\app-play-release.aab"

$sideloadDst = Join-Path $outDir "geosweep-$Tag-sideload-release.apk"
$playDst = Join-Path $outDir "geosweep-$Tag-play-release.apk"
$playBundleDst = Join-Path $outDir "geosweep-$Tag-play-release.aab"

if ($DryRun) {
    $bundleNote = if ($IncludePlayBundle) { " + $playBundleDst" } else { "" }
    Write-Host "[DRY-RUN] Would run Gradle dual-flavor tests/lint, build signed release artifacts, verify 16 KB ELF + apksigner, stage $sideloadDst + $playDst$bundleNote + SHA256SUMS.txt, and publish $Tag (notes: $NotesFile)."
    exit 0
}

New-Item -ItemType Directory -Force -Path $outDir | Out-Null

Write-Host "1. Running dual-flavor unit tests and release lint..."
& .\gradlew.bat :app:testPlayDebugUnitTest :app:testSideloadDebugUnitTest :app:lintVitalPlayRelease --console=plain
if ($LASTEXITCODE -ne 0) { throw "Gradle verification gate failed." }

Write-Host "2. Building signed sideloadRelease and playRelease APKs..."
& .\gradlew.bat :app:assembleSideloadRelease :app:assemblePlayRelease --console=plain
if ($LASTEXITCODE -ne 0) { throw "Release APK build failed." }
if (-not (Test-Path $sideloadSrc)) { throw "Missing signed APK: $sideloadSrc" }
if (-not (Test-Path $playSrc)) { throw "Missing signed APK: $playSrc" }

$stagedArtifacts = @(
    @{ Src = $sideloadSrc; Dst = $sideloadDst; CheckSig = $true },
    @{ Src = $playSrc; Dst = $playDst; CheckSig = $true }
)

if ($IncludePlayBundle) {
    Write-Host "2b. Building signed playRelease AAB..."
    & .\gradlew.bat :app:bundlePlayRelease --console=plain
    if ($LASTEXITCODE -ne 0) { throw "Play bundle build failed." }
    if (-not (Test-Path $playBundleSrc)) { throw "Missing signed AAB: $playBundleSrc" }
    $stagedArtifacts += @{ Src = $playBundleSrc; Dst = $playBundleDst; CheckSig = $false }
}

Write-Host "3. Running strict 16 KB ELF (PT_LOAD + PT_GNU_RELRO + APK offset) verification..."
foreach ($item in $stagedArtifacts) {
    & python tools\verify_16kb_elf_alignment.py $item.Src
    if ($LASTEXITCODE -ne 0) { throw "16 KB alignment verification failed for $($item.Src)" }
}

Write-Host "4. Verifying APK Signature Scheme v2/v3 with apksigner..."
$sdkRoot = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:USERPROFILE\miniforge3\envs\geoauto-android\Android\Sdk" }
$apksigner = Join-Path $sdkRoot "build-tools\36.0.0\apksigner.bat"
foreach ($item in $stagedArtifacts | Where-Object { $_.CheckSig }) {
    & $apksigner verify --verbose --print-certs $item.Src
    if ($LASTEXITCODE -ne 0) { throw "apksigner verification failed for $($item.Src)" }
}

Write-Host "5. Staging named artifacts and generating SHA256SUMS.txt..."
$sumFile = Join-Path $outDir "SHA256SUMS.txt"
$releaseFiles = @()
$sums = @()
foreach ($item in $stagedArtifacts) {
    Copy-Item $item.Src $item.Dst -Force
    $h = (Get-FileHash $item.Dst -Algorithm SHA256).Hash.ToLowerInvariant()
    $sums += "$h  $(Split-Path $item.Dst -Leaf)"
    $releaseFiles += $item.Dst
}
$sums | Set-Content -Path $sumFile -Encoding ascii
$releaseFiles += $sumFile

Write-Host "6. Publishing GitHub release $Tag via gh CLI..."
$ghArgs = @("release", "create", $Tag) + $releaseFiles + @("--title", "GeoSweep $Tag", "--notes-file", $NotesFile)
if ($PreRelease) { $ghArgs += "--prerelease" }
& gh @ghArgs
if ($LASTEXITCODE -ne 0) { throw "gh release create failed." }

Write-Host "DONE: Published $Tag with signed artifacts and SHA256SUMS.txt."
