#!/usr/bin/env bash
# Read-only. Prints what the TV is and what the full pass would change.
# Usage: ./scripts/preflight.sh [--dry-run]
set -uo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
parse_flags "$@"
need_device
load_conf
use_device_report

step "device"
props=$(dev 'printf "%s\n%s\n%s\n%s\n%s\n%s\n%s\n" \
  "$(getprop ro.product.manufacturer)" \
  "$(getprop ro.product.model)" \
  "$(getprop ro.build.display.id)" \
  "$(getprop ro.build.version.release)" \
  "$(uname -r)" \
  "$(getprop ro.product.cpu.abi)" \
  "$(getprop ro.boot.verifiedbootstate)"' | tr -d '\r')
prop_line() { sed -n "${1}p" <<<"$props"; }
mfr=$(prop_line 1)
note "serial        $SERIAL"
note "manufacturer  $mfr"
note "model         $(prop_line 2)"
note "build         $(prop_line 3)"
note "android       $(prop_line 4) (sdk $SDK)"
note "kernel        $(prop_line 5)"
note "abi           $(prop_line 6)"
note "verified boot $(prop_line 7)  (green = locked, cannot be changed)"
note "gateway       $(gateway)"

case $mfr in
  Amazon*)
    note "platform      $(fireos_name)"
    note "lists         ${DATA#$ROOT/}/fireos" ;;
  *)
    note "platform      NOT Amazon hardware — the scripts are for Fire OS only" ;;
esac

step "current state"
all_pkgs=$(dev 'pm list packages' | tr -d '\r')
note "packages      $(printf '%s\n' "$all_pkgs" | grep -c '^package:') installed, $(dev 'pm list packages -d' | tr -d '\r' | grep -c '^package:') disabled"
note "third-party   $(dev 'pm list packages -3' | tr -d '\r' | sed 's/package://' | grep -vc overlay) apps"
note "home screen   $(front_activity | awk -F/ '{print $1}')"
note "free ram      $(dev 'dumpsys meminfo' | sed -n 's/.*Free RAM: *\([0-9,]*K\).*/\1/p' | head -1)"
note "dns filter    $(grep -qxF 'package:dnsfilter.android' <<<"$all_pkgs" && echo installed || echo 'not installed')"
note "launcher      $(grep -qxF 'package:tv.cleartv.home' <<<"$all_pkgs" && echo 'clearTV home installed' || echo 'not installed')"

step "the pass would"
note "disable $(cleanup_list | wc -l | tr -d ' ') Amazon packages, minus anything in never-disable.txt"
# debloat.sh removes only the apps named in cleartv.conf, never the whole user-apps.txt.
if [[ -n $REMOVE_EXTRA ]]; then note "remove only the apps you named: $REMOVE_EXTRA"
else note "remove none of your apps (none named in cleartv.conf)"; fi
note "deny background work + data to $(list_of "$(fos protected.txt)" | wc -l | tr -d ' ') protected packages"
note "apply $(list_of "$(fos settings.txt)" | wc -l | tr -d ' ') privacy settings"
if [[ $DNSFILTER == 1 ]]; then
  note "install a DNS filter that blocks Amazon telemetry$([[ $ALEXA == 0 ]] && printf ', Alexa') and the OTA servers"
fi
if [[ $LAUNCHER == 1 ]]; then
  note "replace the home screen with clearTV home (this repo's own launcher, internet only for the weather and update checks you start)"
fi
note "reboot twice (about 5 minutes)"

step "not touched, ever"
note "/system (dm-verity), the bootloader, the launcher package itself, settings, TV input, device control, Bluetooth pairing"
note "see ${DATA#$ROOT/}/fireos/never-disable.txt"

step "snapshot before anything changes"
if [[ $DRY_RUN == 0 ]]; then
  # Only the first run counts: later runs would snapshot the already-tightened
  # values and destroy the originals restore.sh needs.
  if [[ -s $REPORT/settings-before-secure.txt && -s $REPORT/settings-before-global.txt ]]; then
    note "settings snapshot already exists, keeping the original"
  else
    tmp_sec="$REPORT/settings-before-secure.txt.tmp"
    tmp_glb="$REPORT/settings-before-global.txt.tmp"
    sec_ok=0 glb_ok=0
    if dev_ok 'settings list secure' > "$tmp_sec" 2>/dev/null && grep -q '=' "$tmp_sec" && ! grep -qi '^error:' "$tmp_sec"; then
      mv "$tmp_sec" "$REPORT/settings-before-secure.txt"; sec_ok=1
    else
      rm -f "$tmp_sec"
    fi
    if dev_ok 'settings list global' > "$tmp_glb" 2>/dev/null && grep -q '=' "$tmp_glb" && ! grep -qi '^error:' "$tmp_glb"; then
      mv "$tmp_glb" "$REPORT/settings-before-global.txt"; glb_ok=1
    else
      rm -f "$tmp_glb"
    fi
    if [[ $sec_ok == 1 && $glb_ok == 1 ]]; then
      note "saved to ${REPORT#$ROOT/}/ (git-ignored) so restore.sh can put the exact values back"
    else
      note "warning: could not capture full settings snapshot (re-run preflight.sh when adb is stable)"
    fi
  fi
else
  note "[dry-run] would snapshot secure and global settings into ${REPORT#$ROOT/}/"
fi

step "next"
note "./scripts/all.sh            full pass (asks first)"
note "./scripts/debloat.sh --dry-run   see the exact package commands"
