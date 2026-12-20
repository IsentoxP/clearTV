#!/usr/bin/env bash
# Takes away background execution from the packages Amazon refuses to disable, and
# their background data on metered networks. Data Saver leaves Wi-Fi and Ethernet
# alone, so on those the DNS filter is what stops their uploads.
# Usage: ./scripts/lockdown.sh [--dry-run] [-y]
set -uo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
parse_flags "$@"
need_device
need_supported_fireos
load_conf

step "network policy"
note "data saver on, then a blacklist entry per protected package"
acmd cmd netpolicy set restrict-background true >/dev/null

pkg_uids=$(dev 'pm list packages -U' | tr -d '\r')
uid_from_list() { awk -v p="package:$1" '$1 == p { sub(/^uid:/, "", $2); print $2; exit }' <<<"$pkg_uids"; }
present_protected=""
cmds=""
for p in $(list_of "$(fos protected.txt)"); do
  if [[ $p == com.amazon.tv.launcher && $LAUNCHER == 0 ]]; then
    printf '  %-46s SKIP (LAUNCHER=0)\n' "$p"; continue
  fi
  if keep_pkg "$p"; then
    printf '  %-46s SKIP (keep list)\n' "$p"; continue
  fi
  uid=$(uid_from_list "$p")
  if [[ -z $uid ]]; then
    printf '  %-46s absent\n' "$p"; continue
  fi
  present_protected="$present_protected $p"
  if [[ $uid -lt 10000 ]]; then
    printf '  %-46s SKIP (shared system uid %s)\n' "$p" "$uid"
    continue
  fi
  if [[ $DRY_RUN == 1 ]]; then
    bg_off "$p"
    acmd am force-stop "$p" >/dev/null
    acmd cmd netpolicy add restrict-background-blacklist "$uid" >/dev/null
  else
    cmds="${cmds}appops set $p RUN_IN_BACKGROUND ignore; appops set $p RUN_ANY_IN_BACKGROUND ignore; am force-stop $p; cmd netpolicy add restrict-background-blacklist $uid; "
  fi
  printf '  %-46s ops off, metered data blocked (uid %s)\n' "$p" "$uid"
done
[[ -n $cmds ]] && dev "$cmds" >/dev/null

step "verify"
if [[ $DRY_RUN == 1 ]]; then
  note "skipped in dry-run"
else
  note "data saver: $(dev 'cmd netpolicy get restrict-background' | tr -d '\r')"
  note "blacklist:  $(dev 'cmd netpolicy list restrict-background-blacklist' | tr -d '\r')"
  op=RUN_ANY_IN_BACKGROUND
  if [[ -n $present_protected ]]; then
    dev "for p in $present_protected; do printf '%-44s %s\n' \"\$p\" \"\$(appops get \"\$p\" $op)\"; done" |
      tr -d '\r' | while IFS= read -r line; do note "$line"; done
  fi
fi
