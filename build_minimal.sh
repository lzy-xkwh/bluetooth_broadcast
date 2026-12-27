#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
OUT="$ROOT/build/minimal"
APK_DIR="$ROOT/build/apk"
KEYSTORE="${SIGNING_KEYSTORE:-$ROOT/build/signing/poersmart-upload.keystore}"
KEY_ALIAS="${SIGNING_KEY_ALIAS:-poersmart}"
KEYSTORE_PASS="${SIGNING_KEYSTORE_PASS:-android}"
KEY_PASS="${SIGNING_KEY_PASS:-android}"
REQUIRE_SIGNING_SECRET="${REQUIRE_SIGNING_SECRET:-0}"

# ---- 定位 Android 平台与构建工具（默认 Android 16 / API 36，适配 MagicOS 11 = Android 17）----
detect_android_jar() {
  for sdk in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "/opt/android-sdk" "/usr/lib/android-sdk" "${HOME:-}/Android/Sdk"; do
    [ -n "$sdk" ] || continue
    for api in 36 37 35; do
      if [ -f "$sdk/platforms/android-$api/android.jar" ]; then
        ANDROID_JAR="$sdk/platforms/android-$api/android.jar"
        return 0
      fi
    done
  done
  return 1
}

detect_build_tools() {
  for sdk in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "/opt/android-sdk" "/usr/lib/android-sdk" "${HOME:-}/Android/Sdk"; do
    [ -n "$sdk" ] || continue
    if [ -d "$sdk/build-tools" ]; then
      candidate="$(ls -1d "$sdk"/build-tools/* 2>/dev/null | sort -V | tail -1 || true)"
      if [ -n "$candidate" ] && [ -x "$candidate/aapt2" ]; then
        BUILD_TOOLS="$candidate"
        return 0
      fi
    fi
  done
  return 1
}

# 显式传入但路径无效时（例如 CI 里 ANDROID_HOME 还没解析出来）自动回退到探测
if [ -n "${ANDROID_JAR:-}" ] && [ ! -f "$ANDROID_JAR" ]; then
  echo "ANDROID_JAR=$ANDROID_JAR 不存在，改为自动探测。" >&2
  ANDROID_JAR=""
fi
if [ -n "${BUILD_TOOLS:-}" ] && [ ! -d "$BUILD_TOOLS" ]; then
  echo "BUILD_TOOLS=$BUILD_TOOLS 不存在，改为自动探测。" >&2
  BUILD_TOOLS=""
fi
if [ -z "${ANDROID_JAR:-}" ]; then detect_android_jar || true; fi
if [ -z "${BUILD_TOOLS:-}" ]; then detect_build_tools || true; fi

if [ -z "${ANDROID_JAR:-}" ] || [ ! -f "$ANDROID_JAR" ]; then
  echo "Android jar not found. Set ANDROID_JAR to an installed android.jar (API 36 recommended)." >&2
  exit 1
fi
if [ -z "${BUILD_TOOLS:-}" ] || [ ! -d "$BUILD_TOOLS" ]; then
  echo "Build tools not found. Set BUILD_TOOLS to a build-tools directory with aapt2/d8/apksigner." >&2
  exit 1
fi
for tool in aapt2 d8 apksigner zipalign; do
  if [ ! -x "$BUILD_TOOLS/$tool" ]; then
    echo "Android build tool not found: $BUILD_TOOLS/$tool" >&2
    exit 1
  fi
done

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/bin" "$APK_DIR"

# ---- x86_64 构建工具在 arm64 主机上的兼容包装（用 qemu-user 运行 aapt2/zipalign）----
NATIVE_OK=1
if ! "$BUILD_TOOLS/aapt2" version >/dev/null 2>&1; then
  NATIVE_OK=0
fi
for tool in aapt2 zipalign; do
  if [ "$NATIVE_OK" = "1" ]; then
    ln -sf "$BUILD_TOOLS/$tool" "$OUT/bin/$tool"
  else
    if ! command -v qemu-x86_64-static >/dev/null 2>&1; then
      echo "$BUILD_TOOLS/$tool is not executable on this host and qemu-x86_64-static is missing." >&2
      exit 1
    fi
    export QEMU_LD_PREFIX="${QEMU_LD_PREFIX:-/opt/x86root}"
    export LD_LIBRARY_PATH="$BUILD_TOOLS/lib64${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
    printf '#!/bin/sh\nexec qemu-x86_64-static %s "$@"\n' "$BUILD_TOOLS/$tool" > "$OUT/bin/$tool"
    chmod +x "$OUT/bin/$tool"
  fi
done

if [ -n "${SIGNING_KEYSTORE_B64:-}" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  printf '%s' "$SIGNING_KEYSTORE_B64" | base64 -d > "$KEYSTORE"
fi

if [ "$REQUIRE_SIGNING_SECRET" = "1" ] && [ ! -f "$KEYSTORE" ]; then
  echo "Release signing keystore missing. Set SIGNING_KEYSTORE_B64 or SIGNING_KEYSTORE." >&2
  exit 1
fi

if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  keytool -genkeypair \
    -keystore "$KEYSTORE" \
    -storepass "$KEYSTORE_PASS" \
    -keypass "$KEY_PASS" \
    -alias "$KEY_ALIAS" \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -dname "CN=Poersmart Bluetooth Key,O=Poersmart,C=CN"
  echo "Generated local development signing key: $KEYSTORE" >&2
fi

# ---- 资源编译与链接（aapt2，取代已废弃的 aapt + dx）----
"$OUT/bin/aapt2" compile --dir "$ROOT/app/src/main/res" -o "$OUT/res.zip"
"$OUT/bin/aapt2" link \
  -o "$OUT/base.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$ROOT/app/src/main/AndroidManifest.xml" \
  -R "$OUT/res.zip" \
  --java "$OUT/gen" \
  --auto-add-overlay

# ---- Java 编译 ----
javac -source 8 -target 8 -encoding UTF-8 -nowarn \
  -bootclasspath "$ANDROID_JAR" \
  -classpath "$ANDROID_JAR" \
  -d "$OUT/classes" \
  $(find "$OUT/gen" "$ROOT/app/src/main/java" -name '*.java' | sort)

# ---- dex（d8，支持 API 36 行为与 Java 8 语法糖）----
"$BUILD_TOOLS/d8" --release --lib "$ANDROID_JAR" --min-api 21 \
  --output "$OUT/dex" $(find "$OUT/classes" -name '*.class' | sort)

cp "$OUT/base.apk" "$APK_DIR/poersmart-car-key-unsigned.apk"
python3 - "$APK_DIR/poersmart-car-key-unsigned.apk" "$OUT/dex/classes.dex" <<'PY'
import sys, zipfile
apk, dex = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(apk, 'a', zipfile.ZIP_DEFLATED) as z:
    z.write(dex, 'classes.dex')
PY

"$OUT/bin/zipalign" -f -p 4 "$APK_DIR/poersmart-car-key-unsigned.apk" "$APK_DIR/poersmart-car-key-aligned.apk"
"$BUILD_TOOLS/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-key-alias "$KEY_ALIAS" \
  --ks-pass "pass:$KEYSTORE_PASS" \
  --key-pass "pass:$KEY_PASS" \
  --out "$APK_DIR/poersmart-car-key.apk" \
  "$APK_DIR/poersmart-car-key-aligned.apk"

"$BUILD_TOOLS/apksigner" verify "$APK_DIR/poersmart-car-key.apk"
sha256sum "$APK_DIR/poersmart-car-key.apk" > "$APK_DIR/poersmart-car-key.apk.sha256"
echo "$APK_DIR/poersmart-car-key.apk"
