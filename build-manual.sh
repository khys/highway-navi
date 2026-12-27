#!/bin/bash
# Gradleを使わず Android SDK build-tools だけで APK を作るスクリプト。
# この環境では Gradle が Maven に到達できないため、依存 AAR/JAR は
# tools/fetch-deps.py が curl で libs/ に取得し、ここで手作業で結合する
# (リソース結合・マニフェスト結合・dex化)。
# バージョン: versionCode 10 / versionName 0.10 (AndroidManifest と合わせて変更)
set -e
cd "$(dirname "$0")"
TC="${ANDROID_TOOLCHAIN:-$HOME/workspace/android-toolchain}"
export JAVA_HOME="${JAVA_HOME:-$TC/jdk}"
BT="$TC/sdk/build-tools/36.0.0"
AJAR="$TC/sdk/platforms/android-36/android.jar"
PATH="$JAVA_HOME/bin:$BT:$PATH"
OUT=build-manual
chmod -R u+rwX "$OUT" 2>/dev/null || true
rm -rf "$OUT"; mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/libs"

if [ ! -f libs/deps.txt ]; then
  echo "[0/7] fetch dependencies"
  python3 tools/fetch-deps.py
fi

echo "[1/7] extract AARs"
EXTRA_PACKAGES=""
RES_ZIPS=()
for aar in libs/*.aar; do
  name="$(basename "$aar" .aar)"
  mkdir -p "$OUT/libs/$name"
  (cd "$OUT/libs/$name" && unzip -q -o "../../../$aar")
  pkg="$(grep -o 'package="[^"]*"' "$OUT/libs/$name/AndroidManifest.xml" | head -1 | cut -d'"' -f2)"
  if [ -n "$pkg" ]; then
    EXTRA_PACKAGES="${EXTRA_PACKAGES:+$EXTRA_PACKAGES:}$pkg"
  fi
  if [ -d "$OUT/libs/$name/res" ] && [ -n "$(find "$OUT/libs/$name/res" -type f -print -quit)" ]; then
    aapt2 compile --dir "$OUT/libs/$name/res" -o "$OUT/$name-res.zip"
    RES_ZIPS+=("$OUT/$name-res.zip")
  fi
done

echo "[2/7] merge manifests + aapt2 link"
python3 tools/merge-manifests.py app/src/main/AndroidManifest.xml \
  "$OUT/AndroidManifest.xml" libs/*.aar
aapt2 compile --dir app/src/main/res -o "$OUT/app-res.zip"
aapt2 link -o "$OUT/unsigned.apk" -I "$AJAR" --manifest "$OUT/AndroidManifest.xml" \
  --java "$OUT/gen" --min-sdk-version 26 --target-sdk-version 36 \
  --version-code 10 --version-name 0.10 --auto-add-overlay \
  --extra-packages "$EXTRA_PACKAGES" \
  "$OUT/app-res.zip" "${RES_ZIPS[@]}"

echo "[3/7] javac"
CP="$AJAR"
for jar in libs/*.jar "$OUT"/libs/*/classes.jar; do CP="$CP:$jar"; done
find app/src/main/java "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 17 -target 17 -cp "$CP" -d "$OUT/classes" @"$OUT/sources.txt"

echo "[4/7] d8"
# Strip module-info / multi-release entries: d8 in build-tools 34 NPEs on them
# (AGP normally removes them before dexing).
mkdir -p "$OUT/dex-jars"
DEX_INPUTS=()
while IFS= read -r cls; do DEX_INPUTS+=("$cls"); done < <(find "$OUT/classes" -name '*.class')
for jar in libs/*.jar "$OUT"/libs/*/classes.jar; do
  base="$(echo "$jar" | tr '/' '_' | sed 's/\.jar$//')"
  work="$OUT/dex-jars/$base"
  mkdir -p "$work"
  (cd "$work" && unzip -q -o "../../../$jar")
  chmod -R u+rwX "$work"
  rm -f "$work/module-info.class"
  rm -rf "$work/META-INF/versions"
  (cd "$work" && zip -q -r "../$base.jar" .)
  DEX_INPUTS+=("$OUT/dex-jars/$base.jar")
done
d8 --lib "$AJAR" --min-api 26 --output "$OUT/dex" "${DEX_INPUTS[@]}"


# Collect Java resources (non-class files) from dependency jars. AGP copies
# these into the APK; d8 does not. Dropping them broke the Car App Library
# handshake: CarAppApiLevels.getLatest() reads "car-app-api.level" via
# ClassLoader.getResourceAsStream and throws IllegalStateException when it
# is missing, so getAppInfo died on the binder thread and the host never
# reached onHandshakeCompleted/createHostValidator (car display showed
# "not responding", main looper alive, no session markers).
echo "[4.5/7] collect java resources"
JAVA_RES="$OUT/java-resources"; mkdir -p "$JAVA_RES"
for jar in libs/*.jar "$OUT"/libs/*/classes.jar; do
  (cd "$JAVA_RES" && unzip -q -n "../../$jar" \
    -x '*.class' 'META-INF/MANIFEST.MF' 'META-INF/*.SF' 'META-INF/*.RSA' \
       'META-INF/*.DSA' 'META-INF/versions/*' 'META-INF/maven/*' \
       'META-INF/proguard/*' 'META-INF/com.android.tools/*' \
       '*.kotlin_metadata' '*.knm' '*/linkdata/*' '*Main/default/*' \
       'module-info.class' 2>/dev/null || true)
done
chmod -R u+rwX "$JAVA_RES"
find "$JAVA_RES" -type f | sed "s|$JAVA_RES/||" | sort | head -30
if [ ! -f "$JAVA_RES/car-app-api.level" ]; then
  echo "ERROR: car-app-api.level not collected from dependency jars" >&2
  exit 1
fi

echo "[5/7] package + zipalign"
cp "$OUT/unsigned.apk" "$OUT/withdex.apk"
(cd "$OUT/dex" && zip -q "../withdex.apk" classes*.dex)
(cd "$JAVA_RES" && zip -q -r "../withdex.apk" .)
zipalign -f 4 "$OUT/withdex.apk" "$OUT/aligned.apk"

echo "[6/7] sign (unified key)"
# 中央管理の統一署名鍵で署名する。鍵とパスワードはリポジトリ/Drive に出さない。
# 鍵が無い場合は勝手に代替鍵を作らず、エラーで止める。
UNIFIED_KS="${MUSE_UNIFIED_KS:-$HOME/workspace/signing/muse-unified.keystore}"
UNIFIED_PW_FILE="${MUSE_UNIFIED_PW_FILE:-$HOME/workspace/signing/.keystore-password}"
if [ ! -f "$UNIFIED_KS" ] || [ ! -f "$UNIFIED_PW_FILE" ]; then
  echo "ERROR: unified signing key not found: $UNIFIED_KS" >&2
  exit 1
fi
MUSE_KS_PASS="$(head -n 1 "$UNIFIED_PW_FILE")"
export MUSE_KS_PASS
apksigner sign --ks "$UNIFIED_KS" --ks-key-alias muse \
  --ks-pass env:MUSE_KS_PASS --key-pass env:MUSE_KS_PASS \
  --out HighwayNavi.apk "$OUT/aligned.apk"
unset MUSE_KS_PASS

echo "[7/7] verify APK"
aapt2 dump badging HighwayNavi.apk | head -4
apksigner verify --print-certs HighwayNavi.apk | head -3
# Every manifest component of ours must exist in the dex.
DEX_CLASSES="$OUT/dex-classes.txt"; : > "$DEX_CLASSES"
for dex in $(unzip -Z1 HighwayNavi.apk 'classes*.dex'); do
  unzip -p HighwayNavi.apk "$dex" > "$OUT/check.dex"
  dexdump "$OUT/check.dex" | grep "Class descriptor" >> "$DEX_CLASSES" || true
done
for cls in io/github/khys/highwaynavi/MainActivity io/github/khys/highwaynavi/HighwayCarAppService \
           io/github/khys/highwaynavi/RouteScreen androidx/car/app/CarAppService; do
  if grep -q "L$cls;" "$DEX_CLASSES"; then
    echo "OK  $cls"
  else
    echo "MISSING in dex: $cls" >&2
    exit 1
  fi
done
if grep -q "io.github.khys.favnavi" "$OUT/AndroidManifest.xml"; then echo "WRONG APP_ID in merged manifest" >&2; exit 1; else echo "OK  merged manifest app id"; fi
if unzip -p HighwayNavi.apk car-app-api.level >/dev/null 2>&1; then echo "OK  car-app-api.level in APK"; else echo "MISSING car-app-api.level in APK" >&2; exit 1; fi
ls -la HighwayNavi.apk
