#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
THIRD_PARTY="$ROOT/third_party"
REPO="$THIRD_PARTY/llama.cpp"
COMMIT="60caf03"

mkdir -p "$THIRD_PARTY"
if [[ ! -d "$REPO/.git" ]]; then
  rm -rf "$REPO"
  git clone --filter=blob:none https://github.com/ggml-org/llama.cpp.git "$REPO"
fi

git -C "$REPO" fetch --depth 1 origin "$COMMIT"
git -C "$REPO" checkout --detach FETCH_HEAD
git -C "$REPO" submodule sync --recursive
git -C "$REPO" submodule update --init --recursive

test -f "$REPO/CMakeLists.txt"
test -f "$REPO/ggml/CMakeLists.txt"
echo "llama.cpp source ready at $REPO"
git -C "$REPO" rev-parse HEAD
