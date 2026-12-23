#!/usr/bin/env bash
# Undoes the package, app-op, network-policy, launcher and DNS changes.
# Apps that were uninstalled from /data have to be reinstalled from the store.
# Usage: ./scripts/restore.sh [--dry-run] [-y]
set -uo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
parse_flags "$@"
need_device
load_conf

# Everything debloat.sh or youtube.sh may have switched off, under any answers.
restore_list() {
  {
    pkgs_of packages.txt
    pkgs_of alexa.txt
    pkgs_of user-apps.txt
    printf '%s\n' $REMOVE_EXTRA com.amazon.firetv.youtube
    # Apps named in an earlier run that cleartv.conf no longer lists (debloat.sh).
    [[ -f $REPORT/disabled-ever.txt ]] && cat "$REPORT/disabled-ever.txt"
    [[ -f $REPORT/debloat.txt ]] && awk -F'\t' '$2 == "disabled" {print $1}' "$REPORT/debloat.txt"
  } | awk 'NF {print $1}' | awk '!seen[$0]++'
}

step "plan"
note "turn back on every package clearTV can disable: the ads list, Alexa, apps you named, YouTube"
note "clear app-ops and network blacklists"
note "detach the DNS filter and the launcher hook"
note "put back every setting from this TV's snapshot in report/, or the bundled defaults"
note "the TV reboots when this finishes"
if [[ $DRY_RUN == 0 ]]; then
  confirm "Restore Amazon defaults on $SERIAL?" || die "cancelled"
fi

use_device_report

# Prefer the value this device actually had before the pass (snapshotted by
# preflight.sh); fall back to the stock defaults in data/.
restore_value() {
  local ns=$1 key=$2 fallback=$3 snapshot="$REPORT/settings-before-$1.txt" v
  if [[ -f $snapshot ]]; then
    # The snapshot is raw adb output: a CR left on the value would be written back with it.
    v=$(tr -d '\r' < "$snapshot" | grep -m1 "^$key=" | cut -d= -f2-)
    [[ -n $v ]] && { printf '%s' "$v"; return; }
  fi
  printf '%s' "$fallback"
}

step "packages"
load_uids
cleared=""
for p in $(restore_list); do
  uid=$(uid_from_list "$p")
  # Older versions uninstalled some system apps for user 0; install-existing brings
  # those back. Store apps come back from the store.
  if [[ -z $uid ]]; then
    if [[ $DRY_RUN == 1 ]]; then
      note "[dry-run] cmd package install-existing $p"
      continue
    fi
    a=$(dev "cmd package install-existing $p" | head -1 | tr -d '\r')
    uid=$(uid_of "$p")
    [[ -n $uid ]] || continue
  else
    a="installed"
  fi
  if [[ $DRY_RUN == 1 ]]; then
    acmd pm enable --user 0 "$p" >/dev/null
    bg_on "$p"
    acmd cmd netpolicy remove restrict-background-blacklist "$uid" >/dev/null
    b="dry-run"
  else
    b=$(dev "pm enable --user 0 $p" | head -1 | tr -d '\r')
    dev "appops set $p RUN_IN_BACKGROUND allow; appops set $p RUN_ANY_IN_BACKGROUND allow; cmd netpolicy remove restrict-background-blacklist $uid" >/dev/null
  fi
  cleared="$cleared $p"
  printf '  %-46s %s / %s\n' "$p" "${a:-no output}" "${b:-no output}"
done

# Older lists disabled packages that have since moved to never-disable.txt
# (com.amazon.firebat is Prime Video), so the loop above no longer reaches them.
step "never-disable packages left disabled"
off=$(dev 'pm list packages -d' | sed 's/^package://' | tr -d '\r')
for p in $(pkgs_of never-disable.txt); do
  grep -qxF -- "$p" <<<"$off" || continue
  b=$(acmd pm enable --user 0 "$p" | head -1 | tr -d '\r')
  printf '  %-46s %s\n' "$p" "${b:-no output}"
done

step "screensaver"
if [[ $(dev1 settings get secure screensaver_components) == "$AOSP_DREAM" ]]; then
  want=$(restore_value secure screensaver_components "$(dev1 settings get secure screensaver_default_component)")
  if [[ -n $want && $want != null && $want != "$AOSP_DREAM" ]]; then
    acmd settings put secure screensaver_components "$want" >/dev/null
    printf '  %-46s %s\n' screensaver_components "$want"
  fi
else
  note "unchanged"
fi

step "packages that were only starved"
starved=$(
  {
    pkgs_of protected.txt
    [[ -f $REPORT/debloat.txt ]] && awk -F'\t' 'NF && $1 != "" {print $1}' "$REPORT/debloat.txt"
  } | awk '!seen[$0]++'
)
for p in $starved; do
  # Skip packages already cleared in the restore_list pass above.
  case " $cleared " in *" $p "*) continue ;; esac
  uid=$(uid_from_list "$p")
  [[ -n $uid ]] || continue
  if [[ $DRY_RUN == 1 ]]; then
    bg_on "$p"
    acmd cmd netpolicy remove restrict-background-blacklist "$uid" >/dev/null
  else
    dev "appops set $p RUN_IN_BACKGROUND allow; appops set $p RUN_ANY_IN_BACKGROUND allow; cmd netpolicy remove restrict-background-blacklist $uid" >/dev/null
  fi
  printf '  %-46s cleared\n' "$p"
done
acmd cmd netpolicy set restrict-background false >/dev/null

step "on-device hooks"
# Without this the TV keeps sending DNS through a filter the user just tried to
# undo, and HOME stays hijacked.
acmd settings delete secure always_on_vpn_app >/dev/null
if [[ $DRY_RUN == 1 ]]; then
  note "[dry-run] ADB=$ADB ADB_SERIAL=$SERIAL launcher/install.sh --undo"
else
  ADB=$ADB ADB_SERIAL=$SERIAL "$ROOT/launcher/install.sh" --undo >/dev/null ||
    die "could not hand HOME back to Amazon's launcher; run ./launcher/install.sh --undo"
fi
note "always_on_vpn_app cleared, HOME handed back to Amazon's launcher (apps stay installed)"

step "settings"
cmds=""
while read -r ns key value; do
  [[ -z ${ns:-} || $ns == \#* ]] && continue
  want=$(restore_value "$ns" "$key" "$value")
  if [[ $DRY_RUN == 1 ]]; then
    acmd settings put "$ns" "$key" "$want" >/dev/null
  else
    esc=${want//\'/\'\\\'\'}
    cmds="${cmds}settings put $ns $key '$esc'; "
  fi
  printf '  %-46s %s\n' "$key" "$want"
done < <(list_of "$(fos settings.restore.txt)")
[[ -n $cmds ]] && dev "$cmds" >/dev/null

# The filter also starts from its own boot receiver, so clearing always_on_vpn_app
# alone leaves it filtering after the reboot. Disabling it stops the VPN, which can
# cut a network adb session, so it goes last.
if [[ -n $(uid_from_list dnsfilter.android) ]]; then
  step "DNS filter"
  acmd pm disable-user --user 0 dnsfilter.android >/dev/null
  note "personalDNSfilter disabled (it would start again at boot); dnsfilter.sh turns it back on"
  [[ $DRY_RUN == 1 ]] || { sleep 3; adb_reconnect; }
fi

[[ $DRY_RUN == 1 ]] && { note "[dry-run] done"; exit 0; }
reboot_wait
note "restored. clearTV home, personalDNSfilter and SmartTube (if you added it) are still"
note "installed; remove them in Settings > Applications if you want them gone too."
