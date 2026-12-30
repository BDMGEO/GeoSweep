<#
.SYNOPSIS
    Builds, verifies (16 KB ELF + RELRO + apksigner), hashes, and publishes
    a tagged GitHub Pre-Release or Release for GeoSweep.

    Matches .github/workflows/release.yml: public GitHub Release artifacts
    include only the `sideload` APK and SHA256SUMS.txt. Passing
    -IncludePlayBundle stages internal `play` artifacts in a separate folder
    (build-output\play-internal-<Tag>) and never uploads them to GitHub Releases.
#>
param(
    [Parameter(Mandatory = $false)]
    [string]$Tag = "",
    [switch]$DryRun,
    [switch]$PreRelease,
    [switch]$IncludePlayBundle,
    [string]$NotesFile = ""
)

$ErrorActionPreference = "Stop"

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$gradlePath = Join-Path $repoRoot "app\build.gradle.kts"
$gradleText = Get-Content -Path $gradlePath -Raw
if ($gradleText -match 'versionName\s*=\s*"([^"]+)"') {
    $appVersion = $Matches[1]
    $expectedTag = "v$appVersion"
} else {
    throw "Could not determine versionName from $gradlePath."
}

if (-not $Tag) {
    $Tag = $expectedTag
} elseif ($Tag -ne $expectedTag) {
    throw "Tag '$Tag' does not match versionName '$appVersion' in app\build.gradle.kts (expected '$expectedTag')."
}

$publicOutDir = Join-Path $repoRoot "build-output\release-$Tag"
$playOutDir = Join-Path $repoRoot "build-output\play-internal-$Tag"

$sideloadSrc = Join-Path $repoRoot "app\build\outputs\apk\sideload\release\app-sideload-release.apk"
$playSrc = Join-Path $repoRoot "app\build\outputs\apk\play\release\app-play-release.apk"
$playBundleSrc = Join-Path $repoRoot "app\build\outputs\bundle\playRelease\app-play-release.aab"

$sideloadDst = Join-Path $publicOutDir "geosweep-$Tag-sideload-release.apk"
$playDst = Join-Path $playOutDir "geosweep-$Tag-play-release.apk"
$playBundleDst = Join-Path $playOutDir "geosweep-$Tag-play-release.aab"
$assetlinksPath = Join-Path $repoRoot "site\.well-known\assetlinks.json"
$gradlew = Join-Path $repoRoot "gradlew.bat"
$verifierScript = Join-Path $repoRoot "tools\checks\verify_16kb_elf_alignment.py"

$notesSummary = if ($NotesFile) { "notes: $NotesFile" } else { "auto-generated notes" }
if ($DryRun) {
    $playNote = if ($IncludePlayBundle) { " Internal play artifacts (not published): $playBundleDst + $playDst + SHA256SUMS.play.txt." } else { "" }
    Write-Host "[DRY-RUN] Would run :core:test, dual-flavor unit tests, and both release lints, build signed sideloadRelease APK, verify 16 KB ELF + apksigner + assetlinks.json fingerprint, stage $sideloadDst + SHA256SUMS.txt, and publish/update $Tag ($notesSummary, sideload only, --verify-tag).$playNote"
    exit 0
}

if ($NotesFile -and -not (Test-Path $NotesFile)) {
    throw "Notes file not found: $NotesFile"
}

Push-Location $repoRoot
try {
New-Item -ItemType Directory -Force -Path $publicOutDir | Out-Null

Write-Host "1. Running core tests, dual-flavor unit tests, and release lints..."
& $gradlew :core:test :app:testPlayDebugUnitTest :app:testSideloadDebugUnitTest :app:lintVitalPlayRelease :app:lintVitalSideloadRelease --console=plain
if ($LASTEXITCODE -ne 0) { throw "Gradle verification gate failed." }

Write-Host "2. Building signed sideloadRelease APK (public GitHub Release artifact)..."
& $gradlew :app:assembleSideloadRelease --console=plain
if ($LASTEXITCODE -ne 0) { throw "Sideload release APK build failed." }
if (-not (Test-Path $sideloadSrc)) { throw "Missing signed APK: $sideloadSrc" }

$publicArtifacts = @(
    @{ Src = $sideloadSrc; Dst = $sideloadDst; CheckSig = $true }
)
$internalPlayArtifacts = @()

if ($IncludePlayBundle) {
    New-Item -ItemType Directory -Force -Path $playOutDir | Out-Null
    Write-Host "2b. Building internal playRelease AAB and APK (NOT uploaded to GitHub Releases)..."
    & $gradlew :app:bundlePlayRelease :app:assemblePlayRelease --console=plain
    if ($LASTEXITCODE -ne 0) { throw "Play internal build failed." }
    if (-not (Test-Path $playBundleSrc)) { throw "Missing signed AAB: $playBundleSrc" }
    if (-not (Test-Path $playSrc)) { throw "Missing signed APK: $playSrc" }
    $internalPlayArtifacts += @{ Src = $playBundleSrc; Dst = $playBundleDst; CheckSig = $false }
    $internalPlayArtifacts += @{ Src = $playSrc; Dst = $playDst; CheckSig = $true }
}

$allArtifacts = $publicArtifacts + $internalPlayArtifacts

Write-Host "3. Running strict 16 KB ELF (PT_LOAD + PT_GNU_RELRO + APK offset) verification..."
foreach ($item in $allArtifacts) {
    & python $verifierScript $item.Src
    if ($LASTEXITCODE -ne 0) { throw "16 KB alignment verification failed for $($item.Src)" }
}

Write-Host "4. Verifying APK Signature Scheme v2/v3 with apksigner..."
$sdkRoot = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:USERPROFILE\miniforge3\envs\geoauto-android\Android\Sdk" }
$apksigner = Join-Path $sdkRoot "build-tools\36.0.0\apksigner.bat"
if (-not (Test-Path $apksigner)) {
    $fallback = Get-ChildItem -Path (Join-Path $sdkRoot "build-tools") -Filter "apksigner.bat" -Recurse -ErrorAction SilentlyContinue |
        Sort-Object {
            $verDir = Split-Path (Split-Path $_.FullName -Parent) -Leaf
            try { [version]$verDir } catch { [version]"0.0.0" }
        } -Descending |
        Select-Object -First 1
    if ($fallback) {
        $apksigner = $fallback.FullName
    } else {
        throw "apksigner.bat not found under $sdkRoot\build-tools."
    }
}
$sideloadCertSha256 = ""
foreach ($item in $allArtifacts | Where-Object { $_.CheckSig }) {
    $previousPreference = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $verifyOut = & $apksigner verify --verbose --print-certs --min-sdk-version 26 $item.Src 2>&1
        $verifyExit = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previousPreference
    }
    $verifyOut | ForEach-Object { Write-Host $_ }
    if ($verifyExit -ne 0) { throw "apksigner verification failed for $($item.Src)" }
    if ($item.Src -eq $sideloadSrc) {
        $digestLine = $verifyOut | Where-Object { "$_" -match "certificate SHA-256 digest:\s*([0-9a-fA-F]{64})" } | Select-Object -First 1
        if ("$digestLine" -match "certificate SHA-256 digest:\s*([0-9a-fA-F]{64})") {
            $hex = $Matches[1].ToUpperInvariant()
            $sideloadCertSha256 = ($hex -split "(..)" | Where-Object { $_ }) -join ":"
        }
    }
}

Write-Host "4b. Verifying site/.well-known/assetlinks.json fingerprint matches release APK..."
if (Test-Path $assetlinksPath) {
    if (-not $sideloadCertSha256) {
        throw "Could not extract SHA-256 certificate digest from $sideloadSrc."
    }
    $assetlinksText = Get-Content -Path $assetlinksPath -Raw
    if ($assetlinksText -notmatch [regex]::Escape($sideloadCertSha256)) {
        throw "Release APK SHA-256 ($sideloadCertSha256) is missing from site/.well-known/assetlinks.json."
    }
    Write-Host "Verified release APK SHA-256 ($sideloadCertSha256) matches site/.well-known/assetlinks.json."
} else {
    Write-Warning "site/.well-known/assetlinks.json not found; skipping fingerprint check."
}

Write-Host "5. Staging public sideload artifact and generating SHA256SUMS.txt..."
$sumFile = Join-Path $publicOutDir "SHA256SUMS.txt"
$releaseFiles = @()
$sums = @()
foreach ($item in $publicArtifacts) {
    Copy-Item $item.Src $item.Dst -Force
    $h = (Get-FileHash $item.Dst -Algorithm SHA256).Hash.ToLowerInvariant()
    $sums += "$h  $(Split-Path $item.Dst -Leaf)"
    $releaseFiles += $item.Dst
}
$sums | Set-Content -Path $sumFile -Encoding ascii
$releaseFiles += $sumFile

if ($internalPlayArtifacts.Count -gt 0) {
    Write-Host "5b. Staging internal play artifacts into $playOutDir (not published)..."
    $playSumFile = Join-Path $playOutDir "SHA256SUMS.play.txt"
    $playSums = @()
    foreach ($item in $internalPlayArtifacts) {
        Copy-Item $item.Src $item.Dst -Force
        $h = (Get-FileHash $item.Dst -Algorithm SHA256).Hash.ToLowerInvariant()
        $playSums += "$h  $(Split-Path $item.Dst -Leaf)"
    }
    $playSums | Set-Content -Path $playSumFile -Encoding ascii
}

Write-Host "6. Publishing GitHub release $Tag (sideload APK + SHA256SUMS.txt only) via gh CLI..."
$previousPreference = $ErrorActionPreference
$ErrorActionPreference = "Continue"
try {
    $draftOutput = & gh release view $Tag --json isDraft --jq .isDraft 2>&1
    $viewExit = $LASTEXITCODE
} finally {
    $ErrorActionPreference = $previousPreference
}
$releaseExists = ($viewExit -eq 0)
if (-not $releaseExists -and ("$draftOutput" -notmatch "release not found")) {
    throw "gh release view $Tag failed unexpectedly: $draftOutput"
}

if ($releaseExists) {
    Write-Host "Release $Tag already exists; uploading assets with --clobber..."
    $uploadArgs = @("release", "upload", $Tag) + $releaseFiles + @("--clobber")
    & gh @uploadArgs
    if ($LASTEXITCODE -ne 0) { throw "gh release upload failed." }
    if ("$draftOutput".Trim() -eq "true" -and -not $PreRelease) {
        & gh release edit $Tag --draft=false
        if ($LASTEXITCODE -ne 0) { throw "gh release edit --draft=false failed." }
    }
} else {
    $ghArgs = @("release", "create", $Tag) + $releaseFiles + @("--title", "GeoSweep $Tag", "--verify-tag")
    if ($NotesFile) {
        $ghArgs += @("--notes-file", $NotesFile)
    } else {
        $ghArgs += @("--generate-notes")
    }
    if ($PreRelease) { $ghArgs += "--prerelease" }
    & gh @ghArgs
    if ($LASTEXITCODE -ne 0) { throw "gh release create failed." }
}

Write-Host "DONE: Published $Tag with sideload release APK and SHA256SUMS.txt."
} finally {
    Pop-Location
}
