#!/usr/bin/env bash
# Rebuild Java/resources with previously verified unchanged native inference libraries.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
: "${ANDROID_JAR:?Android API 35 android.jar}"
: "${BUILD_TOOLS:?SDK build-tools 35.0.1 directory}"
: "${NATIVE_BASE_APK:?Trusted previously built Solus APK with ARM64 inference libraries}"
: "${SIGNING_KEYSTORE:?Persistent encrypted Solus PKCS12 keystore}"
: "${SIGNING_STORE_PASSWORD:?Read from your password manager into an environment variable}"
SIGNING_ALIAS="${SIGNING_ALIAS:-solus}"
SIGNING_KEY_PASSWORD="${SIGNING_KEY_PASSWORD:-$SIGNING_STORE_PASSWORD}"
export SIGNING_STORE_PASSWORD SIGNING_KEY_PASSWORD
OUT="${OUT:-$ROOT/build-0.2.5}"
mkdir -p "$OUT"; OUT="$(cd "$OUT" && pwd)"
BASE="$(realpath "$NATIVE_BASE_APK")"
"$BUILD_TOOLS/apksigner" verify "$BASE"
rm -rf "$OUT"/{classes,dex,gen,lib}
mkdir -p "$OUT"/{classes,dex,gen,lib}
unzip -oq "$BASE" 'lib/arm64-v8a/libsolus_*.so' -d "$OUT"
test -s "$OUT/lib/arm64-v8a/libsolus_llm.so"
test -s "$OUT/lib/arm64-v8a/libsolus_stt.so"
(cd "$OUT"; sha256sum -c "$ROOT/trusted-native.sha256")
SRC="$ROOT/app/src/main"
"$BUILD_TOOLS/aapt2" compile --dir "$SRC/res" -o "$OUT/res.zip"
"$BUILD_TOOLS/aapt2" link -o "$OUT/resources.apk" -I "$ANDROID_JAR" --manifest "$SRC/AndroidManifest.xml" --java "$OUT/gen" -A "$SRC/assets" "$OUT/res.zip"
find "$SRC/java" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -source 8 -target 8 -proc:none -g -bootclasspath "$ANDROID_JAR:$BUILD_TOOLS/core-lambda-stubs.jar" -d "$OUT/classes" @"$OUT/sources.txt"
mapfile -t CLASSES < <(find "$OUT/classes" -name '*.class')
"$BUILD_TOOLS/d8" --lib "$ANDROID_JAR" --min-api 28 --output "$OUT/dex" "${CLASSES[@]}"
cp "$OUT/resources.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex"; zip -q -0 "$OUT/unsigned.apk" classes*.dex)
(cd "$OUT"; zip -q -0 unsigned.apk lib/arm64-v8a/*.so)
"$BUILD_TOOLS/zipalign" -P 16 -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
"$BUILD_TOOLS/apksigner" sign --ks "$SIGNING_KEYSTORE" --ks-type PKCS12 --ks-pass env:SIGNING_STORE_PASSWORD --key-pass env:SIGNING_KEY_PASSWORD --ks-key-alias "$SIGNING_ALIAS" --out "$OUT/Solus-Pocket-0.2.5.apk" "$OUT/aligned.apk"
"$BUILD_TOOLS/apksigner" verify --verbose --print-certs "$OUT/Solus-Pocket-0.2.5.apk"
"$BUILD_TOOLS/zipalign" -c -P 16 4 "$OUT/Solus-Pocket-0.2.5.apk"
sha256sum "$OUT/Solus-Pocket-0.2.5.apk"
