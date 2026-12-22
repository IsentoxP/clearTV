# TV remote for mpv on a Windows PC

While an HDMI input is open in clearTV, the TV remote controls mpv or mpv.net on the computer behind it.

| Key | What it does |
|---|---|
| Play/Pause, OK | Pause and go on |
| Left / Right | 10 seconds back / forward |
| Rewind / Fast forward | 1 minute back / forward |
| Up / Down | Next / previous file in the playlist (the place in this one is kept until the player closes) |
| Back, HOME, volume | As before |

## How it works

`cleartv.lua` starts `cleartv-remote.ps1` together with the player, and it ends with the player. The helper connects
to the TV, so the computer opens no port. The TV listens on port 47815 only while an input is on screen.

Both sides prove that they know the same 256-bit key, and every key press carries a code made with it. The helper
knows only the ten words in its table: nothing the TV sends is run or passed on as text.

## Set up

You need clearTV 4.2.0 or newer, ADB debugging on the TV, `adb` on the PC, and mpv or mpv.net started at least once.

1. Double-click **`setup.bat`** and enter the TV's IP address, or choose **6** in `install.bat`.
2. Restart the player, then open its HDMI input in clearTV.

The setup makes a new random key, gives it to the TV over adb and copies three files into the settings folder of mpv
and mpv.net in `%APPDATA%`: `scripts\cleartv.lua`, `cleartv\cleartv-remote.ps1` and `cleartv\cleartv.conf` (address and key).
`mpv.conf` is not touched. For a portable player: `setup.bat -ConfigDir <its portable_config folder>`.

- **Fixed address:** give the TV one in your router, or run the setup again when it changes.
- **One PC per TV:** setting up a second one replaces the key of the first.
- **Off for now:** Options › Inputs › Remote controls the PC, on the TV.
- **Remove:** `setup.bat -Undo`. It cleans this PC first, then the TV if it can be reached

## If a key does nothing

- The input has to be open in clearTV's own screen. If the TV's app opens instead, set Options › Inputs › Open inputs
  with to *clearTV home*.
- The player and the input can be opened in any order, but it can take a few seconds until they have found each other.
- With a fixed `input-ipc-server` in `mpv.conf`, only one player at a time can be controlled.
- The PC and the TV have to be in the same home network. The TV answers private addresses only.

## What stays where

The key is kept in the app's private storage on the TV and in `cleartv.conf` on the PC. It is in no export or backup:
after restoring a backup or reinstalling clearTV, run the setup again. Key presses are signed but not encrypted, so
somebody in your network could see that you pressed Pause, but not press it for you.
