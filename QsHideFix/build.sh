#!/usr/bin/env bash
# Builds QsHideFix.apk without Gradle, using Android build-tools + JDK 17.
# Usage: ANDROID_HOME=/path/to/sdk JAVA_HOME=/path/to/jdk17 ./build.sh
set -euo pipefail

: "${ANDROID_HOME:?set ANDROID_HOME to an Android SDK containing platforms/android-33 and build-tools/34.0.0}"
: "${JAVA_HOME:?set JAVA_HOME to a JDK 17+}"

ROOT="$(cd "$(dirname "$0")" && pwd)"
ANDROID_JAR="$ANDROID_HOME/platforms/android-33/android.jar"
BT="$ANDROID_HOME/build-tools/34.0.0"
OUT="$ROOT/build"
APK_NAME="QsHideFix.apk"

rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/apk"

# 1. Compile Java sources against android.jar (Java 8 bytecode).
"$JAVA_HOME/bin/javac" -source 8 -target 8 -Xlint:-options \
    -bootclasspath "$ANDROID_JAR" -classpath "$ANDROID_JAR" \
    -d "$OUT/classes" $(find "$ROOT/src" -name '*.java')

# 2. Link manifest/resources into a base APK.
"$BT/aapt2" link -o "$OUT/apk/base-unsigned.apk" \
    -I "$ANDROID_JAR" --manifest "$ROOT/AndroidManifest.xml"

# 3. Dex the class files.
"$BT/d8" --release --lib "$ANDROID_JAR" \
    --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')

# 4. Add classes.dex to the APK.
python3 - "$OUT/apk/base-unsigned.apk" "$OUT/dex/classes.dex" <<'PY'
import sys, zipfile
apk, dex = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(apk, 'a', compression=zipfile.ZIP_DEFLATED) as z:
    z.write(dex, 'classes.dex')
PY

# 5. Align.
"$BT/zipalign" -f -p 4 "$OUT/apk/base-unsigned.apk" "$OUT/apk/base-aligned.apk"

# 6. Sign with a local debug keystore (created once).
KS="$ROOT/qshidefix.keystore"
if [ ! -f "$KS" ]; then
    "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KS" -alias qshidefix \
        -keyalg RSA -keysize 2048 -validity 10000 \
        -storepass android -keypass android -dname "CN=QsHideFix"
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
    --v1-signing-enabled true --v2-signing-enabled true \
    --out "$ROOT/$APK_NAME" "$OUT/apk/base-aligned.apk"

"$BT/apksigner" verify --verbose "$ROOT/$APK_NAME"
echo "Built: $ROOT/$APK_NAME"
