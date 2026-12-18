#!/usr/bin/env bash
# Build a signed ARM64 Android APK without Gradle; verified with Android SDK 35,
# Build Tools 35.0.1, NDK r27c, CMake 3.30.5, ECJ 3.38.0, Java 21.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
: "${ANDROID_JAR:?Path to Android API 35 android.jar}"
: "${BUILD_TOOLS:?Path to Android SDK build-tools/35.0.1}"
: "${NDK_ROOT:?Path to Android NDK r27c}"
: "${ECJ_JAR:?Path to ecj-3.38.0.jar}"
: "${LLAMA_ROOT:?Path to extracted llama.cpp b7400}"
: "${WHISPER_ROOT:?Path to extracted whisper.cpp v1.8.2}"
UNSIGNED="${UNSIGNED:-0}"
case "$UNSIGNED" in
  0)
    : "${SIGNING_KEYSTORE:?Path to your private APK signing keystore}"
    : "${SIGNING_ALIAS:?Signing key alias}"
    : "${SIGNING_STORE_PASSWORD:?Set password as environment variable}"
    : "${SIGNING_KEY_PASSWORD:?Set key password as environment variable}"
    ;;
  1) ;;
  *) echo 'UNSIGNED must be 0 or 1' >&2; exit 2 ;;
esac
CMAKE="${CMAKE:-cmake}"
JOBS="${JOBS:-4}"
OUT="${OUT:-$ROOT/build}"
mkdir -p "$OUT"
OUT="$(cd "$OUT" && pwd)"
rm -rf "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/lib"
mkdir -p "$OUT"/{gen,classes,dex,lib/arm64-v8a}
for pair in llm stt; do
  if [[ "$pair" == llm ]]; then rootarg="-DLLAMA_ROOT=$LLAMA_ROOT"; else rootarg="-DWHISPER_ROOT=$WHISPER_ROOT"; fi
  "$CMAKE" -S "$ROOT/native/$pair" -B "$OUT/native-$pair" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK_ROOT/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DANDROID_STL=c++_static \
    -DCMAKE_BUILD_TYPE=Release "$rootarg"
  "$CMAKE" --build "$OUT/native-$pair" --target "solus_$pair" -j"$JOBS"
  cp "$OUT/native-$pair/libsolus_$pair.so" "$OUT/lib/arm64-v8a"
  "$NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded "$OUT/lib/arm64-v8a/libsolus_$pair.so"
done
"$BUILD_TOOLS/aapt2" compile --dir "$ROOT/app/src/main/res" -o "$OUT/res.zip"
"$BUILD_TOOLS/aapt2" link -o "$OUT/resources.apk" -I "$ANDROID_JAR" \
  --manifest "$ROOT/app/src/main/AndroidManifest.xml" --java "$OUT/gen" \
  -A "$ROOT/app/src/main/assets" "$OUT/res.zip"
find "$ROOT/app/src/main/java" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
java -jar "$ECJ_JAR" -1.8 -proc:none -g -bootclasspath "$ANDROID_JAR:$BUILD_TOOLS/core-lambda-stubs.jar" -d "$OUT/classes" @"$OUT/sources.txt"
mapfile -t CLASSES < <(find "$OUT/classes" -name '*.class')
"$BUILD_TOOLS/d8" --lib "$ANDROID_JAR" --min-api 28 --output "$OUT/dex" "${CLASSES[@]}"
cp "$OUT/resources.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex"; zip -q -0 "$OUT/unsigned.apk" classes*.dex)
(cd "$OUT"; zip -q -0 unsigned.apk lib/arm64-v8a/*.so)
"$BUILD_TOOLS/zipalign" -P 16 -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
"$BUILD_TOOLS/zipalign" -c -P 16 4 "$OUT/aligned.apk"
if [[ "$UNSIGNED" == 1 ]]; then
  sha256sum "$OUT/aligned.apk"
  exit 0
fi
"$BUILD_TOOLS/apksigner" sign --ks "$SIGNING_KEYSTORE" --ks-pass env:SIGNING_STORE_PASSWORD \
  --key-pass env:SIGNING_KEY_PASSWORD --ks-key-alias "$SIGNING_ALIAS" \
  --out "$OUT/Solus-Pocket-0.2.5.apk" "$OUT/aligned.apk"
"$BUILD_TOOLS/apksigner" verify --verbose --print-certs "$OUT/Solus-Pocket-0.2.5.apk"
sha256sum "$OUT/Solus-Pocket-0.2.5.apk"
