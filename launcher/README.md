# clearTV home

A calm Fire TV home screen inspired by iOS “Liquid Glass”: your apps, HDMI inputs,
a large glass clock, and the weather — nothing else.

- **Around 0.3 MB.** Pure Java with standard Android Views and zero third-party libraries.
  The frosted glass and refraction are computed on the CPU (`Glass.java`) because Android 11
  does not expose GPU `RenderEffect` to apps.
- **Network access only for weather, update checks you start and, if you set it up, the PC remote.** Weather needs a location first
  (**Options › Weather location** or `./scripts/weather.sh <lat> <lon>`), rounded to ~1 km,
  and is fetched from Open-Meteo while the home screen is in the foreground.
  **Options › Check for updates** sends one request to the GitHub API per press.
  **Remote controls the PC** is off until you set it up; then clearTV listens on port 47815 in your home network, only while an
  HDMI input is on screen (see [pc/README.md](../pc/README.md)).
- **Seven permissions:** `RECEIVE_BOOT_COMPLETED` (restarts personalDNSfilter if Android kills it),
  `INTERNET` (weather, update check, PC remote), `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` and `BLUETOOTH` (quick settings show
  the connection and the connected devices; clearTV switches neither off), `PACKAGE_USAGE_STATS` (granted by `install.sh`; the HOME guard
  asks which screen came up last when clearTV leaves the front, nothing is stored), and optional `WRITE_SECURE_SETTINGS` (granted
  manually via `adb` only, re-enables ADB after reboot and rebinds the HOME guard after an update).
  Verify with `aapt2 dump permissions cleartv-home.apk`.
- **Notification access is optional** and only for the Now playing card. No notification is read.
- **No ads, no recommendations, no accounts, no analytics, no automatic update checks.**
- Supports Fire OS 7 and 8; built and tested on Fire OS 8 (Android 11). Other Android TVs
  (Android 9 and later) are experimental and untested.

## Installing

```sh
adb connect <tv-ip>:5555
./launcher/install.sh --apk <path/to/cleartv-home.apk>   # or omit --apk for prebuilt/cleartv-home.apk
```

`install.sh` installs the APK, binds the HOME guard (`Guard`), sets `min_futurity=0`, and
configures battery whitelist and autostart (`WRITE_SECURE_SETTINGS` stays opt-in via manual
`adb shell pm grant`). A raw `adb install -r` (or Obtainium) restarts the accessibility guard, which then brings clearTV
home back if it was in front. Where the TV leaves the guard off, `Rebind` reconnects it after about
10 s with `WRITE_SECURE_SETTINGS` granted; without that, run `install.sh`.
To return to the TV’s own home screen: `./launcher/install.sh --undo`.
To allow the Now playing card: `./launcher/install.sh --now-playing` (`--now-playing off` takes it back).

## Controls

| Remote | Action |
|---|---|
| OK | Launch app, switch input, or open the forecast (next hours, four days, sunrise and sunset) on the weather row |
| Hold OK or ☰ Menu | Move, Rename, Add to folder, Icon (with an icon pack), Hide, App info; on a folder: Move, Choose apps, Rename, Dissolve |
| Now playing card | ⏮ ⏯ ⏭ control the music; OK on the title opens the app |
| Screensaver with music | ◀ ▶ previous and next title, OK pause or play; the music and volume keys work too. Any other key ends it |
| While moving | ◀ ▶ moves the tile, ▲ ▼ moves rows in Grid mode, any other key drops it |
| Up | Weather row, then Options, Settings, and Protection status |
| Back | Jump to the first tile |
| With child lock on: hold ☰ Menu 3 s | Open Options |
| Hold HOME | Amazon’s quick menu (unchanged) |

The gear icon opens the quick settings: network, Bluetooth, volume (◀ ▶, OK mutes), evening mode, screensaver, and
shortcuts to the TV's own pages. Hold OK on it for Fire TV Settings. Wi-Fi and Bluetooth cannot be switched off there on
purpose: the remote is a Bluetooth device. The shield icon beside it stays green while the DNS filter
is running. Once a day, `Watch` silently checks whether disabled packages are still off, whether
the DNS filter is active, and whether ADB is enabled, surfacing a banner only if something needs
attention. Once a week, the launcher exports `home-export.conf` as a local backup.

## Options

| Section | Option | Values (default in bold) |
|---|---|---|
| Design | Glass effect | **Full**, Simple |
| | Accent color | **White**, Blue, Cyan, Green, Amber, Red, Pink, Violet, Changing (new color each day), Matching the background. Choosing another background or picture switches a colored accent to Matching; White stays |
| | Tile size, Layout, Home position | Small/**Medium**/Large, **Rows**/Grid, Top/**Bottom** |
| | App names | **On focus**, Always, Never |
| | App tile style | **Original**, Afterglow (label inside tile, brand tint) |
| | App logos | **Original**, Accent color (white silhouette on a tile of clear glass) |
| | Chip style | Text, **Icons** |
| | Clock, Greeting, Weather, Weather location, Temperature | **System**/24-hour/12-hour (all in frosted glass); Greeting and Weather **Shown**; on-TV city search via Open-Meteo; Temperature **System**/Celsius/Fahrenheit |
| | Clock position | **Above the apps** (weather on the right), Top left, Center; with Home position Bottom and rows |
| | Screensaver | **Off**, 3, 5, 10 min: large glass clock, date, and weather centered on screen; while music plays, its cover with a turning record, title, and artist beside a smaller clock |
| | Screensaver background | **Home background**, Black (OLED) |
| | Screensaver burn-in protection | **Off**, On: clock and text move a little every minute |
| | Now playing card | **Shown**, Hidden; needs notification access once (see [Installing](#installing)) |
| | Evening mode | **On**: subtle warm dim veil from 21:30 to 06:30 |
| | Memory meter | **Hidden** |
| Background | Background | **Built-in picture**, Black (OLED), Image file, Adaptive solid, Adaptive wallpaper tint, Video file |
| | Picture | **Horizon**, Dawn, Waves, Paper, Fan, Ribbon, Prism, Capsules, Eclipse, Rings, Northern lights, Misty mountains, Dune, By time of day, A new one daily; **OK** opens a full-screen preview |
| | Colors, Image dim, Wallpaper rotation | **Calm**/Vivid; dim control for image/scene/video modes; rotation and “Next wallpaper” for custom photos |
| Apps | Show folders as | **Tile**, Own row (each folder is a dock of its own below the apps) |
| | App order, All apps section, Icon pack, Library banner, Art mode | |
| Inputs | Inputs row, Open inputs with, Show on startup, Switch to startup input after, Remote controls the PC (**Off**; needs [pc/setup.bat](../pc/README.md) once) | |
| More | Language (**System**/English/Deutsch), Child lock, Reset order/names/hidden tiles, Export settings for adb pull, Check for updates, Open Amazon’s (or the TV’s own) home screen | |

All pictures are painted on the TV (`Skies`, `Motifs`, `Forms`, `Scenes`), once per picture, and cached on disk. They are dark, with a few long bright edges, because that is where the refraction shows.
**A new one daily** goes through all of the pictures, changing at 04:00.
**Black (OLED)** is pure `#000000`: panels are black as well, with only a thin edge of light, so those pixels stay off.

**Open inputs with:** *Automatic* delegates to the TV’s input app if exactly one non-Amazon app handles the input, otherwise opens clearTV’s own `TvView` screen (`Input`: video, brief label, “No signal”). *The TV’s app* and *clearTV home* force either behavior.

**Child lock** hides Options and Settings and disables tile menus. It is not a PIN: holding HOME and hardware app buttons continue to work.

## Settings File (`home.conf`)

All settings live in `home.conf`. On Fire OS 8, ADB can only access the media folder:

```
/sdcard/Android/media/tv.cleartv.home/home.conf          # merged once on startup (only included keys)
/sdcard/Android/media/tv.cleartv.home/home-export.conf   # manual or weekly export, never read back
/sdcard/Android/media/tv.cleartv.home/wallpapers/        # custom wallpapers
/sdcard/Android/media/tv.cleartv.home/art/               # Art mode: images and optional art.txt
/sdcard/Android/media/tv.cleartv.home/library/           # Library banner: library.conf and artwork
/sdcard/Android/media/tv.cleartv.home/background.mp4     # video wallpaper
```

An identical `home.conf` is not imported twice; add a unique key (such as `restore.at=<timestamp>`) to force a re-import. Back up and restore with `scripts/backup.sh` and `scripts/backup-restore.sh`.

```ini
accent=daily
scene=wellen
logos=accent
screensaver=5
weather.lat=51.51          # set by scripts/weather.sh, never committed
apps.order=com.google.android.youtube.tv,com.amazon.firebat
apps.hide=org.videolan.vlc
folders=row                # tile or row
groups=group.1             # folders, each with its apps and its name
group.1.order=com.netflix.ninja,com.amazon.firebat
name.group.1=Streaming
now_playing=off
name.<input-id>=PS5
icon.<package>=<icon-pack>/<icon>
```

## Custom Wallpapers, Art Mode, Library & Icon Packs

- **Wallpapers:** `./scripts/wallpaper.sh photo.jpg ...` (crops automatically if ImageMagick is installed and switches background to *Image file*). `rotate=daytime` picks images by filename: `morning`/`day`, `afternoon`/`evening`, `night`.
- **Art Mode** (enable in Options, launches from top chip): place images in `art/`, plus an optional `art.txt` with `file<TAB>title<TAB>artist<TAB>date` per line. Advances every 5 minutes (every 3 minutes as Android screensaver); ◀ ▶ skips manually; title appears briefly on smoked glass. Renders at native 4K on 4K panels (`SurfaceView`). Set as system screensaver:
  `adb shell settings put secure screensaver_components tv.cleartv.home/tv.cleartv.home.ArtDream`.
- **Library banner:** wide showcase row above apps with curated titles via `scripts/library.sh <dir>` (`library.conf`: `image | title | package | uri`).
- **Icon packs:** supports ADW/Nova-format packs (`org.adw.launcher.THEMES`). Pick a pack in Options; override individual apps via Hold OK › Icon. No code from the icon pack is executed — only its drawables are read.

## How HOME Interception Works

Fire OS protects Amazon’s stock launcher; `Guard` (an accessibility service listening only to window state changes) immediately covers Amazon’s home window and launches clearTV home via an alarm (`min_futurity=0`), sidestepping the 5-second background activity lockout. Pressing HOME from an app takes ~0.3 s to land on clearTV home. See [docs/HOW-IT-WORKS.md](../docs/HOW-IT-WORKS.md#5-the-home-screen) for details.

## Building from Source

Builds without the Android SDK using standard Ubuntu 24.04 packages (or WSL on Windows). Compiles against a patched API 23 `android.jar`, invoking newer APIs via reflection.

```sh
bash glass-tools/setup.sh        # one-time: aapt2, javac, proguard, dalvik-exchange, apksigner, android.jar

# One-time: create your own signing key (both files are git-ignored)
keytool -genkeypair -keystore launcher/release.keystore -alias home \
  -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=clearTV home"

CLEARTV_KEYPASS=<your-password> bash glass-tools/build-apk.sh    # -> launcher/prebuilt/cleartv-home.apk
```

You can also store the password in `launcher/release.keypass` (git-ignored) or point `CLEARTV_KEYSTORE` to another keystore file. Note that an APK signed with your own key cannot update the prebuilt APK in place (`adb uninstall tv.cleartv.home` first; export settings beforehand if you want to keep them). When releasing a new version, bump `VERSION` and `VERSION_CODE` in `version.env` (never decrease `VERSION_CODE`), build, test on a TV, and update the prebuilt APK.

Logs: `adb logcat -s cleartv`.

## Source Files

| File | Responsibility |
|---|---|
| `Home.java` | Home screen: clock, rows, tile menu, move mode, evening veil, fade-in |
| `Tile.java`, `AfterglowTile.java`, `BrandColors.java` | App tile; Afterglow style and brand tinting |
| `Grid.java` | Grid layout |
| `Catalog.java`, `Item.java`, `Recent.java` | Installed apps and inputs, custom order, recents |
| `Config.java`, `Text.java` | `home.conf`, option definitions, localized labels |
| `Options.java`, `ListScroll.java`, `Sheet.java` | Options drawer, spring-gliding list, glass dialogs |
| `Glass.java`, `GlassPanel.java`, `GlassText.java` | CPU glass refraction, focus lens panels, glass clock |
| `DockScroll.java`, `Glide.java` | Gliding app dock (critically damped spring) |
| `Walls.java`, `Scenes.java`, `Skies.java`, `Motifs.java`, `Forms.java`, `Pixels.java` | Background loader, painted pictures |
| `SceneTile.java` | A picture in the preview strip |
| `Backdrop.java`, `FocusColor.java` | Video wallpaper, adaptive tint |
| `Logo.java` | Logo plates and monochrome white masks for app logos on glass |
| `Weather.java`, `WeatherView.java`, `Forecast.java`, `Hours.java` | Weather row, icons, forecast window with hourly curve |
| `Quick.java` | Quick settings behind the gear |
| `NowPlaying.java`, `MediaAccess.java` | Now playing card; the empty service that carries its notification access |
| `Saver.java`, `Turntable.java` | Built-in screensaver; the cover and turning record it shows while music plays |
| `Meter.java` | Memory meter |
| `Input.java` | Built-in HDMI input viewer (`TvView`) |
| `PcRemote.java` | Passes the remote's keys to mpv on the PC behind the input |
| `IconPack.java`, `IconPicker.java`, `IconMatch.java` | ADW/Nova icon pack loader and picker |
| `Hero.java`, `Library.java` | Library banner |
| `ArtView.java`, `ArtScreen.java`, `ArtDream.java` | Art Mode activity and Android DreamService screensaver |
| `Guard.java`, `GuardBridge.java`, `OwnWindow.java`, `HomeRetry.java` | HOME button interception in its own process |
| `Stock.java`, `Rebind.java` | The home screen the TV came with; reconnecting the guard after an update |
| `Update.java` | Check for updates |
| `Watch.java`, `Filter.java`, `Adb.java`, `BootReceiver.java`, `AlarmReceiver.java` | Daily watchdog, DNS filter recovery, post-boot ADB restore, boot & internal alarm receivers |
| `App.java`, `Ui.java` | Fonts, shared colors, dimensions |
| `install.sh`, `version.env`, `prebuilt/` | Installer script, version metadata, prebuilt APK |
