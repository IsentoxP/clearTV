#!/usr/bin/env bash
# Proof that it worked: blocked hosts must answer 0.0.0.0 or NXDOMAIN, everyday
# hosts must still resolve, and HOME must land on clearTV home unless the user kept
# Amazon's. Exit code 0 means every enabled check passed.
# Usage: ./scripts/verify.sh
set -uo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
source "$ROOT/scripts/accessibility.sh"
parse_flags "$@"
need_device
load_conf

fail=0
printf '\n%-10s %-38s %s\n' '' host result
printf '%-10s %-38s %s\n' '----------' '--------------------------------------' '----------------------'

if [[ $DNSFILTER == 0 ]]; then
  printf '%-10s %-38s %s\n' skip dns "DNSFILTER=0, not checked"
else
  # Ping all allowed + blocked hosts in parallel in one adb shell roundtrip, then
  # check allowed first so NXDOMAIN only counts as blocked when the resolver is alive.
  allowed_hosts=$(list_of "$DATA/blocklists/verify-allowed.txt")
  blocked_hosts=$(expected_blocked)
  all_hosts=$(printf '%s\n%s\n' "$allowed_hosts" "$blocked_hosts" | awk 'NF' | tr '\n' ' ')
  ping_out=$(dev "for h in $all_hosts; do (l=\$(ping -c1 -W2 \"\$h\" 2>&1 | head -1); printf '%s\t%s\n' \"\$h\" \"\$l\") & done; wait" | tr -d '\r')
  ping_line() { awk -F'\t' -v h="$1" '$1 == h { print $2; exit }' <<<"$ping_out"; }

  allowed_rows=""
  resolver=0
  for h in $allowed_hosts; do
    line=$(ping_line "$h")
    case $line in
      *0.0.0.0*|*127.0.0.1*)
        allowed_rows="${allowed_rows}$(printf '%-10s %-38s %s\n' FAIL "$h" 'WRONGLY BLOCKED')"$'\n'; fail=1 ;;
      *"unknown host"*|*"not known"*|*"cannot resolve"*|"")
        allowed_rows="${allowed_rows}$(printf '%-10s %-38s %s\n' FAIL "$h" 'no answer')"$'\n'; fail=1 ;;
      *)
        allowed_rows="${allowed_rows}$(printf '%-10s %-38s %s\n' ok "$h" 'resolves')"$'\n'; resolver=1 ;;
    esac
  done

  for h in $blocked_hosts; do
    line=$(ping_line "$h")
    case $line in
      *0.0.0.0*|*127.0.0.1*) printf '%-10s %-38s %s\n' ok "$h" 'blocked' ;;
      *"unknown host"*|*"not known"*|*"cannot resolve"*|"")
        if [[ $resolver == 1 ]]; then
          printf '%-10s %-38s %s\n' ok "$h" 'blocked (NXDOMAIN)'
        else
          printf '%-10s %-38s %s\n' FAIL "$h" 'no answer from the resolver'; fail=1
        fi ;;
      *) printf '%-10s %-38s %s\n' FAIL "$h" 'NOT BLOCKED'; fail=1 ;;
    esac
  done
  printf '%s' "$allowed_rows"
fi

home=$(front_activity)
wake=$(dev 'dumpsys power' | sed -n 's/.*mWakefulness=\([A-Za-z]*\).*/\1/p' | head -1)
# Android 12 and later read min_futurity from DeviceConfig, not from the global setting.
if [[ $SDK -ge 31 ]]; then
  futurity=$(dev 'device_config get alarm_manager min_futurity' | tr -d '\r')
else
  futurity=$(dev 'settings get global alarm_manager_constants' | tr -d '\r' | tr ',' '\n' |
    sed -n 's/^min_futurity=//p' | head -1)
fi
if [[ $LAUNCHER == 0 ]]; then
  printf '%-10s %-38s %s\n' skip home "LAUNCHER=0, not checked"
else
  # An enabled setting can outlive the process/binding. Check the current user's
  # exact component AND the live bound-service section, without sending HOME.
  current_user=$(dev 'am get-current-user' | tr -d '\r')
  hook=unknown
  case $current_user in
    ''|*[!0-9]*) ;;
    *)
      a11y=$(dev "settings --user $current_user get secure enabled_accessibility_services" | tr -d '\r')
      enabled=$(dev "settings --user $current_user get secure accessibility_enabled" | tr -d '\r')
      case :$a11y: in
        *:tv.cleartv.home/.Guard:*|*:tv.cleartv.home/tv.cleartv.home.Guard:*)
          if [[ $enabled == 1 ]]; then
            if dump=$(dev 'dumpsys accessibility'); then
              printf '%s\n' "$dump" | guard_bound "$current_user"
              case $? in 0) hook=bound ;; 1) hook=unbound ;; esac
            fi
          else
            hook=disabled
          fi ;;
        *) hook=disabled ;;
      esac ;;
  esac
  case $hook in
    bound) printf '%-10s %-38s %s\n' ok home "bound, front is ${home:-unknown}" ;;
    unbound)
      printf '%-10s %-38s %s\n' FAIL home "enabled but not bound; see docs/TROUBLESHOOTING.md"; fail=1 ;;
    disabled)
      printf '%-10s %-38s %s\n' FAIL home "hook disabled (front: ${home:-unknown}, wakefulness: ${wake:-?})"; fail=1 ;;
    *) printf '%-10s %-38s %s\n' FAIL home "cannot verify accessibility binding; inspect dumpsys accessibility"; fail=1 ;;
  esac
  if [[ $futurity == 0 ]]; then
    printf '%-10s %-38s %s\n' ok home-speed "min_futurity=0"
  else
    # Without it HOME still works, but Amazon's home shows for 5 s first.
    printf '%-10s %-38s %s\n' FAIL home-speed "min_futurity=0 missing; re-run launcher.sh"; fail=1
  fi
  # A bound accessibility service proves nothing about the swap: on Fire OS 8 the
  # launch can be refused by the background-activity-start rule even when the
  # service is enabled and bound. The only proof is the HOME key itself.
  # Leave the home screen first: a swap that starts while our own activity is
  # still resumed is allowed anyway, and that would hide a takeover that is
  # broken.
  [[ $wake == Awake ]] || { dev 'input keyevent KEYCODE_WAKEUP' >/dev/null 2>&1 || true; sleep 2; }
  dev 'am start -a android.intent.action.MAIN -c android.intent.category.LEANBACK_SETTINGS' >/dev/null 2>&1 || true
  for i in 1 2 3 4 5 6; do
    away=$(front_activity)
    [[ -n $away && $away != tv.cleartv.home/* ]] && break
    sleep 1
  done
  if [[ -z $away || $away == tv.cleartv.home/* ]]; then
    printf '%-10s %-38s %s\n' skip home-key "could not leave the home screen; press HOME to check"
  else
    dev 'input keyevent KEYCODE_HOME' >/dev/null 2>&1 || true
    # Amazon's home can show first while the swap is under way.
    for i in 1 2 3 4 5 6 7 8; do
      sleep 1
      landed=$(front_activity)
      [[ $landed == tv.cleartv.home/* ]] && break
    done
    case $landed in
      tv.cleartv.home/*) printf '%-10s %-38s %s\n' ok home-key "HOME lands on $landed" ;;
      *) printf '%-10s %-38s %s\n' FAIL home-key "HOME lands on ${landed:-unknown}"; fail=1 ;;
    esac
  fi
fi

off=$(dev 'pm list packages -d' | tr -d '\r')
printf '%-10s %-38s %s\n' packages "" "$(printf '%s\n' "$off" | grep -c '^package:') disabled"

# A Fire OS update can switch a disabled package back on or put an ad-tracking
# setting back to Amazon's default, and nothing on the TV says so.
installed=$(dev 'pm list packages' | tr -d '\r')
never_list=$(list_of "$(fos never-disable.txt)" | awk '{print $1}')
protected_list=$(list_of "$(fos protected.txt)" | awk '{print $1}')
back=""
for p in $(cleanup_list); do
  grep -qxF "$p" <<<"$never_list" && continue
  keep_pkg "$p" && continue
  # Amazon refuses to disable these; lockdown.sh starves them instead.
  grep -qxF "$p" <<<"$protected_list" && continue
  grep -qxF "package:$p" <<<"$installed" || continue
  grep -qxF "package:$p" <<<"$off" && continue
  back="$back $p"
done
if [[ -n $back ]]; then
  printf '%-10s %-38s %s\n' warn packages "enabled again:$back; run debloat.sh"
fi

# Older lists disabled packages now on never-disable.txt, Prime Video's among them (#175).
# enabled=3 is a disable by a user or the shell; the system's own (2) is left alone.
needed=""
for p in $never_list; do
  grep -qxF "package:$p" <<<"$off" || continue
  dump=$(dev "dumpsys package $p")
  grep -q 'User 0:.* enabled=3 ' <<<"$dump" || continue
  needed="$needed $p"
done
if [[ -n $needed ]]; then
  printf '%-10s %-38s %s\n' warn packages "off, but the TV needs them:$needed; run debloat.sh"
fi

current=$(dev 'settings list secure | sed "s/^/secure /"; settings list global | sed "s/^/global /"' | tr -d '\r')
reset=""; checked=0
while read -r ns key value; do
  checked=$((checked+1))
  now=$(printf '%s\n' "$current" | awk -v p="$ns $key=" 'index($0, p) == 1 { print substr($0, length(p) + 1); exit }')
  [[ $now == "$value" ]] || reset="$reset $key=${now:-unset}"
done < <(list_of "$(fos settings.txt)")
if [[ -n $reset ]]; then
  printf '%-10s %-38s %s\n' warn settings "back to Amazon's values:$reset; run debloat.sh"
else
  printf '%-10s %-38s %s\n' ok settings "$checked privacy settings as set"
fi

# lockdown.sh's Data Saver is what keeps the protected packages off metered networks.
case $(dev 'cmd netpolicy get restrict-background' | tr -d '\r') in
  *disabled*) printf '%-10s %-38s %s\n' warn data-saver "off, so protected packages use data freely; run lockdown.sh" ;;
  *enabled*) printf '%-10s %-38s %s\n' ok data-saver "on" ;;
  *) printf '%-10s %-38s %s\n' skip data-saver "could not read it" ;;
esac
dream=$(dream_package)
if [[ -n $dream ]] && grep -qxF -- "package:$dream" <<<"$off"; then
  printf '%-10s %-38s %s\n' warn screensaver "$dream is disabled, so the TV sleeps at the timeout; run debloat.sh"
fi

# The launcher on the TV can be older than the release this repo ships. Releases
# up to 1.2 let the TV sleep while an HDMI picture was up (a passthrough input
# counts as no activity), and nothing else on the TV says so.
if [[ $LAUNCHER == 0 ]]; then
  printf '%-10s %-38s %s\n' skip launcher "LAUNCHER=0, not checked"
else
  have=$(dev 'dumpsys package tv.cleartv.home' | sed -n 's/.*versionName=\([0-9][0-9.]*\).*/\1/p' | head -1)
  want=$(sed -n 's/^VERSION=//p' "$ROOT/launcher/version.env" 2>/dev/null | head -1)
  if [[ -z $have ]]; then
    printf '%-10s %-38s %s\n' skip launcher "clearTV home not installed"
  elif [[ -z $want || $have == "$want" ]]; then
    printf '%-10s %-38s %s\n' ok launcher "installed ${have}"
  elif [[ $(printf '%s\n%s\n' "$have" "$want" | sort -t. -k1,1n -k2,2n -k3,3n | head -1) == "$have" ]]; then
    printf '%-10s %-38s %s\n' FAIL launcher "installed ${have}, release is ${want}; run ./scripts/launcher.sh -y"; fail=1
  else
    printf '%-10s %-38s %s\n' ok launcher "installed ${have} (newer than ${want})"
  fi
fi

if [[ $DNSFILTER == 0 ]]; then
  printf '%-10s %-38s %s\n' skip filter "not installed by choice"
else
  pdir=/sdcard/Android/data/dnsfilter.android/files/PersonalDNSFilter
  n=$(dev "grep -c . $pdir/FILTERHOSTS.TXT 2>/dev/null" | tr -d '\r')
  # Ticked download URLs other than clearTV's list: dnsfilter.sh leaves none, and with any the
  # app replaces the pushed list with its own ad lists, which miss Amazon's servers (#207).
  own=$(dev "cat $pdir/dnsfilter.conf 2>/dev/null" | tr -d '\r' | awk '
    /^filterAutoUpdateURL *=/ { v = $0; sub(/^[^=]*= */, "", v); n = split(v, url, ";") }
    /^filterAutoUpdateURL_switchs *=/ { v = $0; sub(/^[^=]*= */, "", v); split(v, on, ";") }
    END {
      for (i = 1; i <= n; i++) {
        u = url[i]; gsub(/ /, "", u); s = on[i]; gsub(/ /, "", s)
        if (u != "" && s != "false" && u !~ /(cleartv|dumbtv)-blocklist/) c++
      }
      print c + 0
    }')
  if [[ $SDK -ge 30 ]] && ! [[ ${n:-0} -gt 0 ]] 2>/dev/null; then
    # Android 11 hides Android/data from adb; the blocked-host lookups above are the proof.
    printf '%-10s %-38s %s\n' skip filter "list not readable over adb on $(fireos_name); see the DNS checks"
  elif [[ ${own:-0} -gt 0 ]]; then
    printf '%-10s %-38s %s\n' FAIL filter "${n:-?} entries from $own list(s) personalDNSfilter downloads itself, not clearTV's; run dnsfilter.sh"
    fail=1
  elif [[ ${n:-0} -gt 0 ]] 2>/dev/null; then
    printf '%-10s %-38s %s entries\n' ok filter "$n"
  else
    printf '%-10s %-38s %s\n' FAIL filter "missing or empty"; fail=1
  fi
  vpn=$(dev 'settings get secure always_on_vpn_app' | tr -d '\r')
  if ! present dnsfilter.android; then
    # Every VPN app gets a tunN, so a live tunnel proves nothing by itself: a
    # Surfshark or NordVPN tunnel used to be reported here as the filter.
    printf '%-10s %-38s %s\n' FAIL vpn "personalDNSfilter is not installed; set DNSFILTER=0 if a router filters DNS"; fail=1
  else
    # At least one Fire OS 7 build (7.7.1.3 / PS7713) forgets always_on_vpn_app at
    # boot. The network's owner uid survives that, so match it against the filter's
    # uid. The interface name is not stable across
    # boots (seen tun0, then tun1 on the same device), hence any tunN.
    filter_uid=$(uid_of dnsfilter.android)
    vpn_uid=$(dev 'dumpsys connectivity' | grep -m1 'type: VPN' | sed -n 's/.*Uid: \([0-9][0-9]*\).*/\1/p')
    tunif=$(dev 'ip addr show' | sed -n 's/^[0-9]*: \(tun[0-9]*\):.*UP.*/\1/p' | head -1)
    if [[ -n $filter_uid && $vpn_uid == "$filter_uid" ]]; then
      printf '%-10s %-38s %s\n' ok vpn "${tunif:-VPN} owned by uid $vpn_uid (personalDNSfilter)"
    elif [[ -z $vpn_uid && $vpn == dnsfilter.android ]]; then
      printf '%-10s %-38s %s\n' ok vpn "$vpn (always-on)"
    elif [[ -n $tunif ]]; then
      printf '%-10s %-38s %s\n' FAIL vpn "$tunif belongs to another VPN (uid ${vpn_uid:-?}, filter uid ${filter_uid:-?})"; fail=1
    else
      printf '%-10s %-38s %s\n' FAIL vpn "${vpn:-unset}; no tun interface up; open personalDNSfilter once, then reboot"; fail=1
    fi
  fi
fi

if [[ $fail == 0 ]]; then
  printf '\nall checks passed\n'
else
  printf '\nfailures above. Recovery steps: docs/TROUBLESHOOTING.md\n'
fi
exit $fail
