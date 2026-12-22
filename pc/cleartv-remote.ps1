# Passes the TV remote's keys from clearTV to mpv. cleartv.lua starts it; it ends with the player.
# It connects to the TV (no open port here), checks every line's code and knows only the words
# below: nothing the TV sends is ever run or handed on as text. The steps are in PcRemote.java.
param([Parameter(Mandatory)][string]$Pipe, [string]$Config)
$ErrorActionPreference = 'Stop'
# Not a default above: Windows PowerShell 5.1 does not know the folder yet there.
if (-not $Config) { $Config = Join-Path $PSScriptRoot "cleartv.conf" }

$Port = 47815
$Words = @{
    toggle   = @('["osd-msg","cycle","pause"]', '["show-progress"]')
    play     = @('["set_property","pause",false]', '["show-progress"]')
    pause    = @('["set_property","pause",true]', '["show-progress"]')
    back     = @('["osd-msg-bar","seek",-10,"relative+exact"]')
    forward  = @('["osd-msg-bar","seek",10,"relative+exact"]')
    rewind   = @('["osd-msg-bar","seek",-60,"relative+exact"]')
    skip     = @('["osd-msg-bar","seek",60,"relative+exact"]')
    # cleartv.lua answers these two
    next     = @('["script-message","cleartv-step","next"]')
    previous = @('["script-message","cleartv-step","previous"]')
    ping     = @()
}

$ascii = [Text.Encoding]::ASCII
$hmac = New-Object Security.Cryptography.HMACSHA256

# Read again before every connection: the setup may have run while the player is open.
function Read-Settings {
    if (-not (Test-Path -LiteralPath $Config)) { exit 0 } # removed
    $script:set = @{}
    foreach ($l in Get-Content -LiteralPath $Config -ErrorAction SilentlyContinue) {
        if ($l -match '^\s*(tv|key)\s*=\s*(\S+)\s*$') { $script:set[$Matches[1]] = $Matches[2] }
    }
    if (-not $script:set.tv -or $script:set.key -notmatch '^[0-9a-f]{64}$') { return $false }
    $hmac.Key = [byte[]](0..31 | ForEach-Object { [Convert]::ToByte($script:set.key.Substring($_ * 2, 2), 16) })
    return $true
}

function Get-Code([string]$text) {
    [BitConverter]::ToString($hmac.ComputeHash($ascii.GetBytes($text))).Replace('-', '').ToLowerInvariant()
}

# The next line from the TV, or $null when it is gone or silent. Ends the script with the player.
function Read-Tv($tv, [int]$ms) {
    $clock = [Diagnostics.Stopwatch]::StartNew()
    while ($true) {
        $at = $tv.Text.IndexOf("`n")
        if ($at -ge 0) {
            $line = $tv.Text.Substring(0, $at)
            $tv.Text = $tv.Text.Substring($at + 1)
            return $line
        }
        if ($tv.Text.Length -gt 1000) { return $null }
        if (-not $tv.Task) { $tv.Task = $tv.Stream.ReadAsync($tv.Buffer, 0, $tv.Buffer.Length) }
        $left = [int]($ms - $clock.ElapsedMilliseconds)
        if ($left -le 0) { return $null }
        $done = [Threading.Tasks.Task]::WaitAny(@($tv.Task, $player.Task), $left)
        if ($done -eq 1) { Read-Player }
        if ($done -ne 0) { continue }
        $n = if ($tv.Task.Status -eq 'RanToCompletion') { $tv.Task.Result } else { 0 }
        $tv.Task = $null
        if ($n -le 0) { return $null }
        $tv.Text += $ascii.GetString($tv.Buffer, 0, $n)
    }
}

# mpv's answers are of no interest, but must be taken off the pipe. No more of them: it has ended.
function Read-Player {
    if ($player.Task.Status -ne 'RanToCompletion' -or $player.Task.Result -le 0) { exit 0 }
    $player.Task = $player.Stream.ReadAsync($player.Buffer, 0, $player.Buffer.Length)
}

function Send-Player([string]$command) {
    $b = $ascii.GetBytes("{`"command`":$command}`n")
    try { $player.Stream.Write($b, 0, $b.Length); $player.Stream.Flush() } catch { exit 0 }
}

$stream = New-Object IO.Pipes.NamedPipeClientStream('.', $Pipe, 'InOut', 'Asynchronous')
$stream.Connect(10000)
$player = @{ Stream = $stream; Buffer = New-Object byte[] 4096; Task = $null }
$player.Task = $stream.ReadAsync($player.Buffer, 0, 4096)
Send-Player '["disable_event","all"]'

# Two players at once would take the TV from each other: the second waits for the first to end.
$turn = New-Object Threading.Mutex($false, 'Local\cleartv-remote')
while ($true) {
    try { if ($turn.WaitOne(0)) { break } } catch [Threading.AbandonedMutexException] { break }
    if ($player.Task.Wait(2000)) { Read-Player }
}

$random = [Security.Cryptography.RandomNumberGenerator]::Create()
while ($true) {
    $client = New-Object Net.Sockets.TcpClient
    try {
        $client.NoDelay = $true
        if ((Read-Settings) -and $client.ConnectAsync($set.tv, $Port).Wait(2500)) {
            $tv = @{ Stream = $client.GetStream(); Buffer = New-Object byte[] 512; Text = ''; Task = $null }
            $hello = Read-Tv $tv 4000
            if ($hello -cmatch '^cleartv 1 ([0-9a-f]{32})$') {
                $nonces = $Matches[1]
                $raw = New-Object byte[] 16
                $random.GetBytes($raw)
                $mine = [BitConverter]::ToString($raw).Replace('-', '').ToLowerInvariant()
                $nonces += $mine
                $b = $ascii.GetBytes("$mine $(Get-Code "pc$nonces")`n")
                $tv.Stream.Write($b, 0, $b.Length)
                if ((Read-Tv $tv 4000) -ceq "ok $(Get-Code "tv$nonces")") {
                    [long]$last = 0
                    # The TV pings every 10 seconds: longer silence means it was switched off.
                    while ($line = Read-Tv $tv 25000) {
                        if ($line -cnotmatch '^([0-9]{1,15}) ([a-z]{1,10}) ([0-9a-f]{64})$') { break }
                        $n, $word, $code = [long]$Matches[1], $Matches[2], $Matches[3]
                        if ($n -ne $last + 1 -or $code -cne (Get-Code "key$nonces$n $word")) { break }
                        $last = $n
                        $tv.Stream.WriteByte(46) # still here
                        foreach ($c in $Words[$word]) { Send-Player $c }
                    }
                }
            }
        }
    } catch [Net.Sockets.SocketException], [AggregateException], [IO.IOException], [ObjectDisposedException] {
        # TV off, or no input on screen: try again
    } catch [Management.Automation.MethodInvocationException] {
        # the same, wrapped by PowerShell
    } finally {
        $client.Close()
    }
    if ($player.Task.Wait(3000)) { Read-Player }
}
