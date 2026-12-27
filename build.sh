#!/data/data/com.termux/files/usr/bin/bash
# RASVEX AI Agent — Termux native APK build (aapt2 + javac + d8 + apksigner)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
ANDROID_JAR="${ANDROID_JAR:-$HOME/android-sdk/platforms/android-36/android.jar}"
VERSION_NAME="${VERSION_NAME:-1.2.0}"
VERSION_CODE="${VERSION_CODE:-3}"
MIN_SDK=23
TARGET_SDK=34
BUILD="$ROOT/build/manual"
OUT_DIR="$ROOT/app/build/outputs/apk"
OUT_APK="$OUT_DIR/RASVEX-AI-Agent.apk"

if [ ! -f "$ANDROID_JAR" ]; then
  echo "ERROR: android.jar not found at $ANDROID_JAR" >&2
  echo "Download platform-36 from https://dl.google.com/android/repository/platform-36_r02.zip and extract android-36/android.jar there." >&2
  exit 1
fi

command -v aapt2 >/dev/null || { echo "aapt2 missing"; exit 1; }
command -v javac >/dev/null || { echo "javac missing"; exit 1; }
command -v d8 >/dev/null || { echo "d8 missing"; exit 1; }
command -v apksigner >/dev/null || { echo "apksigner missing"; exit 1; }

echo "==> Cleaning $BUILD"
rm -rf "$BUILD"
mkdir -p "$BUILD"/{res,gen,classes,dex,manifest}
mkdir -p "$OUT_DIR"

echo "==> Preparing manifest"
python3 - "$ROOT/app/src/main/AndroidManifest.xml" "$BUILD/manifest/AndroidManifest.xml" <<'PY'
import sys
src, dst = sys.argv[1], sys.argv[2]
text = open(src, encoding="utf-8").read()
if 'package=' not in text.split('>', 1)[0]:
    text = text.replace('<manifest xmlns:android="http://schemas.android.com/apk/res/android"',
                        '<manifest xmlns:android="http://schemas.android.com/apk/res/android"\n    package="com.rashd.rasvex"', 1)
open(dst, "w", encoding="utf-8").write(text)
PY

echo "==> Compiling resources (aapt2 compile)"
aapt2 compile --dir "$ROOT/app/src/main/res" -o "$BUILD/res/compiled.zip"

echo "==> Linking resources (aapt2 link)"
aapt2 link \
  -o "$BUILD/base.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$BUILD/manifest/AndroidManifest.xml" \
  --java "$BUILD/gen" \
  --min-sdk-version "$MIN_SDK" \
  --target-sdk-version "$TARGET_SDK" \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  "$BUILD/res/compiled.zip"

echo "==> Compiling Java sources (javac)"
find "$ROOT/app/src/main/java" "$BUILD/gen" -name '*.java' | sort > "$BUILD/sources.txt"
javac --release 11 -encoding UTF-8 -Xlint:-options \
  -cp "$ANDROID_JAR" \
  -d "$BUILD/classes" \
  @"$BUILD/sources.txt"

echo "==> Dexing (d8)"
find "$BUILD/classes" -name '*.class' | sort > "$BUILD/classes.txt"
d8 --release --min-api "$MIN_SDK" --lib "$ANDROID_JAR" \
  --output "$BUILD/dex" @"$BUILD/classes.txt"

echo "==> Packaging dex"
cp "$BUILD/base.apk" "$BUILD/unaligned.apk"
( cd "$BUILD/dex" && zip -q -j "$BUILD/unaligned.apk" classes.dex )

echo "==> Aligning (zipalign)"
python3 "$ROOT/scripts/zipalign.py" "$BUILD/unaligned.apk" "$BUILD/aligned.apk" 4

echo "==> Signing APK"
KEYSTORE="${RASVEX_KEYSTORE:-$HOME/.android/rasvex-release.jks}"
KS_PASS="${RASVEX_KS_PASS:-rasvex2026}"
KS_ALIAS="${RASVEX_KS_ALIAS:-rasvex}"
if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  echo "    generating signing key: $KEYSTORE"
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" \
    -storepass "$KS_PASS" \
    -keypass "$KS_PASS" \
    -alias "$KS_ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=RASVEX, OU=V4Z RASHED, O=RASVEX, L=Dhaka, C=BD" >/dev/null 2>&1
fi

apksigner sign \
  --ks "$KEYSTORE" \
  --ks-pass "pass:$KS_PASS" \
  --key-pass "pass:$KS_PASS" \
  --ks-key-alias "$KS_ALIAS" \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --v4-signing-enabled false \
  --out "$OUT_APK" \
  "$BUILD/aligned.apk"
rm -f "$OUT_APK.idsig"

echo "==> Verifying signature"
apksigner verify --verbose --print-certs "$OUT_APK"

echo "==> Checking APK with aapt2"
aapt2 dump badging "$OUT_APK" > "$BUILD/badging.txt"
head -n 12 "$BUILD/badging.txt"

ls -lh "$OUT_APK"
echo "BUILD SUCCESS: $OUT_APK"
