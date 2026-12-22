# Troubleshooting

Start with `./scripts/verify.sh`. It checks the filter, the home screen and the
settings, and every `FAIL` line names what is wrong. Find that symptom below.

To put the TV back the way it was: `./scripts/restore.sh`.

**Contents:** [Home screen](#home-screen) · [Inputs](#inputs) · [DNS filter](#dns-filter) ·
[Packages and apps](#packages-and-apps) · [Updates](#updates) ·
[Fire OS 8](#fire-os-8) · [Testing like a remote](#testing-like-a-remote)

## Home screen

### Amazon's home screen came back

The launcher's HOME hook is an accessibility service, and it can be switched off
by an update, a settings reset, or a force-stop of the launcher (which every APK
update does). Check:

```sh
adb shell settings get secure enabled_accessibility_services   # empty = off
adb shell settings get secure accessibility_enabled             # 0 = off
```

Run `./scripts/launcher.sh -y`. It switches the service off and on again, which is
what makes Android bind it.

On Fire OS 8 this also happens when the TV runs out of memory, for example while
Prime Video plays HDR on a TV with 2 GB or less. Android 11 kills the launcher
along with other apps and then never binds a killed accessibility service again until
the setting changes; Fire OS 7 binds it again by itself. The same
`./scripts/launcher.sh -y` fixes it.

If it happened after pressing HOME twice in a row, update to 4.1.1 or later. That fix needs usage
access, which `install.sh` grants. After an update inside the app or with Obtainium, grant it once:

```sh
adb shell appops set tv.cleartv.home GET_USAGE_STATS allow
```

### `verify.sh` says the home hook is enabled but not bound

Enabled is a setting; bound means the service is actually running. `verify.sh`
reads `dumpsys accessibility` and only passes when "clearTV home button" is in the
current user's bound services. Run `./scripts/launcher.sh -y` (it also grants the
`AUTO_START` app-op on TVs like TCL that require it).

### `launcher.sh` says Fire OS did not bind the HOME guard

The service was switched on and Fire OS never started it. `launcher.sh` already
retries switching the service off and on up to three times before failing. Two
causes are known:

- **Parental controls.** Turn them off (Settings > Preferences > Parental Controls)
  and run `launcher.sh` again. With a PIN on app launch, `launcher.sh` can also stop
  on Amazon's PIN screen; enter the PIN and re-run.
- **A11yAuthorizer.** Some builds run only accessibility services Amazon trusts.
  `launcher.sh` says so when the log shows it; nothing on the adb side gets past it.

### Amazon's Network status screen has nothing highlighted

Settings > Network > your network > Network status opens with no button
highlighted, so Advanced and Run Speed Test cannot be reached. That screen
(`com.amazon.ssmsys`) asks Android for enabled accessibility services of any kind,
and while one is on it skips setting its first focus, assuming a screen reader.
The HOME guard is such a service, whatever type it declares. Turn it off, open the
screen, and turn it back on; a button that has focus keeps it:

```sh
adb shell settings put secure accessibility_enabled 0
# open Network status on the TV now
./scripts/launcher.sh -y
```

### Amazon's home shows for about five seconds before clearTV home

The `min_futurity=0` alarm setting was lost (an update or a settings reset). Check
with `adb shell settings get global alarm_manager_constants` (Fire OS 7 and 8), or
`adb shell device_config get alarm_manager min_futurity` on a Fire TV built on
Android 12 or later, then run `./scripts/launcher.sh -y`. With it set, HOME shows
about 0.3 s of black.

### Settings bounces back to the home screen

On Fire OS, `android.settings.SETTINGS` opens a stub that forwards to Amazon's
home, which the launcher then replaces. The launcher's Settings button already
avoids this. From adb, open settings with:

```sh
adb shell am start -a android.intent.action.MAIN -c android.intent.category.LEANBACK_SETTINGS
```

### A blank screen for about 15 seconds after boot

That is Android's `FallbackHome` while the system starts. Nothing is broken.

### HOME from an HDMI input takes about five seconds

On Fire TV Edition televisions Amazon's Live TV app holds the display while it
closes. Nothing outside that app can shorten it. Open inputs with the launcher's
own screen instead (Options › Open inputs with › Automatic or clearTV home): it
releases the picture about 0.4 s after HOME.

### An HDMI tile opens Live TV settings instead of the input

Amazon's Live TV app claims every input and then shows its settings or a channel
scan. Leave Options › Open inputs with at **Automatic** (the default), which uses
the launcher's own input screen when that happens.

### "Open inputs with: The TV's app" still opens the built-in screen

On some Fire TV Edition sets (confirmed on an Insignia AFTEAMR311),
`tv` and `auto` both fall back to the launcher's own input screen no matter
what, with no warning. This is not a bug to chase: `Input.intent()` decides
whether to hand off by checking whether any app resolves the standard Android
passthrough URI (`content://android.media.tv/passthrough/...`). On these sets
Amazon's own passthrough player never registers for that URI at all — it only
answers its own `tvinput://tunenow` scheme, gated behind the signature
permission `com.amazon.tv.permission.TUNE_INPUT`, which a sideloaded app can
never hold. There is nothing for the generic check to find, so it always falls
through, however `switch` is set.

Confirm with `adb shell cmd package query-activities --brief -a
android.intent.action.VIEW -d 'content://android.media.tv/passthrough/<input
id>'`: "No activities found" on a set like this means `tv` and `auto` cannot
work here. Set `switch=home` to stop asking and use the built-in screen on
purpose.

## Inputs

### The TV sleeps while something is playing on HDMI

Fire OS counts a passthrough input as no activity, so the screen-off timer runs
unless the input screen keeps the panel awake. clearTV home keeps the panel awake
while an input shows a picture and lets it sleep again on "No signal". If an input
reports "No signal" while something is playing, the TV's input service has not
locked the port yet; on MediaTek sets that shows as
`HdmiInputService: checkVideoAvaliable: no signal` in logcat.

### The screen goes off after five minutes on any input

That is the screen-off timeout, a TV setting: Settings > Preferences > Screen
Saver > Screen Off. Over adb it is `settings get system screen_off_timeout`,
in milliseconds.

## DNS filter

### Nothing is blocked, but a `tun` interface is up

The filter app was force-stopped, or its data was cleared. After
`am force-stop dnsfilter.android` the VPN comes back but DNS no longer goes through
it. A reboot fixes it; restarting the app does not. Never force-stop it by hand.
`dnsfilter.sh` may stop it once during setup, before it replaces the app's files,
and reboots straight after (or, when it ends at its manual step, tells you to); if
that run was cut short, reboot the TV or run `./scripts/dnsfilter.sh` again.

### Nothing is blocked after a reboot

Check `adb shell settings get secure always_on_vpn_app`. At least one Fire OS 7
build sometimes forgets this setting at boot; the app's
own boot start brings the filter up instead. `verify.sh` accepts a running `tunN`
interface in that case. The number changes between boots (`tun0`, then `tun1`).

If the setting is there and a tunnel is up, yet DNS still goes around it, the
always-on VPN and the app's own boot start may be racing. Either can be switched
off in `cleartv.conf`, then run `./scripts/dnsfilter.sh` again:

- `FILTER_ALWAYS_ON=0` leaves the start to the app's own boot receiver (clearTV
  home still wakes it if it dies).
- `FILTER_AUTOSTART=0` leaves the start to the always-on VPN.

Not both: with both off nothing starts the filter, and the script refuses it.

### Blocked hosts resolve again after an app crashed or the TV ran out of memory

Android does not restart a VPN whose app was killed. clearTV home wakes
personalDNSfilter automatically (without showing it) whenever the home screen
opens and every 15 minutes. Without clearTV home, or with `FILTER_AUTOSTART=0`,
reboot the TV or open personalDNSfilter once:

```sh
adb shell am start -n dnsfilter.android/.DNSProxyActivity
```

Never force-stop it; see above.

### Use resolvers other than the router

`DNS_UPSTREAM` in `cleartv.conf` is a space-separated list of resolver IPs, asked
on port 53 over UDP (DNS over TLS or HTTPS is not supported). The filter still
blocks its own list, and forwards everything else to those resolvers instead of
the router. On Fire OS 8 it reaches the app through the `adb restore` setup or the
typed config (see "Fire OS 8" below), not through the manual fallback.

```sh
./scripts/configure.sh --dns-upstream "76.76.2.45 76.76.10.45"
./scripts/dnsfilter.sh
```

To go back to the router, run `./scripts/configure.sh --dns-upstream ""`, then
`./scripts/dnsfilter.sh`. Running `configure.sh` without the flag keeps a saved
list. A resolver that serves its own blocklist also blocks names clearTV's list
leaves alone, and taking a host out of `extra-hosts.txt` does not bring those
back.


### Blocked hosts are blocked, but nothing else resolves

Apps that reach a server by its local address (Plex, Channels DVR) keep working,
while YouTube and anything else that needs a name says it cannot connect. On the
TV, `ping www.youtube.com` answers `unknown host`, and `dnsfilter.sh` prints
`NO ANSWER from ...` in its self-test. The filter answers its own list itself and
forwards everything else to the router, and the router is not answering the TV.

Seen on an Android 14 Fire TV (AFTCU9343B) on an IoT Wi-Fi that hands out a Pi-hole on another
subnet as its only resolver and drops DNS to the gateway. Check what the network
hands out:

```sh
adb shell dumpsys connectivity | grep -o 'DnsAddresses: \[[^]]*\]'
```

If that is not the gateway, point the filter at it (see "Use resolvers other than
the router" above) and run `./scripts/dnsfilter.sh` again:

```sh
./scripts/configure.sh --dns-upstream <resolver-ip>    # the address from DnsAddresses
./scripts/dnsfilter.sh
```

### The filter stopped working after the TV changed network

The config pins `detectDNS = false`, an explicit `fallbackDNS` and
`routeIPs = <gateway>`, plus the DNS servers the TV reported at setup. If the TV
moved to a network with a different router, run `./scripts/dnsfilter.sh` again so
those point at the new one.

### The block list is nearly empty

The app wrote its own empty list over the pushed one: a 234-byte or 84-byte file
with only a header. `dnsfilter.sh` prevents both cases (it empties
`previousAutoUpdateURL`, writes `FILTERHOSTS.TXT.DLD_CNT` and grants the storage
permission the Fire OS 8 import needs). Run it again.

### `dnsfilter.sh` says the tracker list does not look right

The HaGeZi download came back as something other than a list of domains (a
captive portal's sign-in page, a CDN error) or with fewer than 50 entries. The
script stops before touching the TV, so the filter keeps its previous list. Run it
again once the network is working; behind a sign-in page, sign in first.

### Edits to the block list did nothing

The app rebuilds its index only at boot. Change `data/blocklists/extra-hosts.txt`
and run `./scripts/dnsfilter.sh`; it pushes the list, marks the index outdated and
reboots. The app's own `additionalHosts.txt` is ignored on Fire OS 7.

### A streaming app stopped working

A host it needs is blocked. Remove that exact host from
`data/blocklists/extra-hosts.txt` (or add it to `data/blocklists/allow-hosts.txt`
if it came from the HaGeZi feed) and run `./scripts/dnsfilter.sh`. Prime Video
needs its video CDN and Amazon's push service: keep `PRIME=1` (the default) so
both stay reachable.

### The clock is wrong on Fire OS 8

Some Fire OS 8 devices that lose power when the TV turns off boot with the clock
behind and cannot sync it through the filter.

`SYSTEM_DNS=1` in `cleartv.conf` (`./scripts/configure.sh --system-dns 1`, then
`./scripts/dnsfilter.sh -y`) lets system apps bypass the filter so the clock syncs.
Every app running as the system user then bypasses it too, so it is off by default.
Fire OS 7 sets its clock through the filter, and the setting is ignored there.

On other Android-based TVs that read `ntp_server`, a time server given by address
avoids the bypass, since it needs no lookup:
`adb shell settings put global ntp_server <address>`, for example a time server on
your own network. Not the router's address: the filter routes that into its tunnel,
which only carries DNS. `adb shell settings delete global ntp_server` undoes it.

If Private DNS is on (`adb shell settings get global private_dns_mode` says
`hostname`), a clock that starts behind the server's certificate stops every lookup,
the time sync's included: `adb shell settings put global private_dns_mode off`.

### The VPN consent box is stuck on screen

It is phone-sized on TVs and ignores the remote. `dnsfilter.sh` pre-approves it
with `appops set dnsfilter.android ACTIVATE_VPN allow`, so it should never show.
If it does, run the script again.

## Packages and apps

### "Unable to Detect Your Remote" covers everything

`com.amazon.vizzini` was disabled. It is a persistent system app that draws that
window while disabled, and taps cannot dismiss it. It is on `never-disable.txt`.

```sh
adb shell pm enable --user 0 com.amazon.vizzini
adb reboot
```

### Prime Video does not open

`com.amazon.firebat` is Prime Video despite the name; it is on `never-disable.txt`.
If it was disabled earlier, `verify.sh` warns and `./scripts/debloat.sh -y` turns it
back on. Also check that `PRIME=1` is set in `cleartv.conf`.

### The Fire TV phone app will not connect

`com.amazon.storm.lightning.tutorial` holds the PIN pairing screen and is on
`never-disable.txt`. If it was disabled earlier, bring it back with
`adb shell pm enable --user 0 com.amazon.storm.lightning.tutorial`.

### A package I disabled is still running

Persistent system apps keep their process after `pm disable-user`, and
`am force-stop` does not end it. `debloat.sh` has a second pass for these: it
takes away their background work, and their background data on metered networks.
On Wi-Fi and Ethernet the DNS filter is what blocks their uploads.

### `debloat.sh` reports `PROTECTED`

Amazon refuses to let the shell disable that package. Which packages are protected
changes between builds. Add it to `data/fireos/protected.txt`; `lockdown.sh` takes
away its background work and data, and the DNS filter blocks its servers.

### Some packages come back after a reboot

`com.amazon.dummy.settings` and `com.android.traceur` re-enable themselves on some
builds. Run `./scripts/debloat.sh` again; it is safe to repeat. (Never disable
`com.amazon.vizzini` — see above.)

## Updates

### An Amazon update undid the cleanup

Updates re-enable packages and reset settings. `verify.sh` names both: a `warn
packages` line lists cleanup packages that are on again, and a `warn settings` line
lists ad-tracking and usage settings back at Amazon's values. `./scripts/debloat.sh -y`
puts them back. The updater itself is protected, so
the DNS filter is what keeps updates away: it blocks `softwareupdates.amazon.com`
and the download servers. If you turned the filter off or factory-reset the TV,
run `./scripts/all.sh` again.

To install an update on purpose: `./scripts/restore.sh`, let the TV update, then
run `./scripts/all.sh`.

## Fire OS 8

- **How the filter is set up.** adb cannot write personalDNSfilter's folder on
  Android 11, so `dnsfilter.sh` hands the config and list over with `adb restore`:
  Android clears the app's data and unpacks the files as the app. The TV shows
  "Restore my data?" and the script answers it with remote keys; if that fails,
  press RESTORE MY DATA yourself within a minute. A TV with a backup password
  set wants it typed into that screen.
- **"this TV's backup service is off".** Some builds leave Android's backup
  service out or inactive (`adb shell dumpsys backup | head -1` prints `Inactive`
  or `Can't find service`), and then `adb restore` does nothing. Only a system app
  can switch it on. The script then puts the list in
  `/sdcard/Android/media/dnsfilter.android/` and types the settings into the app's
  own editor (Advanced settings > Edit configuration file), moving through the app
  with TAB and OK as a remote would, then presses the app's RESTART and waits for
  it to load the list. Leave the remote alone while it types; it takes about two
  minutes.
- **Nothing is blocked after `dnsfilter.sh`.** Reboot once and run `verify.sh`.
  If neither way in worked, the script stops at one manual step instead:
  in personalDNSfilter tick Advanced settings, then Configure filter update,
  untick every list, press the edit button on the last row (named `<new>`), set
  the URL to
  `file:///storage/emulated/0/Android/media/dnsfilter.android/cleartv-blocklist.txt`
  (three slashes), tick Active, OK, then untick Configure filter update (or press
  BACK) and reboot. The app saves the table only on that untick or BACK: HOME or a
  reboot straight after OK loses the edits. There is no add button: the `<new>` row
  is how an entry is added.
- **The app's screen will not move with the remote.** It is a phone layout
  letterboxed on the TV, and on some TVs it ignores `input tap` too. TAB moves
  through every control in a fixed order: `adb shell input keyevent KEYCODE_TAB`
  until `adb shell uiautomator dump` shows `focused="true"` on the one you want,
  then `KEYCODE_DPAD_CENTER` presses it, and `adb shell input text` types into a
  focused field.
- **The on-screen keyboard swallows keys** while a text field is focused. Batch
  deletes into one call (`input keyevent 67 67 67`), and close the keyboard with
  BACK before moving to another control.
- **The launcher's own folder is closed to adb too:** push `home.conf` and
  wallpapers to `/sdcard/Android/media/tv.cleartv.home/` instead (see
  [launcher/README.md](../launcher/README.md#settings-file-homeconf)).
- **ADB is off after a reboot.** Some Fire OS 8 TVs disable ADB on every boot.
  Grant clearTV home the optional permission once so `Adb.java` turns it back on
  automatically:
  `adb shell pm grant tv.cleartv.home android.permission.WRITE_SECURE_SETTINGS`.
  Without it, toggle ADB debugging off and on in Developer Options when a script
  reports connection refused.

## Testing like a remote

`adb shell input keyevent HOME` skips accessibility filters, so it proves nothing
about the real remote. Write to the remote's input device instead (find `N` with
`getevent -pl`):

```sh
adb shell sendevent /dev/input/eventN 1 172 1
adb shell sendevent /dev/input/eventN 0 0 0
adb shell sendevent /dev/input/eventN 1 172 0
adb shell sendevent /dev/input/eventN 0 0 0
```
