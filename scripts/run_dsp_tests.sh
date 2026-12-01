#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export PATH="$HOME/.local/bin:$PATH"
cd "$ROOT_DIR"

echo "=== [1/2] Building & Running Chune C++17 DSP Tests with ASan + UBSan ==="
cmake -B build-host -G Ninja -DCHUNE_ENABLE_ASAN=ON
cmake --build build-host -j"$(nproc)"
./build-host/chune_dsp_tests

echo "=== [2/2] Running Release (-O3) Real-Time Throughput Benchmark ==="
cmake -B build-host-release -G Ninja -DCHUNE_ENABLE_ASAN=OFF -DCMAKE_BUILD_TYPE=Release
cmake --build build-host-release -j"$(nproc)"
./build-host-release/chune_dsp_tests
rm -rf build-host-release

echo "=== All Native DSP Checks Passed! ==="
