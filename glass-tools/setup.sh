#!/usr/bin/env bash
# One-time setup on Ubuntu 24.04 (including WSL): install build tools and patch Android stubs.
set -euo pipefail
SUDO=; [[ $(id -u) == 0 ]] || SUDO=sudo
PKGS=(aapt apksigner zipalign libandroid-23-java android-framework-res dalvik-exchange proguard-cli
  libasm-java zip openjdk-17-jdk-headless)

# Mirrors sometimes stall. Only the downloads are limited and retried, never a running installation.
# APT_LIMIT: seconds per download command, 0 = no limit (CI sets it).
apt_net() {
  $SUDO timeout --foreground -k 10 "${APT_LIMIT:-0}" \
    apt-get -o Acquire::Retries=3 -o Acquire::http::Timeout=20 -o Acquire::https::Timeout=20 "$@"
}
for try in 1 2 3; do
  echo "downloading build tools (attempt $try of 3)"
  if apt_net update -qq && apt_net install -y -qq --no-install-recommends --download-only "${PKGS[@]}" >/dev/null; then break; fi
  [[ $try != 3 ]] || { echo "download failed three times, please try again later" >&2; exit 1; }
  sleep 3
done
echo "installing build tools"
$SUDO env DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends "${PKGS[@]}" >/dev/null

source "$(dirname "${BASH_SOURCE[0]}")/env.sh"
mkdir -p "$OUT/tool"
"$J/javac" -cp /usr/share/java/asm.jar -d "$OUT/tool" "$T/PatchJar.java"
"$J/java" -cp "$OUT/tool:/usr/share/java/asm.jar" PatchJar /usr/lib/android-sdk/platforms/android-23/android.jar "$JAR"
echo "done: $JAR"
