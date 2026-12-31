# Run GeoSweep local CI checks (Windows PowerShell 5.1 compatible).
[CmdletBinding()]
param(
    [switch]$IncludeAndroid
)

$ErrorActionPreference = "Stop"

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Push-Location $RepoRoot
try {
    function Invoke-Step {
        param(
            [Parameter(Mandatory = $true)][string]$Name,
            [Parameter(Mandatory = $true)][scriptblock]$Action
        )
        Write-Host "==> $Name" -ForegroundColor Cyan
        $global:LASTEXITCODE = 0
        & $Action
        if ($LASTEXITCODE -ne 0) {
            throw "Step failed ($LASTEXITCODE): $Name"
        }
    }

    Invoke-Step -Name "Python checks and unit tests (tools/run_checks.py)" -Action {
        python tools/run_checks.py
    }

    if (Test-Path "tools/checks/check_docs_hygiene.py") {
        Invoke-Step -Name "Docs hygiene check" -Action {
            python tools/checks/check_docs_hygiene.py
        }
    } else {
        Write-Host "SKIP: tools/checks/check_docs_hygiene.py not found" -ForegroundColor Yellow
    }

    if (Test-Path "tools/checks/check_web_hygiene.py") {
        Invoke-Step -Name "Web hygiene check" -Action {
            python tools/checks/check_web_hygiene.py
        }
    } else {
        Write-Host "SKIP: tools/checks/check_web_hygiene.py not found" -ForegroundColor Yellow
    }

    Invoke-Step -Name "LLM corpus drift check (build_llms_corpus.py)" -Action {
        python tools/builders/build_llms_corpus.py
        if ($LASTEXITCODE -ne 0) { return }
        git diff --exit-code -- site/llms-full.txt site/docs
    }

    if ($IncludeAndroid) {
        Invoke-Step -Name "Android & core unit tests" -Action {
            & .\gradlew.bat :core:test :app:testPlayDebugUnitTest :app:testSideloadDebugUnitTest
        }
    }

    Write-Host "All requested local CI checks passed." -ForegroundColor Green
}
finally {
    Pop-Location
}
