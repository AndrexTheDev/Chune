#!/usr/bin/env bash
# Reproducible Native C++17 DSP Test, Sanitizer (ASan/UBSan + TSan) & Benchmark Runner
# Automatically uses CMake + Ninja when installed, or falls back directly to g++/clang++
# so the full DSP test suite builds & runs in minimal/air-gapped Linux containers!
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export PATH="$HOME/.local/bin:$PATH"
cd "$ROOT_DIR"

CXX_BIN="${CXX:-}"
if [ -z "$CXX_BIN" ]; then
    if command -v g++ >/dev/null 2>&1; then
        CXX_BIN="g++"
    elif command -v clang++ >/dev/null 2>&1; then
        CXX_BIN="clang++"
    else
        echo "ERROR: Neither g++ nor clang++ found in PATH." >&2
        exit 1
    fi
fi

DSP_SRCS=(
    app/src/main/cpp/dsp/UniversalMicConditioner.cpp
    app/src/main/cpp/dsp/BarkSpectralDenoiser.cpp
    app/src/main/cpp/dsp/YinPitchDetector.cpp
    app/src/main/cpp/dsp/ScaleQuantizer.cpp
    app/src/main/cpp/dsp/PitchCorrectorPsola.cpp
    app/src/main/cpp/dsp/VocalEffectsChain.cpp
    app/src/main/cpp/dsp/BackingTrackPlayer.cpp
    app/src/main/cpp/dsp/WavRecorder.cpp
    app/src/main/cpp/dsp/ChuneDspPipeline.cpp
    tests/cpp/test_chune_dsp.cpp
)
INC_FLAGS=(-Iapp/src/main/cpp -Iapp/src/main/cpp/dsp)

if command -v cmake >/dev/null 2>&1 && command -v ninja >/dev/null 2>&1; then
    echo "=== [1/3] Building & Running Chune C++17 DSP Tests via CMake+Ninja (ASan + UBSan) ==="
    cmake -B build-host -G Ninja -DCHUNE_ENABLE_ASAN=ON -DCHUNE_ENABLE_TSAN=OFF
    cmake --build build-host -j"$(nproc)"
    ./build-host/chune_dsp_tests

    echo "=== [2/3] Running Multi-Thread Concurrency Verification (ThreadSanitizer) ==="
    cmake -B build-host-tsan -G Ninja -DCHUNE_ENABLE_ASAN=OFF -DCHUNE_ENABLE_TSAN=ON
    cmake --build build-host-tsan -j"$(nproc)"
    ./build-host-tsan/chune_dsp_tests
    rm -rf build-host-tsan

    echo "=== [3/3] Running Release (-O3) Real-Time Throughput Benchmark ==="
    cmake -B build-host-release -G Ninja -DCHUNE_ENABLE_ASAN=OFF -DCHUNE_ENABLE_TSAN=OFF -DCMAKE_BUILD_TYPE=Release
    cmake --build build-host-release -j"$(nproc)"
    ./build-host-release/chune_dsp_tests
    rm -rf build-host-release
else
    echo "=== [Toolchain Fallback: Direct ${CXX_BIN} C++17 Build (no CMake/Ninja required)] ==="
    mkdir -p build-host

    echo "=== [1/3] Building & Running Chune C++17 DSP Tests (ASan + UBSan) ==="
    "$CXX_BIN" -std=c++17 -O1 -g -Wall -Wextra -fsanitize=address,undefined -fno-omit-frame-pointer \
        "${INC_FLAGS[@]}" "${DSP_SRCS[@]}" -lpthread -o build-host/chune_dsp_asan
    ./build-host/chune_dsp_asan

    echo "=== [2/3] Running Multi-Thread Concurrency Verification (ThreadSanitizer) ==="
    "$CXX_BIN" -std=c++17 -O1 -g -Wall -Wextra -fsanitize=thread -fno-omit-frame-pointer \
        "${INC_FLAGS[@]}" "${DSP_SRCS[@]}" -lpthread -o build-host/chune_dsp_tsan
    ./build-host/chune_dsp_tsan

    echo "=== [3/3] Running Release (-O3) Real-Time Throughput Benchmark ==="
    "$CXX_BIN" -std=c++17 -O3 -DNDEBUG -Wall -Wextra \
        "${INC_FLAGS[@]}" "${DSP_SRCS[@]}" -lpthread -o build-host/chune_dsp_release
    ./build-host/chune_dsp_release
    rm -rf build-host
fi

echo "=== All Native DSP, Concurrency & Benchmark Checks Passed! ==="
