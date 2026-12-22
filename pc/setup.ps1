<#
.SYNOPSIS
  Sets up the TV remote for mpv and mpv.net on this PC and on the TV, with a new random key each
  time. Run it again after the TV's address changed. -Undo takes everything back.
.EXAMPLE
  .\setup.bat -Tv 192.168.1.42
.EXAMPLE
  .\setup.bat -Undo
#>
param(
    [string]$Tv = "",
    # Only for a portable player: its portable_config folder.
    [string]$ConfigDir = "",
    [switch]$Undo
)
$ErrorActionPreference = "Stop"
$Pkg = "tv.cleartv.home"
$Media = "/sdcard/Android/media/$Pkg"
$MinCode = 43

function Write-Info($text) { Write-Host "  $text" }

function Stop-Setup($text) {
    Write-Host "  ERROR: $text" -ForegroundColor Red
    exit 1
}

function Find-Adb {
    $cmd = Get-Command adb.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($cmd) { return $cmd.Source }
    foreach ($p in "C:\platform-tools\adb.exe", "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe",
            "$env:LOCALAPPDATA\Microsoft\WinGet\Links\adb.exe") {
        if (Test-Path -LiteralPath $p) { return $p }
    }
    $packages = Join-Path $env:LOCALAPPDATA "Microsoft\WinGet\Packages"
    if (Test-Path -LiteralPath $packages) {
        $found = Get-ChildItem -LiteralPath $packages -Recurse -Filter adb.exe -ErrorAction SilentlyContinue |
            Select-Object -First 1
        if ($found) { return $found.FullName }
    }
    return $null
}

function Invoke-Adb([string[]]$List) {
    $prev = $ErrorActionPreference
    $ErrorActionPreference = "Continue" # adb writes notes to stderr
    try { $out = & $script:Adb @List 2>&1 } finally { $ErrorActionPreference = $prev }
    return (@($out) | Where-Object { $null -ne $_ } | ForEach-Object { "$_" }) -join "`n"
}

function Invoke-Dev([string]$Command) {
    return (Invoke-Adb @("-s", $script:Serial, "shell", $Command)).Replace("`r", "").Trim()
}

# The TV takes the file in when the home screen comes up, and deletes it because of pc_key.
function Send-Settings([string[]]$Lines) {
    $temp = Join-Path ([IO.Path]::GetTempPath()) ("cleartv-" + [Guid]::NewGuid().ToString("N"))
    try {
        [IO.File]::WriteAllText($temp, ($Lines -join "`n") + "`n", [Text.Encoding]::ASCII)
        Invoke-Dev "mkdir -p $Media" | Out-Null
        $sent = Invoke-Adb @("-s", $script:Serial, "push", $temp, "$Media/home.conf")
        if ($LASTEXITCODE -ne 0) { Stop-Setup "The settings could not be copied to the TV: $sent" }
    } finally {
        Remove-Item -LiteralPath $temp -ErrorAction SilentlyContinue
    }
    Invoke-Dev "input keyevent KEYCODE_WAKEUP" | Out-Null
    for ($i = 0; $i -lt 20; $i++) {
        if ($i % 10 -eq 0) {
            Invoke-Dev "am start -a android.intent.action.MAIN -c android.intent.category.HOME -n $Pkg/.Home" | Out-Null
        }
        Start-Sleep -Seconds 1
        if ((Invoke-Dev "if [ -f $Media/home.conf ]; then echo there; else echo gone; fi") -eq "gone") { return }
    }
    Invoke-Dev "rm -f $Media/home.conf" | Out-Null
    Stop-Setup "clearTV did not take the settings in. Press HOME on the remote, then run this again."
}

Write-Host ""
Write-Host "  clearTV: TV remote for mpv and mpv.net" -ForegroundColor Cyan

$places = @()
if ($ConfigDir) {
    if (-not (Test-Path -LiteralPath $ConfigDir -PathType Container)) { Stop-Setup "There is no folder $ConfigDir" }
    $places += (Resolve-Path -LiteralPath $ConfigDir).ProviderPath
} else {
    foreach ($name in "mpv.net", "mpv") {
        $p = Join-Path $env:APPDATA $name
        if (Test-Path -LiteralPath $p -PathType Container) { $places += $p }
    }
}
if (-not $places -and -not $Undo) {
    Stop-Setup "No mpv or mpv.net settings found in $env:APPDATA. Start the player once, or name its folder with -ConfigDir."
}

$known = ""
foreach ($p in $places) {
    $conf = Join-Path $p "cleartv\cleartv.conf"
    if (-not $known -and (Test-Path -LiteralPath $conf)) {
        foreach ($l in Get-Content -LiteralPath $conf) { if ($l -match '^\s*tv\s*=\s*(\S+)') { $known = $Matches[1] } }
    }
}
# This PC first: that part works without the TV.
if ($Undo) {
    foreach ($p in $places) {
        foreach ($f in "scripts\cleartv.lua", "cleartv\cleartv-remote.ps1", "cleartv\cleartv.conf") {
            $file = Join-Path $p $f
            if (Test-Path -LiteralPath $file) { Remove-Item -LiteralPath $file }
        }
        $own = Join-Path $p "cleartv"
        if ((Test-Path -LiteralPath $own) -and -not (Get-ChildItem -LiteralPath $own -Force)) { Remove-Item -LiteralPath $own }
    }
    Write-Host "  Removed from this PC." -ForegroundColor Green
    if (-not $Tv -and -not $known) {
        Write-Info "To remove it from the TV as well: setup.bat -Undo -Tv <its IP address>"
        exit 0
    }
    if (-not $Tv) { $Tv = $known }
}

if (-not $Tv) {
    if ($known) { $hint = " [$known]" } else { $hint = " (Settings > My Fire TV > About > Network)" }
    $Tv = (Read-Host "  IP address of the TV$hint").Trim()
    if (-not $Tv) { $Tv = $known }
}
$Tv = $Tv -replace ':\d+$', ''
if ($Tv -notmatch '^[A-Za-z0-9][A-Za-z0-9.-]*$') { Stop-Setup "'$Tv' is not an address." }

$script:Adb = Find-Adb
if (-not $script:Adb) { Stop-Setup "adb was not found. install.bat in the folder above can install it." }
$script:Serial = "${Tv}:5555"
Write-Info "Connecting to $Tv (if the TV asks, choose 'Always allow')"
$said = Invoke-Adb @("connect", $script:Serial)
if ($said -match 'cannot|failed to connect|refused|timed out') {
    Stop-Setup "$said. Is the TV on, and ADB debugging enabled in its Developer Options?"
}
if ((Invoke-Adb @("-s", $script:Serial, "get-state")).Trim() -ne "device") {
    # A prompt that was dismissed before comes again only on a new connection.
    Invoke-Adb @("disconnect", $script:Serial) | Out-Null
    Invoke-Adb @("connect", $script:Serial) | Out-Null
}
$state = ""
for ($i = 0; $i -lt 30 -and $state -ne "device"; $i++) {
    if ($i) { Start-Sleep -Seconds 1 }
    $state = (Invoke-Adb @("-s", $script:Serial, "get-state")).Trim()
}
if ($state -match 'unauthorized') { Stop-Setup "The TV did not allow the connection. Run this again and choose 'Always allow' on the TV." }
if ($state -ne "device") { Stop-Setup "No connection to the TV. Is it on, and ADB debugging enabled in its Developer Options?" }

if ((Invoke-Dev "dumpsys package $Pkg | grep -m1 versionCode=") -notmatch 'versionCode=(\d+)') {
    Stop-Setup "clearTV is not installed on this TV."
}
if ([int]$Matches[1] -lt $MinCode) { Stop-Setup "This needs clearTV 4.2.0 or newer on the TV. Update it first." }

$now = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
if ($Undo) {
    Send-Settings @("pc_remote=off", "pc_key=", "pc.at=$now")
    Write-Host "  Removed from the TV." -ForegroundColor Green
    exit 0
}

$raw = New-Object byte[] 32
$random = [Security.Cryptography.RandomNumberGenerator]::Create()
$random.GetBytes($raw)
$random.Dispose()
$key = [BitConverter]::ToString($raw).Replace("-", "").ToLowerInvariant()

Send-Settings @("pc_remote=on", "pc_key=$key", "pc.at=$now")
Write-Info "TV: set up, switch: Options > Inputs > Remote controls the PC"
foreach ($p in $places) {
    foreach ($d in "scripts", "cleartv") { New-Item -ItemType Directory -Force -Path (Join-Path $p $d) | Out-Null }
    $lua = Join-Path $p "scripts\cleartv.lua"
    $helper = Join-Path $p "cleartv\cleartv-remote.ps1"
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot "cleartv.lua") -Destination $lua -Force
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot "cleartv-remote.ps1") -Destination $helper -Force
    # A downloaded copy carries a mark that keeps PowerShell from running it.
    Unblock-File -LiteralPath $lua, $helper
    [IO.File]::WriteAllText((Join-Path $p "cleartv\cleartv.conf"), "tv=$Tv`nkey=$key`n", [Text.Encoding]::ASCII)
    Write-Info "PC: $p"
}
Write-Host "  Done. Restart the player, then open its HDMI input in clearTV." -ForegroundColor Green
Write-Info "Give the TV a fixed address in your router, or run this again when it changes."
