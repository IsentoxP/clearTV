<div align="center">

<img src="docs/images/hero.webp" alt="clearTV: a calm Liquid Glass home screen for Fire TV" width="100%">

<br><br>

<p>
  <a href="https://github.com/IsentoxP/clearTV/releases/latest"><img src="https://img.shields.io/github/v/release/IsentoxP/clearTV?style=flat-square&label=Release&color=4e6b8a&labelColor=131b26" alt="Latest release"></a>
  <a href="https://github.com/IsentoxP/clearTV/actions/workflows/build.yml"><img src="https://img.shields.io/github/actions/workflow/status/IsentoxP/clearTV/build.yml?style=flat-square&label=Build&labelColor=131b26" alt="Build"></a>
  <img src="https://img.shields.io/badge/Fire%20OS-7%E2%80%938-3e5875?style=flat-square&labelColor=131b26" alt="Fire OS 7 and 8">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-49627d?style=flat-square&labelColor=131b26" alt="GPL-3.0 license"></a>
</p>

**Your apps, your inputs, a clock and the weather. Nothing else.**<br>
No ads, no account, no tracking, no root. About 0.3 MB, and everything can be undone.

<p>
  <a href="#installation"><b>Install</b></a> &nbsp;·&nbsp;
  <a href="#features">Features</a> &nbsp;·&nbsp;
  <a href="#customization">Customization</a> &nbsp;·&nbsp;
  <a href="#documentation">Documentation</a>
</p>

<br>

<img src="docs/images/film.webp" alt="Animation: a TV in a dark living room shows a home screen full of ads. One press of Home and the ads shatter like glass. Behind them is clearTV: glass dock, folders, quick settings and changing pictures. In the end the pieces fly back together, because everything can be undone." width="100%">

</div>

## Pick a picture, the glass follows

<img src="docs/images/scenes.webp" alt="Nine of the built-in pictures: Horizon, Prism, Paper, Capsules, Waves, Fan, Ribbon, Northern lights, Rings" width="100%">

Dock, clock and focus lens bend the picture behind them, and the app tiles are clear glass as well, so it shows through them. Let the picture change by time of day or get a new one daily, use your own photos, or go pure black for OLED.

---

## Features

<img src="docs/images/details.webp" alt="Quick settings, an open folder, the weather window with an hourly curve and four days, and the screensaver with a glass clock" width="100%">

| | |
|---|---|
| **Liquid Glass** | Frosted, refracting panes, lens and clock, computed on the CPU because Fire OS 8 offers apps no GPU blur |
| **13 built-in pictures** | With a full-screen live preview. All of them are painted on the TV itself, so the whole app is about 0.3 MB |
| **One look for all apps** | Optional white logos on tiles of clear glass, or the original artwork and icon packs |
| **Clock where you like it** | Above the apps, top left or centered |
| **Weather** | Hourly curve, four days, sunrise and sunset from [Open-Meteo](https://open-meteo.com), in °C or °F. Off until you choose a city |
| **Screensaver** | Glass clock, date and weather; cover and a turning record while music plays; pure black and burn-in protection for OLED |
| **Evening mode** | A warm, dim veil from 21:30 |
| **Folders** | Optional: group apps in a glass folder, or show each group as its own row |
| **Now playing** | Optional: a small glass card with ⏮ ⏯ ⏭ while music or a video plays in the background |
| **Quick settings** | Network, Bluetooth, volume, evening mode and screensaver behind the gear |
| **Inputs** | HDMI and Live TV right on the home screen |
| **Remote for your PC** | Optional: pause, seek and skip in mpv or mpv.net on a Windows PC behind HDMI with the TV remote. See [pc/README.md](pc/README.md) |
| **HOME button** | Opens clearTV instead of Amazon's home. The guard behind it is a separate process of about 10 MB that never reads screen content |

The optional **full setup** also quiets the system underneath:

| | |
|---|---|
| **Debloat** | Switches off Amazon's ad, tracking and telemetry packages. Nothing is uninstalled, your streaming apps stay untouched |
| **On-device DNS filter** | `personalDNSfilter` blocks ad, telemetry and update servers on the TV itself, in any network |
| **Privacy lockdown** | Turns off the advertising ID, ad personalization and usage diagnostics |
| **Daily check** | The shield on the home screen stays green while all of this is still in place |
| **Backup and restore** | Settings, wallpapers and package list in one command |

> [!TIP]
> **Everything can be undone:** `./scripts/restore.sh` for the whole system, `./launcher/install.sh --undo` for the home screen only, or `adb shell pm enable --user 0 <package>` for a single package.

<details>
<summary><b>How Liquid Glass runs at about 9 ms per frame on Android 11</b></summary>

<br>

Android got `RenderEffect` in version 12 and `RuntimeShader` in 13; Fire OS 8 is Android 11. So clearTV does the math itself:

- **Still panes** (dock, options, clock) are computed once, off the UI thread. Finished wallpapers, glass sources and logos are cached on disk, so the first frame after a cold start is complete.
- **The moving lens** is refracted at half resolution with lookup tables: about 1.3 ms of UI drawing, 9.5 ms per frame in total at 1080p.
- **Idle costs nothing:** once an animation has settled, no frames are drawn until you press a key or the minute changes.

</details>

---

## Installation

### 1. Enable ADB on your Fire TV

1. On your TV, open **Settings › My Fire TV › About**
2. Press **OK 7 times** on the device name to unlock Developer Options
3. Open **Developer Options** and enable **ADB Debugging**

### 2. Setup from Windows (Guided Installer)

Download or clone this repository and double-click **`install.bat`** (or run `.\install.bat` in PowerShell). It checks for `adb` (offering to install it via `winget`), connects to your Fire TV IP, and lets you choose between:

- **Launcher Only** — installs the Liquid Glass home screen and binds HOME directly from PowerShell (no Git Bash required)
- **Full Setup** — launches the interactive debloat + on-device DNS filter setup via Git Bash
- **PC Remote** — optional: control mpv or mpv.net on this PC with the TV remote ([pc/README.md](pc/README.md))
- **Undo / Verify / Keep ADB across reboots**

### 3. Setup from Command Line (Git Bash, WSL, macOS, or Linux)

```sh
adb connect <TV-IP>:5555

./scripts/configure.sh      # short interactive interview, writes cleartv.conf (stays local)
./scripts/preflight.sh      # dry run: shows what will change before touching anything
./scripts/all.sh            # confirms each step, reboots the TV twice
./scripts/verify.sh         # verifies everything — should report "all checks passed"
```

#### Launcher Only (Command Line)

If you only want the Liquid Glass home screen without debloat or DNS filtering:

```sh
./launcher/install.sh         # installs launcher/prebuilt/cleartv-home.apk and binds HOME
./launcher/install.sh --undo  # hands the HOME button back to Amazon
```

### 4. Install from an Android Phone (No PC)

You can set up clearTV from an Android phone on the same Wi-Fi network without a computer:

- **Launcher only (easiest):** Install **[atvTools](https://play.google.com/store/apps/details?id=dev.vodik7.atvtools)** or **[Bugjaeger](https://play.google.com/store/apps/details?id=eu.sisik.hackendebug)** on your phone, connect to `<TV-IP>:5555`, install `cleartv-home.apk` from [GitHub Releases](https://github.com/IsentoxP/clearTV/releases) (or sideload the APK via AFTVnews Downloader), and run these ADB shell commands to bind the HOME button:
  ```sh
  dumpsys deviceidle whitelist +tv.cleartv.home
  appops set tv.cleartv.home AUTO_START allow
  appops set tv.cleartv.home GET_USAGE_STATS allow
  settings put global alarm_manager_constants min_futurity=0
  settings put secure enabled_accessibility_services tv.cleartv.home/tv.cleartv.home.Guard
  settings put secure accessibility_enabled 1
  am start -a android.intent.action.MAIN -c android.intent.category.HOME -n tv.cleartv.home/.Home
  ```
  *(Sideloading the APK alone without ADB installs clearTV as a regular app, but ADB is required for HOME interception and system debloat.)*
- **Full setup (launcher + debloat + DNS filter):** Install **[Termux](https://f-droid.org/packages/com.termux/)** from F-Droid, run `pkg install git android-tools`, clone this repo, run `adb connect <TV-IP>:5555`, and run `./scripts/configure.sh && ./scripts/all.sh`.

### 5. Updating

**Options › Check for updates** asks GitHub once, when you press it, whether a newer release exists. clearTV never checks by itself and never downloads anything.

- **From a computer:** run `install.bat`, or `./launcher/install.sh --apk path/to/cleartv-home.apk`.
- **On the TV with [Obtainium](https://github.com/ImranR98/Obtainium):** add `https://github.com/IsentoxP/clearTV` as an app source. Grant the [ADB permission below](#technical--help) once first: with it, clearTV reconnects the HOME button by itself after such an update.

> [!IMPORTANT]
> Without that permission, a plain reinstall (`adb install -r`, Obtainium, a file manager) can leave the HOME guard disconnected until you run `install.bat` or `install.sh`.

### Other Android TVs (experimental)

The launcher alone also installs on Android TV and Google TV from Android 9: `./launcher/install.sh` or **Launcher Only** in `install.bat`. It finds the TV's own home screen instead of Amazon's, and `--undo` puts it back. This has not been tested on such a device yet, so [reports are welcome](docs/DEVICES.md#add-your-device). Debloat, lockdown and the DNS filter setup are for Fire OS only.

---

## Customization

### Directly on the TV

Open **Options** (top-right pill) with your remote: glass, accent color, picture, logos, tile size, layout, clock, weather, screensaver, language, inputs, child lock and more. All of them are listed in [launcher/README.md](launcher/README.md#options).

| Remote Button | Action |
|---|---|
| **OK** | Launch app, switch HDMI input, or open the forecast when on the weather row |
| **Hold OK** / **☰ Menu** | Move, rename, put in a folder, pick icon, hide tile, or open Android App Info |
| **OK on the gear** | Quick settings; hold OK for the TV's own settings |
| **Now playing card** | Previous, pause or play, next; OK on the title opens the app |
| **Up** | Jump to weather row, then Options, Settings, and Protection status |
| **Back** | Jump straight back to the first tile |
| **Hold HOME** | Amazon’s quick settings menu (stays untouched) |

### From your Computer

```sh
./scripts/weather.sh 51.51 -0.13              # set weather coordinates (lat, lon); --off clears it
./scripts/wallpaper.sh photo.jpg              # push custom wallpaper(s)
./scripts/backup.sh                           # save backup to backups/<date>/
./scripts/backup-restore.sh backups/<date>    # restore a previous backup
```

> [!NOTE]
> You can also set your weather city directly on the TV under **Options › Weather location**. Coordinates stay strictly local on the TV and are rounded to roughly **1 km** before querying Open-Meteo.

---

## Technical & Help

<details>
<summary><b>🔌 Keep network ADB enabled after reboots, and HOME after updates</b></summary>

<br>

Some Fire OS 8 builds disable ADB on every reboot. With this one-time permission grant, clearTV automatically turns ADB back on after boot, and reconnects the HOME button after an update that did not come through `install.sh`:

```sh
adb shell pm grant tv.cleartv.home android.permission.WRITE_SECURE_SETTINGS
```

To revoke it later, run the same command with `pm revoke`.

</details>

<details>
<summary><b>🎵 Turn on the Now playing card</b></summary>

<br>

Android tells an app what other apps are playing only with notification access, so the card stays off until you allow it once:

```sh
adb shell cmd notification allow_listener tv.cleartv.home/tv.cleartv.home.MediaAccess
```

`./launcher/install.sh --now-playing` does the same. clearTV reads no notifications: the service behind this access disconnects itself as soon as Android starts it. To take it back, use `disallow_listener` or `./launcher/install.sh --now-playing off`.

The card shows for apps that keep playing after you press HOME, as most music apps do. Many video apps pause then, so there is nothing to show.

</details>

<details>
<summary><b>🛠️ Build the APK from source (no Android SDK needed)</b></summary>

<br>

The APK compiles with zero external dependencies using standard Ubuntu 24.04 packages (or WSL on Windows):

```sh
bash glass-tools/setup.sh        # one-time: install build tools and patch android.jar
bash glass-tools/build-apk.sh    # builds launcher/prebuilt/cleartv-home.apk
```

Every commit is also built automatically in [GitHub Actions](.github/workflows/build.yml) on Ubuntu 24.04 with SHA-256 checksums and permission inspection. See [launcher/README.md](launcher/README.md#building-from-source) for keystore setup and versioning details.

</details>

<details>
<summary><b>📁 Project layout</b></summary>

<br>

| Folder | Contents |
|---|---|
| `launcher/` | The home screen app (pure Java, Android Views, zero libraries) — see [launcher/README.md](launcher/README.md) |
| `glass-tools/` | SDK-free APK build scripts |
| `scripts/` | Debloat, on-device DNS filter, privacy lockdown, `verify.sh`, `restore.sh`, backup & restore |
| `pc/` | Optional: TV remote for mpv and mpv.net on a Windows PC, see [pc/README.md](pc/README.md) |
| `data/` | Package and blocklists; `never-disable.txt` protects essential TV functionality |
| `docs/` | Architecture, [FAQ](docs/FAQ.md), [Troubleshooting](docs/TROUBLESHOOTING.md), and screenshots |

</details>

<details>
<summary><b>🩺 Troubleshooting</b></summary>

<br>

Run `./scripts/verify.sh` first — every `FAIL` line points straight to the cause.

| Symptom | Fix |
|---|---|
| Amazon’s home screen returns or flashes for 5 s | `./scripts/launcher.sh -y` |
| `verify.sh` reports `enabled again` | An Amazon update re-enabled packages: `./scripts/debloat.sh -y` |
| `verify.sh` reports `data-saver off` | `./scripts/lockdown.sh -y` |
| Filter is running but nothing is blocked | Reboot the TV |
| An app stops working | Remove its host from `data/blocklists/extra-hosts.txt` (or add to `allow-hosts.txt`), then `./scripts/dnsfilter.sh -y` |
| “Remote cannot be detected” overlay stuck | `adb shell pm enable --user 0 com.amazon.vizzini`, then reboot |
| Re-enable a disabled app | `adb shell pm enable --user 0 <package>` |
| Full revert to stock Fire OS (no factory reset) | `./scripts/restore.sh -y` |

> [!WARNING]
> **Never run `am force-stop` on `dnsfilter.android` or `tv.cleartv.home`:** Force-stopping stops the DNS filter until reboot and unbinds the HOME guard. See [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md) for full recovery steps.

</details>

---

## Documentation

| Document | Topic |
|---|---|
| [launcher/README.md](launcher/README.md) | All launcher options, `home.conf`, Art Mode, Library banner, icon packs & building from source |
| [docs/HOW-IT-WORKS.md](docs/HOW-IT-WORKS.md) | How the five no-root layers work together |
| [docs/FAQ.md](docs/FAQ.md) | Frequently asked questions on safety, apps, and day-to-day use |
| [docs/DEVICES.md](docs/DEVICES.md) | Tested devices, and how to report yours |
| [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md) | Detailed diagnostics and recovery steps |
| [docs/YOUTUBE.md](docs/YOUTUBE.md) | Ad-free YouTube without Shorts on Fire TV (SmartTube) |
| [docs/WHY-NOT-REPLACE-OS.md](docs/WHY-NOT-REPLACE-OS.md) | Why Fire OS cannot simply be replaced with a custom ROM |

---

## Credits

clearTV builds on the no-root Fire TV debloat, DNS filtering, and launcher architecture pioneered by **[dumbTV](https://github.com/humblemuzzu/dumbtv)** (MIT; original copyright notice preserved in [NOTICE](NOTICE)). On top of that foundation, clearTV has its own launcher with CPU-rendered glass, painted pictures, weather and a screensaver, plus a daily check, backups and guided setup.

Using your Fire TV alongside a multi-monitor Windows PC? See **[AutoTVSwitch](https://github.com/IsentoxP/AutoTVSwitch)** — a companion Windows tray app that automatically switches between your desktop monitors and TV when you pick the PC’s HDMI input.

<div align="center">

<br>

<sub>
  Released under the <a href="LICENSE">GPL-3.0 License</a> &nbsp;·&nbsp;
  Third-party &amp; MIT notices in <a href="NOTICE">NOTICE</a> &nbsp;·&nbsp;
  <b>Inter</b> font under <a href="launcher/assets/fonts/OFL.txt">SIL OFL</a> &nbsp;·&nbsp;
  Weather data by <a href="https://open-meteo.com">Open-Meteo</a> (CC BY 4.0)
</sub>

</div>
