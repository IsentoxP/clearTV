#!/usr/bin/env bash
# Saves what makes this TV yours into backups/<date>/ on this computer (git-ignored):
# the home screen's settings and wallpapers, the list of disabled packages, the DNS filter's
# list and the blocklist sources, and the settings this project sets. Changes nothing on the TV.
# The home screen writes home-export.conf by itself once a week (Options > Export settings does
# it at once, for the newest settings);
# without it the backup takes home.conf, which holds only what was last pushed.
# Restore with ./scripts/backup-restore.sh backups/<date>.
# Usage: ./scripts/backup.sh
set -uo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
parse_flags "$@"
need_device

PKG=tv.cleartv.home
OUT="$ROOT/backups/$(date +%Y%m%d-%H%M%S)"
mkdir -p "$OUT/home" "$OUT/dnsfilter" "$OUT/blocklists" || die "cannot create $OUT"

step "home screen"
rc=0
has_media=$(dev_ok "if [ -d /sdcard/Android/media/$PKG ]; then echo ok; fi") || rc=$?
[[ $rc == 2 ]] && die "device $SERIAL stopped responding — reconnect and re-run"
if [[ $(printf '%s\n' "$has_media" | head -1 | tr -d '\r') == ok ]]; then
  "$ADB" -s "$SERIAL" pull "/sdcard/Android/media/$PKG/." "$OUT/home/" >/dev/null 2>&1 ||
    die "could not read /sdcard/Android/media/$PKG"
  if [[ -f $OUT/home/home-export.conf ]]; then
    when=$(sed -n "s/^# exported //p" "$OUT/home/home-export.conf" | tr -d "\r")
    [[ -n $when ]] || when=$(date -r "$OUT/home/home-export.conf" "+%Y-%m-%d %H:%M" 2>/dev/null ||
      stat -f "%Sm" -t "%Y-%m-%d %H:%M" "$OUT/home/home-export.conf" 2>/dev/null || true)
    note "settings: home-export.conf (${when:-unknown date})"
  else
    note "no home-export.conf: on the TV, Options > Export settings, then run this again for the newest settings"
  fi
  note "wallpapers: $(ls "$OUT/home/wallpapers" 2>/dev/null | wc -l | tr -d ' ')"
else
  note "no media folder yet (/sdcard/Android/media/$PKG)"
fi

step "packages"
dev 'pm list packages -d' | tr -d '\r' | sed 's/^package://' | sort > "$OUT/disabled-packages.txt"
note "$(wc -l < "$OUT/disabled-packages.txt" | tr -d ' ') disabled"
dump=$(dev "dumpsys package $PKG")
if grep -q 'WRITE_SECURE_SETTINGS: granted=true' <<<"$dump"; then
  echo "write_secure_settings=granted" > "$OUT/grants.txt"
else
  echo "write_secure_settings=no" > "$OUT/grants.txt"
fi

step "dns filter"
"$ADB" -s "$SERIAL" pull "/sdcard/Android/media/dnsfilter.android/." "$OUT/dnsfilter/" >/dev/null 2>&1 &&
  note "list: $(ls "$OUT/dnsfilter" | tr '\n' ' ')" || note "no list in the media folder"
cp "$DATA"/blocklists/*.txt "$OUT/blocklists/" 2>/dev/null
note "sources: $(ls "$OUT/blocklists" | tr '\n' ' ')"

step "settings"
dev '
  for k in window_animation_scale transition_animation_scale animator_duration_scale adb_enabled; do
    printf "global %s=%s\n" "$k" "$(settings get global "$k")"
  done
  for k in sleep_timeout screensaver_enabled screensaver_components; do
    printf "secure %s=%s\n" "$k" "$(settings get secure "$k")"
  done
  printf "system screen_off_timeout=%s\n" "$(settings get system screen_off_timeout)"
' | tr -d '\r' > "$OUT/settings.txt"
note "$(wc -l < "$OUT/settings.txt" | tr -d ' ') values"

echo "backup: $OUT"
