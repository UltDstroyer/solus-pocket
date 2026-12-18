#!/usr/bin/env bash
# Obtain only public tool/source inputs; never reads a signing key.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEST="${1:?Provide an empty input directory}"
mkdir -p "$DEST"
cd "$DEST"
curl -fsSL --retry 3 https://codeload.github.com/ggml-org/llama.cpp/tar.gz/refs/tags/b7400 -o llama.tar.gz
curl -fsSL --retry 3 https://codeload.github.com/ggml-org/whisper.cpp/tar.gz/refs/tags/v1.8.2 -o whisper.tar.gz
curl -fsSL --retry 3 https://repo.maven.apache.org/maven2/org/eclipse/jdt/ecj/3.38.0/ecj-3.38.0.jar -o ecj.jar
curl -fsSL --retry 3 https://github.com/Kitware/CMake/releases/download/v3.30.5/cmake-3.30.5-linux-x86_64.tar.gz -o cmake.tar.gz
curl -fsSL --retry 3 https://dl.google.com/android/repository/platform-35_r02.zip -o platform.zip
curl -fsSL --retry 3 https://dl.google.com/android/repository/build-tools_r35.0.1_linux.zip -o buildtools.zip
curl -fsSL --retry 3 https://dl.google.com/android/repository/android-ndk-r27c-linux.zip -o ndk.zip
sha256sum --strict --check "$ROOT/pinned-inputs.sha256"
for source in llama whisper cmake; do
  mkdir "$source"
  tar -xzf "$source.tar.gz" -C "$source" --strip-components=1
done
unzip -q platform.zip -d platform
unzip -q buildtools.zip -d build-tools
unzip -q ndk.zip -d ndk
