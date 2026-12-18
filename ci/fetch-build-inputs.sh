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
awk '$2 ~ /^(llama\.tar\.gz|whisper\.tar\.gz|ecj\.jar|cmake\.tar\.gz)$/' "$ROOT/pinned-inputs.sha256" > selected.sha256
test "$(wc -l < selected.sha256)" -eq 4
sha256sum --strict --check selected.sha256
for source in llama whisper cmake; do
  mkdir "$source"
  tar -xzf "$source.tar.gz" -C "$source" --strip-components=1
done
