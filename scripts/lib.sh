#!/usr/bin/env bash
# Shared helpers. Sourced by the other scripts; not meant to be run directly.
# Must stay bash 3.2 compatible: that is what /usr/bin/env bash is on macOS.

ADB=${ADB:-adb}
# Git Bash (MSYS2) on Windows rewrites arguments that look like Unix paths, so
# `adb push x /sdcard/...` would target "C:/Program Files/Git/sdcard/...". Device paths
# must reach adb unchanged. Other shells ignore this variable.
export MSYS2_ARG_CONV_EXCL="${MSYS2_ARG_CONV_EXCL:+$MSYS2_ARG_CONV_EXCL;}/sdcard;/data;/storage;/system;/proc"
DRY_RUN=${DRY_RUN:-0}
ASSUME_YES=${ASSUME_YES:-0}
NO_REBOOT=${NO_REBOOT:-0}
ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
DATA="$ROOT/data"
REPORT=${REPORT:-$ROOT/report}
BOOT_SECONDS=${BOOT_SECONDS:-45}
CONF=${CONF:-$ROOT/cleartv.conf}
# Both names are accepted; ADB_SERIAL is what the docs tell people to set.
SERIAL=${SERIAL:-${ADB_SERIAL:-}}
# Android API level of the TV, read by need_device. 28 = Fire OS 7, 30 = Fire OS 8.
SDK=${SDK:-0}

# Preferences written by scripts/configure.sh. Absent file = defaults: remove no
# app, keep Prime Video and Alexa, PRIME=1, ALEXA=1, LAUNCHER=1, DNSFILTER=1.
load_conf() {
  if [[ -f $CONF ]]; then eval "$(tr -d '\r' < "$CONF")"; fi
  KEEP_APPS=${KEEP_APPS:-}; REMOVE_EXTRA=${REMOVE_EXTRA:-}
  PRIME=${PRIME:-1}; ALEXA=${ALEXA:-1}; LAUNCHER=${LAUNCHER:-1}; DNSFILTER=${DNSFILTER:-1}
  SYSTEM_DNS=${SYSTEM_DNS:-0}
  FILTER_AUTOSTART=${FILTER_AUTOSTART:-1}
  FILTER_ALWAYS_ON=${FILTER_ALWAYS_ON:-1}
  DNS_UPSTREAM=${DNS_UPSTREAM:-}
}

# What debloat.sh disables: the ads and tracking list, plus Alexa only with ALEXA=0.
cleanup_list() {
  pkgs_of packages.txt
  if [[ $ALEXA == 0 ]]; then pkgs_of alexa.txt; fi
}

# The DNS filter's list: the downloaded tracker feed $1 plus this repo's hosts.
# Prime Video and Alexa need some of those hosts, so the owner's answers decide.
compose_blocklist() {
  {
    tr -d '\r' < "$1" | grep -v '^#'
    list_of "$DATA/blocklists/extra-hosts.txt"
    if [[ $ALEXA == 0 ]]; then list_of "$DATA/blocklists/alexa-hosts.txt"; fi
  } | awk 'NF' | { grep -vixF -f <(list_of "$DATA/blocklists/allow-hosts.txt") || true; } | if [[ $PRIME == 1 ]]; then
    grep -viE 'aiv-delivery|aiv-cdn|^device-messaging-na\.amazon\.com$' || true
  else cat; fi
}

# The downloaded tracker feed $1 is fit to push: at least FEED_MIN entries, every one a
# domain name. A captive portal or CDN error page can arrive as a 200, and pushed as-is it
# would leave the TV filtering little more than extra-hosts.txt without saying so.
check_feed() {
  local n bad
  n=$(tr -d '\r' < "$1" | grep -v '^#' | awk 'NF' | wc -l | tr -d ' ')
  bad=$(tr -d '\r' < "$1" | grep -v '^#' | awk 'NF' |
    grep -vE '^(\*\.)?([A-Za-z0-9_]([A-Za-z0-9_-]*[A-Za-z0-9])?\.)+[A-Za-z][A-Za-z0-9-]*$' | head -1)
  [[ -z $bad ]] || { note "the tracker list has a line that is not a domain: ${bad:0:60}"; return 1; }
  [[ $n -ge ${FEED_MIN:-50} ]] || { note "the tracker list has only $n entries"; return 1; }
}

# Hosts verify.sh and the filter's self-test expect to be blocked.
expected_blocked() {
  list_of "$DATA/blocklists/verify-blocked.txt"
  if [[ $ALEXA == 0 ]]; then echo api.amazonalexa.com; fi
  if [[ $PRIME == 0 ]]; then echo device-messaging-na.amazon.com; fi
}

keep_pkg() {
  local k
  for k in $KEEP_APPS; do [[ $k == "$1" ]] && return 0; done
  return 1
}

# Every package on a list that clearTV acts on.
listed_pkgs() {
  local f
  for f in packages alexa protected user-apps; do pkgs_of "$f.txt"; done
}

# Refuse to run when a keep entry matches nothing: a typo would otherwise remove
# the app the user asked to keep.
check_keep_list() {
  local k known
  [[ -z $KEEP_APPS ]] && return 0
  known="$(listed_pkgs) $REMOVE_EXTRA"
  for k in $KEEP_APPS; do
    printf '%s\n' "$known" | tr ' ' '\n' | grep -qxF -- "$k" ||
      die "keep list entry '$k' matches nothing in the removal lists (typo?)"
  done
}

step() { printf '\n\033[1m%s\033[0m\n' "$*"; }
note() { printf '  %s\n' "$*" >&2; }
die()  { printf 'error: %s\n' "$*" >&2; exit 1; }

dev()  { "$ADB" -s "$SERIAL" shell "$@" 2>&1 </dev/null; }
dev1() { dev "$@" | head -1 | tr -d '\r'; }

# A dropped connection must not look like "package absent". adb's exit status cannot tell
# them apart (pm path exits 1 for a missing package too), so on any failure the connection
# itself is asked; return 2 means the TV is gone. Callers check it in the main shell: a die
# inside $(...) or a pipeline would only end that subshell.
dev_ok() {
  local out rc=0
  out=$(dev "$@") || rc=$?
  if [[ $rc != 0 ]] || printf '%s\n' "$out" | grep -qiE "^error: (device|closed|no devices)|device '[^']*' not found"; then
    [[ $("$ADB" -s "$SERIAL" get-state 2>/dev/null | tr -d '\r') == device ]] || return 2
  fi
  printf '%s\n' "$out"
  return $rc
}

# Device command that honours --dry-run. The dry-run line goes to stderr so a
# caller's >/dev/null cannot hide it.
acmd() {
  if [[ $DRY_RUN == 1 ]]; then note "[dry-run] $*"; return 0; fi
  dev "$@"
}

confirm() {
  [[ $ASSUME_YES == 1 ]] && return 0
  printf '%s [y/N] ' "$1" >&2
  read -r reply
  case $reply in y|Y|yes|YES) return 0 ;; *) return 1 ;; esac
}

parse_flags() {
  for a in "$@"; do
    case $a in
      --dry-run) DRY_RUN=1 ;;
      -y|--yes)  ASSUME_YES=1 ;;
      --no-reboot) NO_REBOOT=1 ;;
      *) die "unknown flag: $a" ;;
    esac
  done
}

need_device() {
  command -v "$ADB" >/dev/null || die "adb not found in PATH"
  "$ADB" start-server >/dev/null 2>&1
  if [[ -z $SERIAL ]]; then
    local found count
    found=$("$ADB" devices | tr -d '\r' | awk 'NR>1 && $2=="device" {print $1}')
    [[ -z $found ]] && die "no adb device. Enable ADB debugging on the TV, then: adb connect <tv-ip>:5555"
    count=$(printf '%s\n' "$found" | wc -l | tr -d ' ')
    [[ $count -gt 1 ]] && die "several devices attached; set ADB_SERIAL to the one you mean: $(printf '%s' "$found" | tr '\n' ' ')"
    SERIAL=$(printf '%s\n' "$found" | head -1)
  fi
  SDK=$(dev1 getprop ro.build.version.sdk) || die "device $SERIAL is not responding"
  [[ -n $SDK ]] || die "device $SERIAL is not responding"
  case $SDK in ''|*[!0-9]*) SDK=0 ;; esac
}

# Snapshots and logs are kept per TV, so two TVs set up from one checkout never share them
# (#242). The folder is named by model and a checksum of the serial number: it tells TVs
# apart without putting the serial in a path the output prints. Call after need_device;
# REPORT then names this TV's folder.
use_device_report() {
  local base=$REPORT model id
  model=$(dev1 getprop ro.product.model | sed 's/[^A-Za-z0-9._-]/_/g')
  id=$(dev1 getprop ro.serialno)
  [[ -n $id ]] || id=$(dev1 settings get secure android_id)
  REPORT="$base/${model:-tv}-$(printf '%s' "$id" | cksum | awk '{print $1}')"
  if [[ $DRY_RUN == 0 ]]; then
    mkdir -p "$REPORT"
    adopt_flat_report "$base"
  fi
}

# clearTV before 1.13 wrote report/settings-before-*.txt and debloat.txt in report/ itself,
# from whichever TV ran first. They move into this TV's folder only when they were taken on
# this TV: android_id and bluetooth_address survive everything clearTV changes. A snapshot
# that carries neither is copied, as it was used before, since most checkouts set up one TV.
adopt_flat_report() {
  local base=$1 now key was is f
  [[ -f $base/settings-before-secure.txt && ! -f $REPORT/settings-before-secure.txt ]] || return 0
  now=$(dev 'settings list secure' | tr -d '\r')
  for key in android_id bluetooth_address; do
    was=$(tr -d '\r' < "$base/settings-before-secure.txt" | grep -m1 "^$key=")
    is=$(printf '%s\n' "$now" | grep -m1 "^$key=")
    [[ -n $was && -n $is ]] || continue
    if [[ $was != "$is" ]]; then
      note "report/ holds another TV's settings snapshot; it stays there for that TV"
      return 0
    fi
    for f in settings-before-secure.txt settings-before-global.txt debloat.txt; do
      [[ -f $base/$f ]] && mv "$base/$f" "$REPORT/$f"
    done
    note "moved this TV's settings snapshot from report/ into ${REPORT#$ROOT/}/"
    return 0
  done
  for f in settings-before-secure.txt settings-before-global.txt debloat.txt; do
    [[ -f $base/$f ]] && cp "$base/$f" "$REPORT/$f"
  done
  note "copied the settings snapshot in report/ for this TV: nothing in it names the TV it came from"
}

# Data file for Fire OS 7 and 8 (data/fireos/).
fos() { printf "%s" "$DATA/fireos/$1"; }

fireos_name() {
  if [[ $SDK -gt 30 ]]; then echo "Fire OS newer than 8 (sdk $SDK, untested)"
  elif [[ $SDK -ge 30 ]]; then echo "Fire OS 8"
  elif [[ $SDK -ge 28 ]]; then echo "Fire OS 7"
  else echo "Fire OS 6 or older (unsupported)"; fi
}

# What personalDNSfilter asks for a name that is not on the local list.
# DNS_UPSTREAM is a space-separated list of resolver IPs. Empty keeps the router,
# which is the default: a second blocklist at the resolver also sinks hosts the
# local list deliberately left alone. Port 53 over UDP only. personalDNSfilter drops
# an entry it cannot parse without a word, and with no resolver left the TV resolves
# nothing, so anything that is not a usable address stops here.
fallback_dns() {
  local ip o item out=""
  local v4='^([0-9]{1,3})\.([0-9]{1,3})\.([0-9]{1,3})\.([0-9]{1,3})$'
  local h='[0-9A-Fa-f]{1,4}'
  local v6full="^($h:){7}$h\$" v6short="^($h(:$h)*)?::($h(:$h)*)?\$"
  for ip in ${DNS_UPSTREAM:-}; do
    if [[ $ip =~ $v4 ]]; then
      for o in "${BASH_REMATCH[1]}" "${BASH_REMATCH[2]}" "${BASH_REMATCH[3]}" "${BASH_REMATCH[4]}"; do
        [[ $((10#$o)) -le 255 && ( $o == 0 || $o != 0* ) ]] ||
          die "DNS_UPSTREAM entry '$ip' is not an IP address"
      done
      [[ $ip == 0.0.0.0 ]] && die "DNS_UPSTREAM entry '$ip' is not a resolver"
    elif [[ $ip =~ $v6full || $ip =~ $v6short ]]; then
      [[ $ip == :: ]] && die "DNS_UPSTREAM entry '$ip' is not a resolver"
    else
      die "DNS_UPSTREAM entry '$ip' is not an IP address"
    fi
    item="[$ip]::53::UDP"
    if [[ -z $out ]]; then out=$item; else out="$out; $item"; fi
  done
  [[ -n $out ]] && printf '%s\n' "$out"
  return 0
}

# The package lists and app-op calls are written for Fire OS 7 and 8.
need_supported_fireos() {
  is_fireos || die "this is for Amazon Fire OS only"
  [[ $SDK -ge 28 ]] || die "$(fireos_name): the lists and the HOME takeover are for Fire OS 7 and 8"
}

# Background execution off/on (both ops in one adb roundtrip).
bg_off() {
  acmd "appops set $1 RUN_IN_BACKGROUND ignore; appops set $1 RUN_ANY_IN_BACKGROUND ignore" >/dev/null
  return 0
}
bg_on() {
  acmd "appops set $1 RUN_IN_BACKGROUND allow; appops set $1 RUN_ANY_IN_BACKGROUND allow" >/dev/null
  return 0
}

# Names of running processes.
running_names() { dev "ps -A -o NAME" | tr -d "\r"; }

# Android's own screensaver, on Fire OS too. Used when the configured one is disabled.
AOSP_DREAM=com.android.dreams.basic/.Colors

# Package of the screensaver the TV is set to, or nothing.
dream_package() {
  local d
  d=$(dev1 settings get secure screensaver_components)
  d=${d%%,*}
  case $d in ''|null) ;; *) printf '%s\n' "${d%%/*}" ;; esac
}

# The activity in front, as package/.Class. Android 9, 11 and 14 print a top-level
# "ResumedActivity:" after the task list; Android 13 prints "topResumedActivity=".
front_activity() {
  local dump line
  dump=$(dev 'dumpsys activity activities')
  line=$(printf '%s\n' "$dump" | grep -m1 -E '^ *ResumedActivity: ActivityRecord')
  [[ -n $line ]] || line=$(printf '%s\n' "$dump" | grep -m1 -E '(topResumedActivity=|mResumedActivity: )ActivityRecord')
  printf '%s\n' "$line" | sed -nE 's/.*ActivityRecord\{[^ ]+ u[0-9]+ ([^ }]+).*/\1/p'
}

is_fireos()  { case $(dev1 getprop ro.product.manufacturer) in Amazon*) return 0 ;; *) return 1 ;; esac; }
gateway() {
  local routes gw
  routes=$(dev 'ip route show table all')
  gw=$(printf '%s\n' "$routes" \
    | awk '/^default/ && / via / && !/linkdown/ && !/ dev tun/ {
             for (i=1;i<=NF;i++) if ($i=="via") { print $(i+1); exit }
           }')
  [[ -z $gw ]] && gw=$(printf '%s\n' "$routes" \
    | awk '/^default/ && / via / && !/ dev tun/ {
             for (i=1;i<=NF;i++) if ($i=="via") { print $(i+1); exit }
           }')
  [[ -z $gw ]] && gw=$(dev 'dumpsys connectivity' | sed -n 's/.*ServerAddress: \([0-9.]*\).*/\1/p' | head -1)
  [[ -z $gw ]] && gw=$(dev1 getprop dhcp.wlan0.gateway)
  printf '%s' "$gw"
}
# Android 14 prints appId= where older releases print userId=.
uid_of()     { dev "dumpsys package $1" | sed -nE 's/.*(userId|appId)=([0-9]+).*/\2/p' | head -1; }
present() {
  local out rc=0
  out=$(dev_ok "pm path $1") || rc=$?
  [[ $rc == 2 ]] && die "device $SERIAL stopped responding — reconnect and re-run"
  grep -q '^package:' <<<"$out"
}

# The uids of all packages, read once; uid_from_list looks one up and prints nothing when
# the package is not installed.
load_uids() { pkg_uids=$(dev 'pm list packages -U' | tr -d '\r'); }
uid_from_list() { awk -v p="package:$1" '$1 == p { sub(/^uid:/, "", $2); print $2; exit }' <<<"$pkg_uids"; }

reboot_wait() {
  if [[ ${NO_REBOOT:-0} == 1 ]]; then
    note "not rebooting (--no-reboot): reboot the TV before the next step"
    return 0
  fi
  note "rebooting the TV"
  adb_reconnect
  local i before retried=0 refused=0 told=0
  before=$(boot_id)
  ask_reboot
  sleep "$BOOT_SECONDS"
  for i in $(seq 1 30); do
    # Some Fire OS 8 TVs come back with ADB debugging switched off: the address answers and
    # refuses port 5555 (#191, #192). Switching it off and on lets this wait carry on.
    if [[ $SERIAL == *:* ]]; then
      case $("$ADB" connect "$SERIAL" 2>&1) in
        *refused*) refused=$((refused+1)) ;;
        *) refused=0 ;;
      esac
    fi
    if [[ $refused -ge 6 && $told == 0 ]]; then
      note "the TV refuses adb. If it shows its home screen, ADB debugging switched itself off:"
      note "turn it off and on in Developer Options and allow this computer; this keeps waiting"
      told=1
    fi
    if [[ $(dev1 getprop sys.boot_completed) == 1 ]]; then
      if [[ $(boot_id) != "$before" ]]; then
        note "booted"
        return 0
      fi
      [[ $retried == 1 ]] && die "the TV did not restart; restart it by hand, then run this again"
      retried=1
      note "the TV is still up from before; asking again"
      dev reboot >/dev/null 2>&1 || true
      sleep "$BOOT_SECONDS"
      continue
    fi
    sleep "${BOOT_POLL_SECONDS:-5}"
  done
  [[ $refused -gt 0 ]] && die "the TV refuses adb: turn ADB debugging off and on in Developer Options, then run this again"
  die "device did not report boot_completed; check the TV by hand before running anything else"
}

boot_id() { dev1 cat /proc/sys/kernel/random/boot_id; }

# A plain `reboot` cuts the power without letting Android save its state, so a package
# enabled or disabled in the last few seconds comes back as it was. `svc power reboot`
# shuts down properly. It is killed part-way through the shutdown, so chaining a
# fallback after it with || would cut that shutdown short.
# Fire OS 7.7 refuses it to the shell ("Neither user 2000 nor current process has
# android.permission.REBOOT", in logcat only) and the TV stays up. A shutdown that
# started sets sys.shutdown.requested, so a TV still answering without it refused.
# Package state is written about 10 s after a change; a plain reboot after that wait
# keeps every change.
ask_reboot() {
  dev svc power reboot >/dev/null 2>&1 || true
  sleep 3
  if [[ $(dev1 echo ok) == ok && -z $(dev1 getprop sys.shutdown.requested) ]]; then
    sleep "${PM_WRITE_SECONDS:-12}"
    dev reboot >/dev/null 2>&1 || true
  fi
}

# A network adb session can drop when the TV's network changes under it (an app that
# holds the VPN being replaced). Brings it back, or stops the run.
adb_reconnect() {
  local i
  for i in $(seq 1 12); do
    [[ $("$ADB" -s "$SERIAL" get-state 2>/dev/null | tr -d '\r') == device && $(dev1 echo ok) == ok ]] && return 0
    if [[ $SERIAL == *:* ]]; then
      "$ADB" disconnect "$SERIAL" >/dev/null 2>&1
      "$ADB" connect "$SERIAL" >/dev/null 2>&1
    fi
    sleep 3
  done
  die "lost adb to $SERIAL; check the TV is on, then run this again"
}

list_of() { sed 's/#.*//; s/[[:space:]]*$//' "$1" | awk 'NF'; }
# The package names on one of the lists in data/fireos/: the first field of each line.
pkgs_of() { list_of "$(fos "$1")" | awk '{print $1}'; }

# Downloads $2 to $1. GitHub's release CDN sometimes resets the first connection
# ("curl: (35) Recv failure: Connection reset by peer"), so a run failed and the
# re-run passed. Plain --retry skips connection resets; --retry-all-errors (curl
# 7.71+) retries them too. -f still fails on a 404 once the retries are spent.
fetch() { curl -fsSL --retry 4 --retry-delay 3 --retry-all-errors --connect-timeout 20 -o "$1" "$2"; }

# fetch, then stop unless the file has the SHA-256 checksum $3.
fetch_checked() {
  local got
  fetch "$1" "$2" || die "could not download $2"
  if command -v sha256sum >/dev/null; then got=$(sha256sum "$1" | awk '{print $1}')
  else got=$(shasum -a 256 "$1" | awk '{print $1}'); fi
  [[ $got == "$3" ]] || die "checksum mismatch for $2 (got $got) — not installing"
  note "checksum ok"
}
