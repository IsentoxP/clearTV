#!/usr/bin/env bash
# One-time setup on Ubuntu 24.04 (including WSL): install build tools and patch Android stubs.
set -euo pipefail
SUDO=; [[ $(id -u) == 0 ]] || SUDO=sudo
$SUDO apt-get update -qq
$SUDO env DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends aapt apksigner zipalign \
  libandroid-23-java android-framework-res dalvik-exchange proguard-cli libasm-java zip \
  openjdk-17-jdk-headless >/dev/null
source "$(dirname "${BASH_SOURCE[0]}")/env.sh"
mkdir -p "$OUT/tool"
"$J/javac" -cp /usr/share/java/asm.jar -d "$OUT/tool" "$T/PatchJar.java"
"$J/java" -cp "$OUT/tool:/usr/share/java/asm.jar" PatchJar /usr/lib/android-sdk/platforms/android-23/android.jar "$JAR"
echo "done: $JAR"
