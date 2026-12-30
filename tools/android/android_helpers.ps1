# Both launchers set $adb to the selected SDK executable before loading these helpers.
function Invoke-AdbLines([string[]]$Arguments) {
    $previousPreference = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $raw = & $adb @Arguments 2>$null
    } finally {
        $ErrorActionPreference = $previousPreference
    }
    foreach ($item in @($raw)) {
        if ($null -eq $item) { continue }
        $trimmed = "$item".Trim()
        if ($trimmed.Length -gt 0) {
            $trimmed
        }
    }
}

function Get-AdbDevicesByState([string]$StateRegex) {
    foreach ($line in (Invoke-AdbLines @("devices"))) {
        if ($line -match "^(\S+)\s+$StateRegex$") {
            $Matches[1]
        }
    }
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
