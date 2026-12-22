#!/usr/bin/env bash
# Installs clearTV home (this repo's own launcher, launcher/) and gives it the
# HOME button. Fire OS ignores "default home" and protects Amazon's launcher, so
# the takeover runs through a small accessibility service; launcher/README.md has
# the details. Usage: ./scripts/launcher.sh [--dry-run] [-y]
set -uo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
parse_flags "$@"
need_device
load_conf

if [[ $LAUNCHER == 0 ]]; then
  note "LAUNCHER=0 in cleartv.conf — keeping Amazon's home screen. Re-run ./scripts/configure.sh to change that."
  exit 0
fi

PKG=tv.cleartv.home

step "plan"
note "install clearTV home: open source, about 0.3 MB, no ad ID, internet only for the weather and update checks you start"
note "the APK comes with this repository (launcher/prebuilt/cleartv-home.apk)"
note "take over HOME: accessibility service + alarm min_futurity=0"
note "Amazon's launcher stays installed: hold HOME for Fire OS's menu, or Options > Open Amazon's home screen"
if [[ $DRY_RUN == 1 ]]; then
  note "[dry-run] ADB=$ADB ADB_SERIAL=$SERIAL launcher/install.sh"
  exit 0
fi
confirm "Replace the home screen on $SERIAL?" || die "cancelled"

ADB=$ADB ADB_SERIAL=$SERIAL "$ROOT/launcher/install.sh" || die "launcher install failed (see above)"

for _ in 1 2 3 4 5 6 7 8 9 10; do
  sleep 1
  home=$(front_activity)
  [[ $home == "$PKG"/* ]] && break
done
if [[ $home == "$PKG"/* ]]; then
  note "home screen is clearTV home"
elif [[ -z $home ]]; then
  note "could not read which app is in front; ./scripts/verify.sh checks the takeover"
elif [[ $home == com.amazon.tv.parentalcontrols/* ]]; then
  note "Fire OS is asking for the parental-controls PIN ($home)"
  note "enter it on the TV, then run this script again"
  exit 1
else
  note "home screen is $home"
  note "press HOME once or run this script again; see docs/TROUBLESHOOTING.md if it will not stick"
  exit 1
fi
