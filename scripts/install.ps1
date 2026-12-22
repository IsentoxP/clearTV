<#
.SYNOPSIS
  Interactive Windows setup wrapper for clearTV.
  Checks for adb (and Git Bash for full setup), connects to your Fire TV over Wi-Fi,
  and guides you through Launcher-Only install, Full Setup, or Undo.
#>
param(
    [string]$Ip = "",
    [ValidateSet("", "launcher", "full", "undo", "adb-keep", "verify")]
    [string]$Mode = ""
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$Pkg = "tv.cleartv.home"
$Guard = "$Pkg/$Pkg.Guard"
$OldGuard = "com.spocky.projengmenu/com.spocky.projengmenu.services.ProjectivyAccessibilityService"
$Apk = Join-Path $Root "launcher\prebuilt\cleartv-home.apk"

function Write-Title($text) {
    Write-Host ""
    Write-Host "=== $text ===" -ForegroundColor Cyan
}

function Write-Info($text) {
    Write-Host "  $text"
}

function Write-Warn($text) {
    Write-Host "  WARNING: $text" -ForegroundColor Yellow
}

function Write-Err($text) {
    Write-Host "  ERROR: $text" -ForegroundColor Red
}

function Find-Adb {
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $candidates = @(
        "C:\platform-tools\adb.exe",
        "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe",
        "$env:LOCALAPPDATA\Microsoft\WinGet\Links\adb.exe"
    )
    foreach ($p in $candidates) {
        if (Test-Path $p) { return $p }
    }
    $wingetPkg = Join-Path $env:LOCALAPPDATA "Microsoft\WinGet\Packages"
    if (Test-Path $wingetPkg) {
        $found = Get-ChildItem -Path $wingetPkg -Recurse -Filter "adb.exe" -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($found) { return $found.FullName }
    }
    return $null
}

function Find-Bash {
    $candidates = @(
        "$env:ProgramFiles\Git\bin\bash.exe",
        "${env:ProgramFiles(x86)}\Git\bin\bash.exe",
        "$env:LOCALAPPDATA\Programs\Git\bin\bash.exe"
    )
    foreach ($p in $candidates) {
        if ($p -and (Test-Path $p)) { return $p }
    }
    $git = Get-Command git -ErrorAction SilentlyContinue
    if ($git) {
        $gitRoot = Split-Path -Parent (Split-Path -Parent $git.Source)
        $b = Join-Path $gitRoot "bin\bash.exe"
        if (Test-Path $b) { return $b }
    }
    return $null
}

function Ensure-Adb {
    $adb = Find-Adb
    if ($adb) { return $adb }
    Write-Warn "adb (Android Platform Tools) was not found."
    $winget = Get-Command winget -ErrorAction SilentlyContinue
    if ($winget) {
        $ans = Read-Host "  Install Android Platform Tools via winget now? [Y/n]"
        if ($ans -eq "" -or $ans -match '^[yY]') {
            & winget install -e --id Google.PlatformTools --accept-source-agreements --accept-package-agreements
            $adb = Find-Adb
            if ($adb) { return $adb }
        }
    }
    Write-Err "Please install Android Platform Tools (https://developer.android.com/tools/releases/platform-tools) and run install.bat again."
    exit 1
}

function Ensure-Bash {
    $bash = Find-Bash
    if ($bash) { return $bash }
    Write-Warn "Git Bash is required for the full debloat / DNS filter scripts."
    $winget = Get-Command winget -ErrorAction SilentlyContinue
    if ($winget) {
        $ans = Read-Host "  Install Git for Windows (includes Git Bash) via winget now? [Y/n]"
        if ($ans -eq "" -or $ans -match '^[yY]') {
            & winget install -e --id Git.Git --accept-source-agreements --accept-package-agreements
            $bash = Find-Bash
            if ($bash) { return $bash }
        }
    }
    Write-Err "Please install Git for Windows (https://git-scm.com/download/win) and run install.bat again."
    exit 1
}

function Invoke-Adb([string[]]$ArgsList) {
    $prev = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $out = & $script:Adb @ArgsList 2>&1
    } finally {
        $ErrorActionPreference = $prev
    }
    if ($null -eq $out) { return "" }
    return ($out | Where-Object { $null -ne $_ } | ForEach-Object { $_.ToString() }) -join "`n"
}

function Invoke-Dev([string]$Cmd) {
    return (Invoke-Adb @("-s", $script:Serial, "shell", $Cmd)).Replace("`r", "").Trim()
}

function Connect-Tv {
    Invoke-Adb @("start-server") | Out-Null
    $devices = @()
    $lines = (Invoke-Adb @("devices")) -split "`n"
    foreach ($l in $lines) {
        if ($l -match '^(\S+)\s+device\b') { $devices += $Matches[1] }
    }

    if ($Ip -ne "") {
        $target = if ($Ip -match ':\d+$') { $Ip } else { "$Ip`:5555" }
        Write-Info "Connecting to $target ... (if prompted on the TV, check 'Always allow' and click OK)"
        Write-Info (Invoke-Adb @("connect", $target))
        Start-Sleep -Seconds 2
        $state = (Invoke-Adb @("-s", $target, "get-state")).Trim()
        if ($state -ne "device") {
            Write-Info "Waiting for TV authorization... press Enter once you accepted the prompt on the TV."
            Read-Host | Out-Null
            Write-Info (Invoke-Adb @("connect", $target))
        }
        $script:Serial = $target
    } elseif ($devices.Count -eq 1) {
        Write-Info "Detected connected TV: $($devices[0])"
        $use = Read-Host "  Use $($devices[0])? [Y/n]"
        if ($use -eq "" -or $use -match '^[yY]') {
            $script:Serial = $devices[0]
        }
    }

    if (-not $script:Serial) {
        Write-Host ""
        Write-Info "On your Fire TV: Settings > My Fire TV > About > Network (to see the IP address)."
        Write-Info "Make sure Developer Options > ADB Debugging is enabled."
        $entered = (Read-Host "  Enter your Fire TV IP address (e.g. 192.168.1.42)").Trim()
        if (-not $entered) {
            Write-Err "No IP address entered."
            exit 1
        }
        $target = if ($entered -match ':\d+$') { $entered } else { "$entered`:5555" }
        Write-Info "Connecting to $target ... (if prompted on the TV, check 'Always allow' and click OK)"
        Write-Info (Invoke-Adb @("connect", $target))
        Start-Sleep -Seconds 2
        $state = (Invoke-Adb @("-s", $target, "get-state")).Trim()
        if ($state -ne "device") {
            Write-Info "Waiting for TV authorization... press Enter once you accepted the prompt on the TV."
            Read-Host | Out-Null
            Write-Info (Invoke-Adb @("connect", $target))
        }
        $script:Serial = $target
    }

    $state = (Invoke-Adb @("-s", $script:Serial, "get-state")).Trim()
    if ($state -ne "device") {
        Write-Err "TV '$($script:Serial)' is not ready (state: $state). Check ADB Debugging and try again."
        exit 1
    }

    $sdkStr = Invoke-Dev "getprop ro.build.version.sdk"
    if ($sdkStr -notmatch '^\d+$') { $sdkStr = "28" }
    $script:Sdk = [int]$sdkStr
    $model = Invoke-Dev "getprop ro.product.model"
    Write-Info "Connected to $model ($($script:Serial), Android API $($script:Sdk))."
    if ($script:Sdk -lt 28) {
        Write-Err "clearTV home requires Fire OS 7 or 8, or Android TV 9+ (API 28+). This TV reports API $($script:Sdk)."
        exit 1
    }
    $features = (Invoke-Dev "pm list features") -split "`n"
    $script:Fire = ($features -contains "feature:amazon.hardware.fire_tv") -or
        ((Invoke-Dev "pm path com.amazon.tv.launcher") -match 'package:')
    if (-not $script:Fire) {
        Write-Warn "This is not a Fire TV. Launcher Only works there experimentally; the full setup is for Fire OS."
    }
}

# Fire OS ignores the default home app, other Android TVs follow it: keep the one set before
# clearTV, so that Undo can put it back (same setting as scripts/home.sh).
function Save-PreviousHome {
    if ($script:Fire) { return }
    $now = ((Invoke-Dev "cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME") -split "`n")[-1].Trim()
    if ($now -match '^[\w.]+/[\w.$]+$' -and -not $now.StartsWith("$Pkg/") -and -not $now.StartsWith("android/")) {
        Invoke-Dev "settings put global cleartv_previous_home '$now'" | Out-Null
    }
}

function Restore-PreviousHome {
    if ($script:Fire) { return }
    $was = Invoke-Dev "settings get global cleartv_previous_home"
    if ($was -match '^[\w.]+/[\w.$]+$') {
        Invoke-Dev "cmd package set-home-activity '$was'" | Out-Null
        Invoke-Dev "settings delete global cleartv_previous_home" | Out-Null
    } else {
        Write-Info "The home app set before clearTV is not known; choose it in the TV's settings (Apps > Default apps)."
    }
}

function Put-Secure([string]$Key, [string]$Val) {
    $arg = if ($Val -eq "") { "''" } else { $Val }
    Invoke-Dev "settings put secure $Key $arg" | Out-Null
    $got = Invoke-Dev "settings get secure $Key"
    if ($got -eq $Val -or ($Val -eq "" -and $got -eq "null")) { return }
    Invoke-Dev "content insert --uri content://settings/secure --bind name:s:$Key --bind value:s:$Val" | Out-Null
}

function Set-Futurity([bool]$Enable) {
    $saved = Invoke-Dev "settings get global cleartv_min_futurity"
    if ($saved -eq "null") { $saved = "" }
    if ($script:Sdk -ge 31) {
        $old = Invoke-Dev "device_config get alarm_manager min_futurity"
        if ($old -eq "null") { $old = "" }
        if ($Enable) {
            if ($old -ne "" -and $old -ne "0" -and $saved -eq "") {
                Invoke-Dev "settings put global cleartv_min_futurity $old" | Out-Null
            }
            Invoke-Dev "device_config put alarm_manager min_futurity 0" | Out-Null
        } else {
            if ($saved -match '^\d+$') {
                Invoke-Dev "device_config put alarm_manager min_futurity $saved" | Out-Null
            } else {
                Invoke-Dev "device_config delete alarm_manager min_futurity" | Out-Null
            }
            if ($saved -ne "") { Invoke-Dev "settings delete global cleartv_min_futurity" | Out-Null }
        }
        return
    }

    $cur = Invoke-Dev "settings get global alarm_manager_constants"
    if ($cur -eq "null") { $cur = "" }
    $parts = @($cur -split "," | Where-Object { $_ -ne "" })
    $old = ""
    foreach ($p in $parts) {
        if ($p -match '^min_futurity=(.*)$') { $old = $Matches[1]; break }
    }
    $kept = @($parts | Where-Object { $_ -notmatch '^min_futurity=' })
    if ($Enable) {
        if ($old -ne "" -and $old -ne "0" -and $saved -eq "") {
            Invoke-Dev "settings put global cleartv_min_futurity $old" | Out-Null
        }
        $kept += "min_futurity=0"
    } else {
        if ($saved -match '^\d+$') { $kept += "min_futurity=$saved" }
        if ($saved -ne "") { Invoke-Dev "settings delete global cleartv_min_futurity" | Out-Null }
    }
    $next = $kept -join ","
    if ($next -ne "") {
        Invoke-Dev "settings put global alarm_manager_constants $next" | Out-Null
    } else {
        Invoke-Dev "settings delete global alarm_manager_constants" | Out-Null
    }
}

function Set-Guard([string]$Service) {
    $orig = Invoke-Dev "settings get secure enabled_accessibility_services"
    if ($orig -eq "null") { $orig = "" }
    $items = @($orig -split ":" | Where-Object {
        $_ -ne "" -and $_ -ne $Guard -and $_ -ne "$Pkg/.Guard" -and $_ -ne $OldGuard
    })
    if ($Service -ne "") { $items += $Service }
    $next = $items -join ":"
    Put-Secure "accessibility_enabled" "0"
    Put-Secure "enabled_accessibility_services" ""
    Start-Sleep -Seconds 1
    if ($next -ne "") {
        Put-Secure "enabled_accessibility_services" $next
        Put-Secure "accessibility_enabled" "1"
    } else {
        Put-Secure "accessibility_enabled" "0"
    }
}

function Test-GuardBound([string]$UserId) {
    $dump = Invoke-Dev "dumpsys accessibility"
    $lines = $dump -split "`n"
    $user = ""
    $inside = $false
    foreach ($line in $lines) {
        if ($line -match 'User state\[') { $user = ""; $inside = $false }
        if ($line -match 'attributes:\{id=(\d+)[,\}]') { $user = $Matches[1] }
        if ($user -eq $UserId -and $line -match '^\s*(Bound services|services):\s*\{') {
            $inside = $true
        }
        if ($inside) {
            if ($line.Contains("Service[label=clearTV home button,") -or $line.Contains("Service[label=tv.cleartv.home.Guard,")) {
                return $true
            }
            if ($line.Contains("}")) { $inside = $false }
        }
    }
    return $false
}

function Install-LauncherOnly {
    Write-Title "Installing clearTV home"
    if (-not (Test-Path $Apk)) {
        Write-Err "APK not found: $Apk"
        exit 1
    }
    Write-Info "Installing APK..."
    $res = Invoke-Adb @("-s", $script:Serial, "install", "-r", $Apk)
    if ($res -match 'INSTALL_FAILED_UPDATE_INCOMPATIBLE') {
        Write-Err "The installed clearTV home was signed with a different key. Uninstall it first (adb uninstall $Pkg) after exporting your settings."
        exit 1
    }
    if ($res -notmatch 'Success') {
        Write-Err "adb install failed: $res"
        exit 1
    }
    Write-Info "APK installed. Configuring HOME guard and battery whitelist..."
    Invoke-Dev "dumpsys deviceidle whitelist +$Pkg" | Out-Null
    Invoke-Dev "appops set $Pkg AUTO_START allow" | Out-Null
    Invoke-Dev "appops write-settings" | Out-Null
    Save-PreviousHome
    Invoke-Dev "cmd package set-home-activity $Pkg/.Home" | Out-Null
    Set-Futurity $true
    Set-Guard $Guard
    Start-Sleep -Seconds 2

    $user = Invoke-Dev "am get-current-user"
    if ($user -notmatch '^\d+$') { $user = "0" }
    $bound = $false
    for ($attempt = 1; $attempt -le 3; $attempt++) {
        if ($attempt -gt 1) {
            Write-Info "HOME guard not bound yet; toggling accessibility service (attempt $attempt/3)..."
            Set-Guard $Guard
        }
        for ($i = 0; $i -lt 15; $i++) {
            if (Test-GuardBound $user) { $bound = $true; break }
            Start-Sleep -Seconds 1
        }
        if ($bound) { break }
    }

    if (-not $bound) {
        Write-Err "The TV did not bind the HOME guard ($Guard)."
        Write-Info "If Parental Controls are enabled on the TV, turn them off and run this again."
        Set-Futurity $false
        Set-Guard ""
        Restore-PreviousHome
        exit 1
    }

    Invoke-Dev "input keyevent KEYCODE_WAKEUP" | Out-Null
    Invoke-Dev "am start -a android.intent.action.MAIN -c android.intent.category.HOME -n $Pkg/.Home" | Out-Null
    Write-Host ""
    Write-Host "  clearTV home is installed and active!" -ForegroundColor Green
    Write-Info "Press HOME on your remote to test. Open Options (top-right) to customize or set your weather city."
}

function Undo-LauncherOnly {
    Write-Title "Restoring the TV's own HOME button"
    Invoke-Dev "am force-stop $Pkg" | Out-Null
    Invoke-Dev "appops set $Pkg AUTO_START default" | Out-Null
    Set-Futurity $false
    Set-Guard ""
    Invoke-Dev "dumpsys deviceidle whitelist -$Pkg" | Out-Null
    Restore-PreviousHome
    Invoke-Dev "am start -a android.intent.action.MAIN -c android.intent.category.HOME" | Out-Null
    Write-Host "  HOME handed back to the TV's own launcher." -ForegroundColor Green
    Write-Info "clearTV home stays installed as a normal app. To remove it: adb uninstall $Pkg"
}

function Grant-AdbKeep {
    Write-Title "Keep ADB enabled after reboots"
    $res = Invoke-Dev "pm grant $Pkg android.permission.WRITE_SECURE_SETTINGS"
    $dump = Invoke-Dev "dumpsys package $Pkg"
    if ($dump -notmatch 'WRITE_SECURE_SETTINGS:\s*granted=true') {
        $detail = if ($res -ne "") { ": $res" } else { " (is $Pkg installed?)" }
        Write-Err "Could not grant WRITE_SECURE_SETTINGS$detail"
        exit 1
    }
    Write-Host "  Permission granted. clearTV will re-enable ADB automatically after reboots." -ForegroundColor Green
}

function Invoke-GitBash([string]$Command) {
    $bash = Ensure-Bash
    $adbDir = Split-Path -Parent $script:Adb
    $env:PATH = "$adbDir;$env:PATH"
    $env:ADB_SERIAL = $script:Serial
    $unixRoot = $Root -replace '\\', '/'
    if ($unixRoot -match '^([A-Za-z]):/(.*)$') {
        $unixRoot = "/" + $Matches[1].ToLower() + "/" + $Matches[2]
    }
    $escapedRoot = $unixRoot -replace "'", "'\''"
    & $bash -lc "cd '$escapedRoot' && $Command"
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}

function Run-FullSetup {
    if (-not $script:Fire) {
        Write-Err "The full setup (debloat, DNS filter) is for Fire OS only. Choose Launcher Only."
        exit 1
    }
    Write-Title "Full Setup (Launcher + Debloat + On-Device DNS Filter)"
    Write-Info "This runs configure.sh and all.sh (preflight, debloat, lockdown, DNS filter, launcher, verify) in Git Bash."
    Invoke-GitBash "./scripts/configure.sh && ./scripts/all.sh"
}

function Run-Verify {
    Write-Title "Verify Setup"
    Invoke-GitBash "./scripts/verify.sh"
}

Write-Host ""
Write-Host "  clearTV Setup for Windows" -ForegroundColor Cyan
Write-Host "  Ad-free Liquid Glass Fire TV launcher, debloat & on-device DNS filter" -ForegroundColor DarkGray

$script:Adb = Ensure-Adb
Write-Info "Using adb: $($script:Adb)"
Connect-Tv

if ($Mode -eq "") {
    Write-Host ""
    Write-Host "  What would you like to do?" -ForegroundColor White
    Write-Host "    [1] Install Launcher Only (Liquid Glass home screen + HOME button, no Git Bash needed)"
    Write-Host "    [2] Full Setup (Launcher + Debloat + On-Device DNS Filter, uses Git Bash)"
    Write-Host "    [3] Undo Launcher Only (hand HOME back to the TV's own launcher)"
    Write-Host "    [4] Keep ADB enabled after reboots (optional WRITE_SECURE_SETTINGS grant)"
    Write-Host "    [5] Run verify.sh (check current TV status)"
    Write-Host "    [Q] Quit"
    Write-Host ""
    $pick = (Read-Host "  Choose an option [1-5, Q]").Trim()
    switch ($pick) {
        "1" { $Mode = "launcher" }
        "2" { $Mode = "full" }
        "3" { $Mode = "undo" }
        "4" { $Mode = "adb-keep" }
        "5" { $Mode = "verify" }
        default { Write-Info "Bye."; exit 0 }
    }
}

switch ($Mode) {
    "launcher" { Install-LauncherOnly }
    "full"     { Run-FullSetup }
    "undo"     { Undo-LauncherOnly }
    "adb-keep" { Grant-AdbKeep }
    "verify"   { Run-Verify }
}

Write-Host ""
Read-Host "  Done. Press Enter to close" | Out-Null
