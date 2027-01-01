#!/usr/bin/env bash
set -euo pipefail

PROJ="$(cd "$(dirname "$0")" && pwd)"
if [ -z "${ANDROID_JAR:-}" ]; then
  if [ -f "$PROJ/sdk/android-36.jar" ]; then
    ANDROID_JAR="$PROJ/sdk/android-36.jar"
  else
    ANDROID_JAR="$PROJ/sdk/android.jar"
  fi
fi
BUNDLETOOL="${BUNDLETOOL:-$PROJ/sdk/bundletool.jar}"
KEYSTORE="${KEYSTORE:-$PROJ/doomchat-dev.jks}"
KS_ALIAS="${KS_ALIAS:-doomchat}"
OUT_APK="${OUT_APK:-$PROJ/DoomChat-v2.18.0.apk}"
OUT_AAB="${OUT_AAB:-$PROJ/DoomChat-v2.18.0.aab}"
VERSION_CODE="${VERSION_CODE:-25}"
VERSION_NAME="${VERSION_NAME:-2.18.0}"
TARGET_SDK="${TARGET_SDK:-36}"
BUILD_DIR="$PROJ/build"

if [ ! -f "$ANDROID_JAR" ]; then
  echo "Missing android.jar at: $ANDROID_JAR"
  echo "Download API 36 android.jar and place it at $PROJ/sdk/android-36.jar (or set ANDROID_JAR=/path/to/android.jar)."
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

echo "1/6 Compiling resources with aapt2..."
aapt2 compile --dir "$PROJ/app/src/main/res" -o "$BUILD_DIR/res_flat/resources.zip"

echo "2/6 Linking resources & manifest (targetSdk $TARGET_SDK)..."
aapt2 link \
  -I "$ANDROID_JAR" \
  --manifest "$PROJ/app/src/main/AndroidManifest.xml" \
  --java "$BUILD_DIR/gen" \
  --min-sdk-version 24 \
  --target-sdk-version "$TARGET_SDK" \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  -o "$BUILD_DIR/unsigned.apk" \
  "$BUILD_DIR/res_flat/resources.zip"

echo "3/6 Compiling Java sources with javac..."
find "$PROJ/app/src/main/java" "$BUILD_DIR/gen" -name "*.java" > "$BUILD_DIR/sources.txt"
javac -source 11 -target 11 -cp "$ANDROID_JAR" -d "$BUILD_DIR/classes" @"$BUILD_DIR/sources.txt"

echo "4/6 Converting bytecode to DEX with d8..."
d8 --min-api 24 --lib "$ANDROID_JAR" --output "$BUILD_DIR/dex" $(find "$BUILD_DIR/classes" -name "*.class")

echo "5/6 Packaging, 4-byte aligning, and signing APK..."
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
echo "Built & verified APK: $OUT_APK"

if [ -f "$BUNDLETOOL" ] && command -v jarsigner >/dev/null 2>&1; then
  echo "6/6 Building & signing Play Store App Bundle (.aab)..."
  aapt2 link \
    --proto-format \
    -I "$ANDROID_JAR" \
    --manifest "$PROJ/app/src/main/AndroidManifest.xml" \
    --min-sdk-version 24 \
    --target-sdk-version "$TARGET_SDK" \
    --version-code "$VERSION_CODE" \
    --version-name "$VERSION_NAME" \
    -o "$BUILD_DIR/proto.apk" \
    "$BUILD_DIR/res_flat/resources.zip"

  python3 - "$BUILD_DIR/proto.apk" "$BUILD_DIR/dex/classes.dex" "$BUILD_DIR/base.zip" <<'PYEOF'
import sys, zipfile
proto_apk, dex_path, base_zip = sys.argv[1], sys.argv[2], sys.argv[3]
with zipfile.ZipFile(proto_apk, "r") as zin, zipfile.ZipFile(base_zip, "w", zipfile.ZIP_DEFLATED) as zout:
    for info in zin.infolist():
        name = info.filename
        data = zin.read(name)
        if name == "AndroidManifest.xml":
            zout.writestr("manifest/AndroidManifest.xml", data)
        elif name == "resources.pb" or name.startswith("res/"):
            zout.writestr(name, data)
    with open(dex_path, "rb") as df:
        zout.writestr("dex/classes.dex", df.read())
PYEOF

  rm -f "$OUT_AAB"
  java -jar "$BUNDLETOOL" build-bundle \
    --modules="$BUILD_DIR/base.zip" \
    --output="$OUT_AAB"

  KS_PASS="$KS_PASS" KEY_PASS="$KEY_PASS" jarsigner -sigalg SHA256withRSA -digestalg SHA-256 \
    -keystore "$KEYSTORE" \
    -storepass:env KS_PASS \
    -keypass:env KEY_PASS \
    "$OUT_AAB" "$KS_ALIAS" >/dev/null

  java -jar "$BUNDLETOOL" validate --bundle="$OUT_AAB"
  echo "Built & validated AAB: $OUT_AAB"
else
  echo "6/6 Skipping .aab build (bundletool.jar or jarsigner missing)."
fi
