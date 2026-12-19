#!/usr/bin/env bash
# Builds launcher/prebuilt/cleartv-home.apk using standard Ubuntu packages (no Android SDK needed).
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/env.sh"; need_jar
KS=${CLEARTV_KEYSTORE:-$L/release.keystore}
# The key password stays off the repository: CLEARTV_KEYPASS, or launcher/release.keypass (git-ignored).
KP=${CLEARTV_KEYPASS:-}
if [[ -z $KP && -f $L/release.keypass ]]; then
  KP=$(tr -d '\r\n' < "$L/release.keypass")
fi
if [[ ! -f $KS ]]; then
  cat >&2 <<EOF
$KS not found. Without the original keystore you cannot update an already-installed APK in place.
To build with your own signing key (one-time):
  keytool -genkeypair -keystore "$KS" -alias home -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=clearTV home"
Then set CLEARTV_KEYPASS (or put the password in launcher/release.keypass) and run this script again.
EOF
  exit 1
fi
[[ -n $KP ]] || { echo "Keystore password missing: set CLEARTV_KEYPASS or create launcher/release.keypass." >&2; exit 1; }
source "$L/version.env"
B=$(mktemp -d); trap 'rm -rf "$B"' EXIT; mkdir -p "$B/gen" "$B/classes"
aapt2 compile --dir "$L/res" -o "$B/res.zip"
aapt2 link -I "$FRAMEWORK" --manifest "$L/AndroidManifest.xml" -A "$L/assets" "$B/res.zip" --min-sdk-version 28 \
  --target-sdk-version 28 --version-code "$VERSION_CODE" --version-name "$VERSION" --java "$B/gen" -o "$B/app.apk"
find "$L/src" "$B/gen" -name '*.java' -printf '"%p"\n' > "$B/sources"
"$J/javac" --release 8 -Xlint:all -Xlint:-options -Werror -encoding UTF-8 -classpath "$JAR" -d "$B/classes" @"$B/sources"
"$J/jar" cf "$B/in.jar" -C "$B/classes" .
# dx does not support Java 8 lambdas: ProGuard backports them to Java 7 bytecode without modifying anything else.
cat > "$B/pg.txt" <<P
-injars "$B/in.jar"
-outjars "$B/out.jar"
-libraryjars "$JAR"
-target 1.7
-dontshrink
-dontoptimize
-dontobfuscate
-dontnote
-dontwarn java.lang.invoke.**
-dontwarn com.android.internal.**
-keepattributes Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable,Exceptions
P
proguard @"$B/pg.txt" > "$B/pg.log" 2>&1 || { tail -30 "$B/pg.log"; exit 1; }
dalvik-exchange --dex --min-sdk-version=28 --output="$B/classes.dex" "$B/out.jar"
(cd "$B" && zip -q -X app.apk classes.dex)
zipalign -f -p 4 "$B/app.apk" "$B/aligned.apk"
mkdir -p "$L/prebuilt"; APK=$L/prebuilt/cleartv-home.apk
apksigner sign --ks "$KS" --ks-pass "pass:$KP" --key-pass "pass:$KP" --out "$APK" "$B/aligned.apk"
rm -f "$APK.idsig"
apksigner verify --print-certs "$APK" | grep SHA-256
ls -l "$APK"
