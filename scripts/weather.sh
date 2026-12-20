#!/usr/bin/env bash
# Sets the place of the weather under the clock. The launcher fetches nothing until a place is
# set; the place stays on the TV (its settings) and never goes into this repository.
# Latitude and longitude in decimal degrees, e.g. from a map app; the launcher rounds them to
# two decimals (about a kilometre) before it asks Open-Meteo.
# Usage: ./scripts/weather.sh [--dry-run] [-y] <latitude> <longitude>
#        ./scripts/weather.sh [--dry-run] [-y] --off        forget the place, no more requests
set -uo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

PKG=tv.cleartv.home
DIR=/sdcard/Android/media/$PKG
LAT="" LON="" OFF=0
args=() place=()
for a in "$@"; do
  case $a in
    --off) OFF=1 ;;
    --dry-run|-y|--yes) args+=("$a") ;;
    -[0-9]*) place+=("$a") ;; # a negative number is a place, not a flag
    -*) die "unknown flag: $a" ;;
    *) place+=("$a") ;;
  esac
done
parse_flags "${args[@]+"${args[@]}"}"

number() { [[ $1 =~ ^-?[0-9]{1,3}([.,][0-9]+)?$ ]]; }
if [[ $OFF == 0 ]]; then
  [[ ${#place[@]} == 2 ]] || die "usage: $0 <latitude> <longitude>  or  $0 --off"
  LAT=${place[0]//,/.} LON=${place[1]//,/.}
  number "$LAT" && number "$LON" || die "latitude and longitude are decimal degrees, e.g. 52.52 13.40"
  awk -v a="$LAT" -v o="$LON" 'BEGIN { exit !(a >= -90 && a <= 90 && o >= -180 && o <= 180) }' ||
    die "latitude is -90 to 90, longitude -180 to 180"
elif [[ ${#place[@]} -gt 0 ]]; then
  die "--off takes no place"
fi
need_device
present "$PKG" || die "$PKG is not installed"

step "weather"
if [[ $OFF == 1 ]]; then note "forget the place: no more weather requests"
else note "place $LAT, $LON (sent to Open-Meteo rounded to two decimals)"; fi
if [[ $DRY_RUN == 1 ]]; then
  note "[dry-run] push $DIR/home.conf"
  exit 0
fi
WORK=$(mktemp -d "${TMPDIR:-/tmp}/weather.XXXXXX") || die "could not create a temp dir"
trap 'rm -rf "$WORK"' EXIT
# Merged into the launcher's settings once, the next time the home screen comes back. Each run's
# file carries its own time, because the launcher skips a file identical to the last one.
{
  echo "weather.lat=$LAT"
  echo "weather.lon=$LON"
  echo "weather.place="
  echo "weather.at=$(date +%s)"
} > "$WORK/home.conf"
dev "mkdir -p $DIR" >/dev/null 2>&1
"$ADB" -s "$SERIAL" push "$WORK/home.conf" "$DIR/home.conf" >/dev/null || die "push of home.conf failed"
dev "am start -a android.intent.action.MAIN -c android.intent.category.HOME -n $PKG/.Home" >/dev/null 2>&1
note "done: the weather shows within a minute (Options › Weather must be Shown)"
