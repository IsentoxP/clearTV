#!/usr/bin/env bash
# Installs clearTV home on the TV and gives it the HOME button.
#   ./launcher/install.sh            install launcher/prebuilt/cleartv-home.apk, take over HOME
#   ./launcher/install.sh --build    build it first (glass-tools/build-apk.sh, Linux or WSL)
#   ./launcher/install.sh --apk F   install this APK file instead
#   ./launcher/install.sh --undo     hand HOME back to the TV's own launcher
#   ./launcher/install.sh --now-playing [off]   allow the Now playing card (or take it back)
# Pick the device with ADB_SERIAL when more than one is connected.
set -euo pipefail
ORIG_PWD=$PWD
cd "$(dirname "${BASH_SOURCE[0]}")"

PKG=tv.cleartv.home
GUARD=$PKG/$PKG.Guard
MEDIA=$PKG/$PKG.MediaAccess
OLD_GUARD=com.spocky.projengmenu/com.spocky.projengmenu.services.ProjectivyAccessibilityService
ADB=${ADB:-adb}

adb_() { "$ADB" ${ADB_SERIAL:+-s "$ADB_SERIAL"} "$@"; }
sh_() { adb_ shell "$@" </dev/null; }
installed() { sh_ pm path "$1" 2>/dev/null | grep -q '^package:'; }
# shellcheck disable=SC1091
source ../scripts/home.sh

mode=prebuilt
case ${1:-} in
  "") ;;
  --build) mode=build ;;
  --apk)
    mode=file
    APK=${2:?usage: install.sh --apk FILE}
    # Relative paths belong to the caller's directory, not launcher/.
    case $APK in
      /*|[A-Za-z]:/*|[A-Za-z]:\\*) ;;
      *) APK="$ORIG_PWD/$APK" ;;
    esac ;;
  --undo) mode=undo ;;
  --now-playing)
    mode=media
    case ${2:-on} in
      on) media=allow_listener ;;
      off) media=disallow_listener ;;
      *) echo "usage: $0 --now-playing [off]" >&2; exit 2 ;;
    esac ;;
  *) echo "usage: $0 [--build | --apk FILE | --undo | --now-playing [off]]" >&2; exit 2 ;;
esac

command -v "$ADB" >/dev/null || { echo "error: adb not found — install Android platform-tools" >&2; exit 1; }
state=$(adb_ get-state 2>/dev/null | tr -d '\r' || true)
[[ $state == device ]] || { echo "error: no TV connected (adb connect <tv-ip>:5555; set ADB_SERIAL if several)" >&2; exit 1; }

dev_sdk=$(sh_ getprop ro.build.version.sdk | tr -d '\r')
case $dev_sdk in ''|*[!0-9]*) dev_sdk=28 ;; esac
[[ $dev_sdk -ge 28 ]] || { echo "error: clearTV home needs Fire OS 7 or 8, or Android TV 9 and later (this TV: sdk $dev_sdk)" >&2; exit 1; }
os="Fire OS"
if ! on_fire; then os="this TV"; fi

# Some builds' `settings` command silently drops writes to enabled_accessibility_services
# (exit code 0, value unchanged); the settings content provider still takes them.
put_secure() {
  local got
  sh_ settings put secure "$1" "${2:-\"\"}"
  got=$(sh_ settings get secure "$1" | tr -d '\r')
  [[ $got == "$2" || ( -z $2 && $got == null ) ]] && return 0
  sh_ content insert --uri content://settings/secure --bind "name:s:$1" --bind "value:s:$2"
}

# Puts $1 (or nothing) in place of any launcher's service, keeping every other service.
set_guard() {
  local cur
  orig=$(sh_ settings get secure enabled_accessibility_services | tr -d '\r')
  [[ $orig == null ]] && orig=
  orig_on=$(sh_ settings get secure accessibility_enabled | tr -d '\r')
  [[ $orig_on == 1 ]] || orig_on=0
  cur=$(printf '%s' "$orig" | tr ':' '\n' | { grep -vxF -e "$GUARD" -e "$PKG/.Guard" -e "$OLD_GUARD" -e '' || true; } | paste -sd: -)
  if [[ -n ${1:-} ]]; then cur=${cur:+$cur:}$1; fi
  # Clearing first makes the accessibility manager rebind a service whose process died, and
  # an AFTDCT31 on PS7685.4487N bound nothing until accessibility_enabled itself went 0 -> 1
  # (#209). The other services live only in $orig meanwhile: if this is cut short, the trap
  # puts them back.
  trap 'put_secure enabled_accessibility_services "$orig" || true; put_secure accessibility_enabled "$orig_on" || true' EXIT
  trap 'exit 130' INT TERM
  put_secure accessibility_enabled 0
  put_secure enabled_accessibility_services ""
  sleep 1
  if [[ -n $cur ]]; then
    put_secure enabled_accessibility_services "$cur"
    put_secure accessibility_enabled 1
  else
    put_secure accessibility_enabled 0
  fi
  trap - EXIT INT TERM
}

# Android names the apps that play something only to an app with notification access. clearTV
# home reads no notification (MediaAccess.java), but the access is broad, so it is asked for here
# and never granted by a plain install.
if [[ $mode == media ]]; then
  installed $PKG || { echo "error: clearTV home is not installed on this TV" >&2; exit 1; }
  sh_ cmd notification $media $MEDIA
  has=$(sh_ settings get secure enabled_notification_listeners | tr -d '\r')
  if [[ $media == allow_listener && $has != *"$PKG/"* ]]; then
    echo "error: this TV did not grant notification access" >&2
    exit 1
  fi
  if [[ $media == allow_listener ]]; then
    echo "Now playing card allowed. Press HOME once; it shows while an app plays in the background."
  else
    echo "Now playing card: access taken back"
  fi
  exit 0
fi

if [[ $mode == undo ]]; then
  sh_ cmd notification disallow_listener $MEDIA >/dev/null 2>&1 || true
  sh_ am force-stop $PKG >/dev/null 2>&1 || true
  sh_ appops set $PKG AUTO_START default >/dev/null 2>&1 || true
  sh_ appops set $PKG GET_USAGE_STATS default >/dev/null 2>&1 || true
  set_futurity off
  set_guard ""
  sh_ dumpsys deviceidle whitelist -$PKG >/dev/null 2>&1 || true
  if ! on_fire; then restore_home; fi
  sh_ am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1 || true
  echo "HOME handed back to the TV's own launcher (clearTV home stays installed: adb uninstall $PKG)"
  exit 0
fi

build_apk() {
  bash ../glass-tools/build-apk.sh
  APK=prebuilt/cleartv-home.apk
}

# adb ends its output with a blank line, so take the line that carries the result.
install_apk() {
  out=$(adb_ install -r "$APK" 2>&1 | grep -m1 -E 'Success|Failure|failed' || true)
}

if [[ $mode == build ]]; then
  build_apk
elif [[ $mode == file ]]; then
  [[ -f $APK ]] || { echo "error: $APK not found" >&2; exit 1; }
else
  APK=prebuilt/cleartv-home.apk
  [[ -f $APK ]] || { echo "error: $APK not found (build it: ./launcher/install.sh --build)" >&2; exit 1; }
fi

install_apk
case $out in
  *Success*) ;;
  *INSTALL_FAILED_UPDATE_INCOMPATIBLE*)
    echo "error: the installed clearTV home was signed with a different key." >&2
    echo "  this build's key cannot update it." >&2
    echo "  Replacing it means uninstalling it (adb uninstall $PKG), which deletes its settings;" >&2
    echo "  on Fire OS 8 they cannot be backed up over adb first." >&2
    exit 1 ;;
  *) echo "error: adb install failed: $(printf '%s' "$out" | tail -1)" >&2; exit 1 ;;
esac
echo "installed $PKG"

sh_ dumpsys deviceidle whitelist +$PKG >/dev/null
# TCL's TclAppBoot refuses to bind the Guard of an app without the AUTO_START app-op (#176).
# Builds without that op refuse the name. App-ops reach the disk lazily, so it is written
# now, before a reboot can drop it.
sh_ appops set $PKG AUTO_START allow >/dev/null 2>&1 || true
# Guard.unseenHome asks which screen came up last (manifest: PACKAGE_USAGE_STATS).
sh_ appops set $PKG GET_USAGE_STATS allow >/dev/null 2>&1 || true
sh_ appops write-settings >/dev/null 2>&1 || true

if ! on_fire; then
  echo "note: this is not a Fire TV. clearTV home on other Android TVs is experimental."
  remember_home
fi
sh_ cmd package set-home-activity $PKG/.Home >/dev/null 2>&1 || true
set_futurity on
set_guard $GUARD
sleep 2
# The setting alone proves nothing: Fire OS decides whether the service is bound.
# The dump names the service by its label, not its package, so match the label inside the
# current user's bound-services section (same parser verify.sh uses). Right after a fresh
# install a Fire TV Cube took about 8 s to bind it.
source ../scripts/accessibility.sh
user=$(sh_ am get-current-user | tr -d '\r')
bound=0
# A Hisense AFTHA001 left the first enable unbound, and a second run bound it at once (PR #193);
# an Insignia AFTDCT31 with parental controls on needed a third (PR #224). So the service is
# switched off and on twice more before this gives up.
for attempt in 1 2 3; do
  [[ $attempt -gt 1 ]] && { echo "the HOME guard is not bound yet; switching it off and on again"; set_guard $GUARD; }
  for _ in $(seq 1 15); do
    if sh_ dumpsys accessibility | guard_bound "${user:-0}"; then bound=1; break; fi
    sleep 1
  done
  [[ $bound == 1 ]] && break
done
if [[ $bound == 0 ]]; then
  echo "error: $os did not bind the HOME guard ($GUARD)." >&2
  denied=$(sh_ logcat -d -b all | grep A11yAuthorizer | grep -c "$PKG" || true)
  if [[ ${denied:-0} -gt 0 ]]; then
    echo "  this build only runs accessibility services Amazon trusts (FireOSFwk A11yAuthorizer)," >&2
    echo "  so HOME cannot be taken over here. clearTV home stays installed as a normal app;" >&2
    echo "  remove it with: adb uninstall $PKG" >&2
  else
    echo "  if parental controls are on, turn them off (Settings > Preferences > Parental Controls)" >&2
    echo "  and run this again; that is what stopped it on an AFTTI43 (issue #123)" >&2
  fi
  set_futurity off
  set_guard ""
  if ! on_fire; then restore_home; fi
  exit 1
fi
start_home $PKG/.Home
if installed com.spocky.projengmenu; then
  echo "note: Projectivy is still installed but no longer used — adb uninstall com.spocky.projengmenu"
fi

sleep 2
printf 'accessibility: %s\n' "$(sh_ settings get secure enabled_accessibility_services | tr -d '\r')"
win=$(sh_ dumpsys window | tr -d '\r' || true)
focus=$(printf '%s\n' "$win" | grep -m1 mCurrentFocus | sed 's/.* u0 //; s/}$//' || true)
printf 'front window:  %s\n' "${focus:-unknown}"
