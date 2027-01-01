#!/bin/bash
# Play Console 内部テスト用 AAB を手作業で作るスクリプト。
# 先に build-manual.sh を実行して dex とマージ済みマニフェストを用意すること。
# 生成物: HighwayNavi.aab（統一鍵で署名。Play ではアップロード鍵として使う想定）
set -e
cd "$(dirname "$0")"
TC="${ANDROID_TOOLCHAIN:-$HOME/workspace/android-toolchain}"
export JAVA_HOME="${JAVA_HOME:-$TC/jdk}"
BT="$TC/sdk/build-tools/36.0.0"
AJAR="$TC/sdk/platforms/android-36/android.jar"
PATH="$JAVA_HOME/bin:$BT:$PATH"
OUT=build-manual
AAB_OUT=build-aab
BUNDLETOOL="$TC/dl/bundletool-all-1.18.3.jar"

if [ ! -f "$OUT/dex/classes.dex" ] || [ ! -f "$OUT/AndroidManifest.xml" ]; then
  echo "ERROR: run build-manual.sh first" >&2
  exit 1
fi
if [ ! -f "$BUNDLETOOL" ]; then
  echo "ERROR: bundletool not found: $BUNDLETOOL" >&2
  exit 1
fi

chmod -R u+rwX "$AAB_OUT" 2>/dev/null || true
rm -rf "$AAB_OUT"; mkdir -p "$AAB_OUT/base/manifest" "$AAB_OUT/base/dex"

echo "[1/4] aapt2 link (proto format)"
EXTRA_PACKAGES=""
RES_ZIPS=()
for aar in libs/*.aar; do
  name="$(basename "$aar" .aar)"
  pkg="$(grep -o 'package="[^"]*"' "$OUT/libs/$name/AndroidManifest.xml" | head -1 | cut -d'"' -f2)"
  if [ -n "$pkg" ]; then
    EXTRA_PACKAGES="${EXTRA_PACKAGES:+$EXTRA_PACKAGES:}$pkg"
  fi
  if [ -f "$OUT/$name-res.zip" ]; then
    RES_ZIPS+=("$OUT/$name-res.zip")
  fi
done
aapt2 link --proto-format -o "$AAB_OUT/proto.apk" -I "$AJAR" \
  --manifest "$OUT/AndroidManifest.xml" \
  --min-sdk-version 26 --target-sdk-version 36 \
  --version-code 12 --version-name 0.12 --auto-add-overlay \
  --extra-packages "$EXTRA_PACKAGES" \
  "$OUT/app-res.zip" "${RES_ZIPS[@]}"

echo "[2/4] assemble base module"
(cd "$AAB_OUT" && unzip -q -o proto.apk -d proto && \
  mv proto/AndroidManifest.xml base/manifest/AndroidManifest.xml && \
  mv proto/res base/res && mv proto/resources.pb base/resources.pb)
cp "$OUT/dex/classes"*.dex "$AAB_OUT/base/dex/"
# Java resources go under base/root/ in an AAB (AGP does the same);
# without car-app-api.level the Car App Library handshake dies in getAppInfo.
mkdir -p "$AAB_OUT/base/root"
cp -r "$OUT/java-resources/." "$AAB_OUT/base/root/"
if [ ! -f "$AAB_OUT/base/root/car-app-api.level" ]; then
  echo "ERROR: car-app-api.level missing from AAB base/root" >&2
  exit 1
fi
(cd "$AAB_OUT/base" && zip -q -r ../base.zip .)

echo "[3/4] bundletool build-bundle + validate"
java -jar "$BUNDLETOOL" build-bundle --modules="$AAB_OUT/base.zip" \
  --output="$AAB_OUT/unsigned.aab" --overwrite
java -jar "$BUNDLETOOL" validate --bundle="$AAB_OUT/unsigned.aab"

echo "[4/4] sign (unified key as upload key)"
UNIFIED_KS="${MUSE_UNIFIED_KS:-$HOME/workspace/signing/muse-unified.keystore}"
UNIFIED_PW_FILE="${MUSE_UNIFIED_PW_FILE:-$HOME/workspace/signing/.keystore-password}"
if [ ! -f "$UNIFIED_KS" ] || [ ! -f "$UNIFIED_PW_FILE" ]; then
  echo "ERROR: unified signing key not found: $UNIFIED_KS" >&2
  exit 1
fi
MUSE_KS_PASS="$(head -n 1 "$UNIFIED_PW_FILE")"
export MUSE_KS_PASS
cp "$AAB_OUT/unsigned.aab" HighwayNavi.aab
jarsigner -keystore "$UNIFIED_KS" -storepass:env MUSE_KS_PASS \
  -keypass:env MUSE_KS_PASS -sigalg SHA256withRSA -digestalg SHA-256 \
  HighwayNavi.aab muse
unset MUSE_KS_PASS
jarsigner -verify HighwayNavi.aab
java -jar "$BUNDLETOOL" validate --bundle=HighwayNavi.aab
ls -la HighwayNavi.aab
