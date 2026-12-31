#!/usr/bin/env bash
set -euo pipefail

PROJ="$(cd "$(dirname "$0")" && pwd)"
ANDROID_JAR="${ANDROID_JAR:-$PROJ/sdk/android.jar}"
KEYSTORE="${KEYSTORE:-$PROJ/doomchat-dev.jks}"
KS_ALIAS="${KS_ALIAS:-doomchat}"
OUT_APK="${OUT_APK:-$PROJ/DoomChat-v2.14.0-hybrid.apk}"
VERSION_CODE="${VERSION_CODE:-19}"
VERSION_NAME="${VERSION_NAME:-2.14.0}"
BUILD_DIR="$PROJ/build"

if [ ! -f "$ANDROID_JAR" ]; then
  echo "Missing android.jar at: $ANDROID_JAR"
  echo "Download API 34/35 android.jar and place it at $PROJ/sdk/android.jar (or set ANDROID_JAR=/path/to/android.jar)."
  exit 1
fi

if [ ! -f "$KEYSTORE" ]; then
  echo "Missing signing keystore at: $KEYSTORE"
  echo "Generate one with keytool or set KEYSTORE=/path/to/your.jks."
  exit 1
fi

if [ -z "${KS_PASS:-}" ]; then
  read -rsp "Keystore password: " KS_PASS
  echo
fi
KEY_PASS="${KEY_PASS:-$KS_PASS}"

rm -rf "$BUILD_DIR"
mkdir -p "$BUILD_DIR/gen" "$BUILD_DIR/classes" "$BUILD_DIR/res_flat" "$BUILD_DIR/dex"

echo "1/5 Compiling resources with aapt2..."
aapt2 compile --dir "$PROJ/app/src/main/res" -o "$BUILD_DIR/res_flat/resources.zip"

echo "2/5 Linking resources & manifest..."
aapt2 link \
  -I "$ANDROID_JAR" \
  --manifest "$PROJ/app/src/main/AndroidManifest.xml" \
  --java "$BUILD_DIR/gen" \
  --min-sdk-version 24 \
  --target-sdk-version 34 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  -o "$BUILD_DIR/unsigned.apk" \
  "$BUILD_DIR/res_flat/resources.zip"

echo "3/5 Compiling Java sources with javac..."
find "$PROJ/app/src/main/java" "$BUILD_DIR/gen" -name "*.java" > "$BUILD_DIR/sources.txt"
javac -source 11 -target 11 -cp "$ANDROID_JAR" -d "$BUILD_DIR/classes" @"$BUILD_DIR/sources.txt"

echo "4/5 Converting bytecode to DEX with d8..."
d8 --min-api 24 --lib "$ANDROID_JAR" --output "$BUILD_DIR/dex" $(find "$BUILD_DIR/classes" -name "*.class")

echo "5/5 Packaging, 4-byte aligning, and signing APK..."
python3 - "$BUILD_DIR/unsigned.apk" "$BUILD_DIR/dex/classes.dex" "$BUILD_DIR/aligned.apk" <<'PYEOF'
import sys, zipfile
src, dex_path, dst = sys.argv[1], sys.argv[2], sys.argv[3]
with zipfile.ZipFile(src, "r") as zin, zipfile.ZipFile(dst, "w") as zout:
    for info in zin.infolist():
        data = zin.read(info.filename)
        ni = zipfile.ZipInfo(info.filename, date_time=info.date_time)
        ni.compress_type = info.compress_type
        ni.external_attr = info.external_attr
        if info.compress_type == zipfile.ZIP_STORED:
            cur = zout.fp.tell()
            hdr = 30 + len(ni.filename.encode("utf-8"))
            pad = (4 - ((cur + hdr) % 4)) % 4
            if pad:
                ni.extra = b"\x00" * pad
        zout.writestr(ni, data)
    with open(dex_path, "rb") as df:
        zout.writestr("classes.dex", df.read(), compress_type=zipfile.ZIP_DEFLATED)
PYEOF

KS_PASS="$KS_PASS" KEY_PASS="$KEY_PASS" apksigner sign \
  --ks "$KEYSTORE" \
  --ks-key-alias "$KS_ALIAS" \
  --ks-pass env:KS_PASS \
  --key-pass env:KEY_PASS \
  --out "$OUT_APK" \
  "$BUILD_DIR/aligned.apk"

apksigner verify "$OUT_APK"
echo "Built & verified: $OUT_APK"
