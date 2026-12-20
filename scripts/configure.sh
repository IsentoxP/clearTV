#!/usr/bin/env bash
# The interview. Writes cleartv.conf (git-ignored), which debloat.sh, dnsfilter.sh,
# launcher.sh and youtube.sh read. Every default is the safe one: no app is removed
# unless it is named, and Prime Video and Alexa keep working.
# Usage: ./scripts/configure.sh [--remove "pkg pkg"] [--keep "pkg pkg"] [--prime 0|1]
#          [--alexa 0|1] [--launcher 0|1] [--dnsfilter 0|1] [--youtube 0|1]
#          [--system-dns 0|1] [--dns-upstream "ip ip"] [-y] [--dry-run]
# A flag answers its question without asking; -y takes the default for the rest.
# --dns-upstream is optional. Unset, the filter keeps using the router.
set -uo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

KEEP_ARG=""; REMOVE_ARG=""; ALEXA_ARG=""; SYSTEM_DNS_ARG=""
PRIME_ARG=""; LAUNCHER_ARG=""; DNSFILTER_ARG=""; YOUTUBE_ARG=""
DNS_UPSTREAM_SET=0; DNS_UPSTREAM_ARG=""
flag01() { case $2 in 0|1) ;; *) die "$1 takes 0 or 1, got '$2'" ;; esac; }
while [[ $# -gt 0 ]]; do
  case $1 in
    --keep)       [[ $# -ge 2 ]] || die "--keep takes package names"; KEEP_ARG=$2; shift 2 ;;
    --remove)     [[ $# -ge 2 ]] || die "--remove takes package names"; REMOVE_ARG=$2; shift 2 ;;
    --prime)      flag01 "$1" "${2:-}"; PRIME_ARG=$2; shift 2 ;;
    --alexa)      flag01 "$1" "${2:-}"; ALEXA_ARG=$2; shift 2 ;;
    --launcher)   flag01 "$1" "${2:-}"; LAUNCHER_ARG=$2; shift 2 ;;
    --dnsfilter)  flag01 "$1" "${2:-}"; DNSFILTER_ARG=$2; shift 2 ;;
    --youtube)    flag01 "$1" "${2:-}"; YOUTUBE_ARG=$2; shift 2 ;;
    --system-dns) flag01 "$1" "${2:-}"; SYSTEM_DNS_ARG=$2; shift 2 ;;
    --dns-upstream)
      [[ $# -ge 2 ]] || die '--dns-upstream takes resolver IPs; pass "" to clear them'
      DNS_UPSTREAM_SET=1; DNS_UPSTREAM_ARG=$2; shift 2 ;;
    -y|--yes)     ASSUME_YES=1; shift ;;
    --dry-run)    DRY_RUN=1; shift ;;
    --no-reboot)  NO_REBOOT=1; shift ;;
    *) die "unknown flag: $1" ;;
  esac
done

KEEP=${KEEP_ARG:-}
EXTRA=${REMOVE_ARG:-}

# Prompt on stderr, answer on stdout: $() must capture only 0 or 1.
yn() {
  local prompt=$1 def=$2 a
  if [[ $ASSUME_YES == 1 ]]; then printf '%s' "$def"; return; fi
  if [[ $def == 1 ]]; then printf '%s [Y/n] ' "$prompt" >&2; else printf '%s [y/N] ' "$prompt" >&2; fi
  read -r a
  [[ -z $a ]] && { printf '%s' "$def"; return; }
  case $a in y|Y|yes|YES) printf 1 ;; *) printf 0 ;; esac
}

answer() {
  if [[ -n $1 ]]; then printf '%s' "$1"; else yn "$2" "$3"; fi
}

step "what clearTV does either way"
note "Disables Amazon's ads, sponsored rows, screen fingerprinting (ACR), telemetry and"
note "experiments, and turns off ad tracking. Your apps are not touched."

step "a few choices"
if [[ $(answer "$PRIME_ARG" "Do you watch Prime Video? (keeps the servers it needs reachable)" 1) == 1 ]]; then
  PRIME=1; note "prime: kept"
else
  PRIME=0; note "prime: its servers are blocked, so it will not play"
fi
ALEXA=$(answer "$ALEXA_ARG" "Keep Alexa and the remote's voice button? (no = Alexa and the microphone app are switched off)" 1)
LAUNCHER=$(answer "$LAUNCHER_ARG" "Replace Amazon's home screen with clearTV home (open source, no ads, internet only for the weather)?" 1)
DNSFILTER=$(answer "$DNSFILTER_ARG" "Run the DNS filter on the TV (blocks Amazon telemetry and stops automatic updates)?" 1)
SYSTEM_DNS=$(answer "$SYSTEM_DNS_ARG" "Fire OS 8: let system apps bypass the filter so the clock syncs? Only if the clock stays wrong; Amazon's system-user apps go unfiltered too" 0)
# Default no: YouTube is the app people actually watch. scripts/youtube.sh is the
# only thing that touches it, and only when this is 1.
if [[ $(answer "$YOUTUBE_ARG" "Replace the YouTube app with SmartTube (no ads, no Shorts)? Your YouTube account and subscriptions are untouched" 0) == 1 ]]; then
  YOUTUBE=1; note "youtube: replaced with SmartTube"
else
  YOUTUBE=0; note "youtube: left alone"
fi

if [[ $ASSUME_YES == 0 && -z $REMOVE_ARG ]]; then
  note "Apps are only removed when you name them here. Names to package ids: data/apps.txt"
  printf 'Apps to remove, space separated package names (Enter for none): ' >&2
  read -r extras
  EXTRA="$EXTRA $extras"
fi
if [[ $ASSUME_YES == 0 && -z $KEEP_ARG ]]; then
  printf 'Anything from the cleanup to keep, space separated package names (Enter for none): ' >&2
  read -r more
  KEEP="$KEEP $more"
fi

# awk, not xargs: xargs gives up on a stray quote and the whole list was dropped unnoticed.
KEEP=$(printf '%s\n' "$KEEP" | awk '{$1=$1; print}')
EXTRA=$(printf '%s\n' "$EXTRA" | awk '{$1=$1; print}')
# cleartv.conf is sourced by every script, so only package names may go into it: a quote
# would break every script, and $(...) would run as a command each time one starts.
for p in $KEEP $EXTRA; do
  [[ $p =~ ^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$ ]] ||
    die "'$p' is not a package name (like com.netflix.ninja); data/apps.txt maps app names to packages"
done

# A keep entry that is on no list would protect nothing; it is almost always a typo.
known=$(cat "$(fos packages.txt)" "$(fos alexa.txt)" "$(fos protected.txt)" "$(fos user-apps.txt)" 2>/dev/null |
  sed 's/#.*//' | awk 'NF {print $1}')
for k in $KEEP; do
  printf '%s\n' $known $EXTRA | grep -qx -- "$k" ||
    die "keep entry '$k' is on no list: clearTV never touches it, so leave it out (or fix the typo)"
done
never=$(list_of "$(fos never-disable.txt)" | awk '{print $1}')
for r in $EXTRA; do
  printf '%s\n' $never | grep -qx -- "$r" &&
    die "'$r' keeps the TV working (data/fireos/never-disable.txt), so clearTV will not remove it"
done

# Not asked: an advanced switch for one filter problem (docs/TROUBLESHOOTING.md). Keep a set value.
read_conf_key() {
  [[ -f $CONF ]] || return 0
  tr -d '\r' < "$CONF" | sed -n "s/^$1=//p" | tail -1 | sed 's/#.*//; s/^[[:space:]]*//; s/[[:space:]]*$//; s/^["'"'"']//; s/["'"'"']$//'
}
FILTER_AUTOSTART=$(read_conf_key FILTER_AUTOSTART)
FILTER_AUTOSTART=${FILTER_AUTOSTART:-1}
FILTER_ALWAYS_ON=$(read_conf_key FILTER_ALWAYS_ON)
FILTER_ALWAYS_ON=${FILTER_ALWAYS_ON:-1}
# Not asked. Resolver IPs for names the local list does not cover. Empty keeps the router.
if [[ $DNS_UPSTREAM_SET == 1 ]]; then
  DNS_UPSTREAM=$DNS_UPSTREAM_ARG
elif [[ -f $CONF ]]; then
  DNS_UPSTREAM=$(read_conf_key DNS_UPSTREAM)
else
  DNS_UPSTREAM=""
fi
DNS_UPSTREAM=$(printf '%s\n' "$DNS_UPSTREAM" | awk '{$1=$1; print}')
fallback_dns >/dev/null || exit 1
for v in PRIME ALEXA LAUNCHER DNSFILTER SYSTEM_DNS YOUTUBE FILTER_AUTOSTART FILTER_ALWAYS_ON; do
  case ${!v} in 0|1) ;; *) die "$v must be 0 or 1" ;; esac
done

if [[ $DRY_RUN == 1 ]]; then
  step "would write $CONF"
  note "REMOVE_EXTRA=\"$EXTRA\""
  note "KEEP_APPS=\"$KEEP\""
  note "PRIME=$PRIME ALEXA=$ALEXA LAUNCHER=$LAUNCHER DNSFILTER=$DNSFILTER SYSTEM_DNS=$SYSTEM_DNS YOUTUBE=$YOUTUBE"
  note "DNS_UPSTREAM=\"${DNS_UPSTREAM:-}\""
  exit 0
fi

CONF_TMP="$CONF.tmp.$$"
cat > "$CONF_TMP" <<EOF_CONF
# Written by scripts/configure.sh. Git-ignored; it describes this household, not the repo.
REMOVE_EXTRA="$EXTRA"
KEEP_APPS="$KEEP"
PRIME=$PRIME
ALEXA=$ALEXA
LAUNCHER=$LAUNCHER
DNSFILTER=$DNSFILTER
SYSTEM_DNS=$SYSTEM_DNS
YOUTUBE=$YOUTUBE
FILTER_AUTOSTART=$FILTER_AUTOSTART
FILTER_ALWAYS_ON=$FILTER_ALWAYS_ON
DNS_UPSTREAM="$DNS_UPSTREAM"
EOF_CONF

# Prove the file before replacing the existing config.
# shellcheck disable=SC1090
source "$CONF_TMP" || { rm -f "$CONF_TMP"; exit 1; }
for v in PRIME ALEXA LAUNCHER DNSFILTER SYSTEM_DNS YOUTUBE FILTER_AUTOSTART FILTER_ALWAYS_ON; do
  case ${!v} in 0|1) ;; *) rm -f "$CONF_TMP"; die "$v must be 0 or 1 in $CONF" ;; esac
done
mv "$CONF_TMP" "$CONF"

step "saved"
note "${CONF#$ROOT/}"
note "remove:  ${EXTRA:-nothing}"
note "keep:    ${KEEP:-nothing extra}"
note "prime=$PRIME alexa=$ALEXA launcher=$LAUNCHER dnsfilter=$DNSFILTER system_dns=$SYSTEM_DNS youtube=$YOUTUBE"
note "dns upstream: ${DNS_UPSTREAM:-the router}"
note "change any answer later by running this again"
