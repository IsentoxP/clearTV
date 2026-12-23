#!/usr/bin/env bash
# Puts a backup from ./scripts/backup.sh back on the TV: the home screen's settings and
# pictures (wallpapers, art, library, video background),
# the packages that were disabled (only ones on this TV, never one from a never-disable.txt),
# the DNS filter's list in its media folder, and the WRITE_SECURE_SETTINGS grant of the ADB
# watch. Never enables, uninstalls or deletes anything.
# Usage: ./scripts/backup-restore.sh [--dry-run] [-y] backups/<date>
set -uo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
FROM=
flags=()
for a in "$@"; do
  case $a in -*) flags+=("$a") ;; *) FROM=$a ;; esac
done
parse_flags ${flags[@]+"${flags[@]}"}
[[ -n $FROM && -d $FROM ]] || die "usage: $0 [--dry-run] [-y] backups/<date>"
need_device

PKG=tv.cleartv.home
MEDIA=/sdcard/Android/media/$PKG
push() { if [[ $DRY_RUN == 1 ]]; then note "[dry-run] push $1 -> $2"; else "$ADB" -s "$SERIAL" push "$1" "$2" >/dev/null || die "push of $1 failed"; fi; }

step "home screen"
present "$PKG" || die "$PKG is not installed: install it first (launcher/install.sh)"
for d in wallpapers art library; do
  [[ $d == wallpapers || -d $FROM/home/$d ]] || continue
  acmd "mkdir -p $MEDIA/$d" >/dev/null
  n=0
  for f in "$FROM/home/$d"/*; do
    [[ -f $f ]] && push "$f" "$MEDIA/$d/$(basename "$f")" && n=$((n+1))
  done
  note "$d: $n"
done
for f in "$FROM"/home/background.mp4 "$FROM"/home/wallpaper.*; do
  [[ -f $f ]] && push "$f" "$MEDIA/$(basename "$f")" && note "$(basename "$f")"
done
conf=$FROM/home/home-export.conf
[[ -f $conf ]] || conf=$FROM/home/home.conf
if [[ -f $conf ]]; then
  # The launcher merges home.conf once and skips a file identical to the last one it merged.
  tmp=$(mktemp "${TMPDIR:-/tmp}/cleartv-restore.XXXXXX") || die "could not create a temp file"
  trap 'rm -f "$tmp"' EXIT
  { cat "$conf"; printf '\nrestore.at=%s\n' "$(date +%s)"; } > "$tmp"
  push "$tmp" "$MEDIA/home.conf"
  rm -f "$tmp"
  trap - EXIT
  note "settings from $(basename "$conf")"
else
  note "no settings in the backup"
fi

step "packages"
if [[ -f $FROM/disabled-packages.txt ]] && confirm "Disable the packages that were disabled when the backup was made?"; then
  enabled=$(dev 'pm list packages -e' | tr -d '\r' | sed 's/^package://')
  never_list=$(pkgs_of never-disable.txt)
  n=0
  while read -r p; do
    [[ -z $p ]] && continue
    grep -qxF "$p" <<<"$never_list" && { printf '  %-46s SKIP (never-disable list)\n' "$p"; continue; }
    printf '%s\n' "$enabled" | grep -qxF -- "$p" || continue
    out=$(acmd pm disable-user --user 0 "$p" | tr -d '\r' | tail -1)
    printf '  %-46s %s\n' "$p" "${out:-disabled}"
    n=$((n+1))
  done < "$FROM/disabled-packages.txt"
  note "$n disabled again; the rest were off already or are not on this TV"
  [[ $n -gt 0 && $DRY_RUN == 0 ]] && note "wait 15 s before a reboot, so the TV saves the change"
fi

step "dns filter"
if ls "$FROM"/dnsfilter/* >/dev/null 2>&1; then
  acmd "mkdir -p /sdcard/Android/media/dnsfilter.android" >/dev/null
  for f in "$FROM"/dnsfilter/*; do
    [[ -f $f ]] && push "$f" "/sdcard/Android/media/dnsfilter.android/$(basename "$f")"
  done
fi
note "the filter itself is set up by ./scripts/dnsfilter.sh -y (blocklist sources: $FROM/blocklists)"

step "adb watch"
if grep -q granted "$FROM/grants.txt" 2>/dev/null; then
  if [[ $DRY_RUN == 1 ]]; then
    note "[dry-run] pm grant $PKG android.permission.WRITE_SECURE_SETTINGS"
  else
    acmd pm grant "$PKG" android.permission.WRITE_SECURE_SETTINGS >/dev/null && note "WRITE_SECURE_SETTINGS granted"
  fi
fi

step "start"
acmd am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$PKG/.Home" >/dev/null
note "done"
