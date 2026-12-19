# Sourced by the other build scripts: paths and JDK 17.
T=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
ROOT=$(dirname "$T"); L=$ROOT/launcher; OUT=$T/out
JAR=$OUT/android-patched.jar
FRAMEWORK=/usr/share/android-framework-res/framework-res.apk
unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS || true
JAVA_HOME=
for d in /usr/lib/jvm/java-17-openjdk-*; do
  if [[ -x $d/bin/javac ]]; then export JAVA_HOME=$d; break; fi
done
[[ -n $JAVA_HOME ]] || { echo "JDK 17 missing: run glass-tools/setup.sh first" >&2; exit 1; }
J=$JAVA_HOME/bin
mkdir -p "$OUT"
need_jar() { [[ -f $JAR ]] || { echo "$JAR missing: run glass-tools/setup.sh first" >&2; exit 1; }; }
