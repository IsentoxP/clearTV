#!/usr/bin/env bash
# The whole pass in the right order. Reboots the TV twice, ~5 minutes.
# Usage: ./scripts/all.sh [--dry-run] [-y]
#
# It asks what to keep before touching anything, unless cleartv.conf already
# exists (then the saved answers are reused) or -y was passed (defaults).
set -uo pipefail
DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
FLAGS=("$@")
# Same default as lib.sh, and a CONF from the caller wins there too.
CONF=${CONF:-$DIR/../cleartv.conf}

# bash 3.2 (macOS) errors on "${FLAGS[@]}" when the array is empty under set -u.
run() { "$@" ${FLAGS[@]+"${FLAGS[@]}"}; }

run "$DIR/preflight.sh" || exit 1
printf '\n'

if [[ ! -f $CONF ]]; then
  run "$DIR/configure.sh" || exit 1
fi

# configure.sh runs in a child process, so load its saved opt-in here too.
# A dry-run may not have written a config; absent YOUTUBE still defaults to 0.
if [[ -f $CONF ]]; then
  eval "$(tr -d '\r' < "$CONF")" || exit 1
fi

run "$DIR/debloat.sh"   || exit 1
run "$DIR/lockdown.sh"  || exit 1
run "$DIR/dnsfilter.sh" || exit 1
run "$DIR/launcher.sh"  || exit 1
if [[ ${YOUTUBE:-0} == 1 ]]; then run "$DIR/youtube.sh" || exit 1; fi
for a in ${FLAGS[@]+"${FLAGS[@]}"}; do
  case $a in
    --dry-run) exit 0 ;;
    --no-reboot)
      printf '\n  skipped verify.sh (--no-reboot): reboot the TV, then run ./scripts/verify.sh\n' >&2
      exit 0 ;;
  esac
done
"$DIR/verify.sh"
