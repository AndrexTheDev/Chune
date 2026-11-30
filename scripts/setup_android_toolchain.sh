#!/usr/bin/env bash
# Reproducible Android SDK + NDK + CMake Toolchain Bootstrapper for Chune
# Installs Android Platform 35, Build-Tools 35.0.0, NDK 27.2.12479018, and CMake 3.22.1
set -euo pipefail

ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
CMDLINE_TOOLS_VERSION="11076708"
NDK_VERSION="27.2.12479018"
CMAKE_VERSION="3.22.1"
COMPILE_SDK="35"
BUILD_TOOLS="35.0.0"

echo "=== Bootstrapping Chune Android Toolchain in ${ANDROID_HOME} ==="
mkdir -p "${ANDROID_HOME}/cmdline-tools"

if [ ! -x "${ANDROID_HOME}/cmdline-tools/latest/bin/sdkmanager" ]; then
    TMP_ZIP="$(mktemp /tmp/cmdline-tools-XXXXXX.zip)"
    curl -fSL "https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS_VERSION}_latest.zip" -o "${TMP_ZIP}"
    unzip -q "${TMP_ZIP}" -d "${ANDROID_HOME}/cmdline-tools"
    mv "${ANDROID_HOME}/cmdline-tools/cmdline-tools" "${ANDROID_HOME}/cmdline-tools/latest"
    rm -f "${TMP_ZIP}"
fi

export ANDROID_HOME
export ANDROID_SDK_ROOT="${ANDROID_HOME}"
export PATH="${ANDROID_HOME}/cmdline-tools/latest/bin:${ANDROID_HOME}/platform-tools:${PATH}"

yes | sdkmanager --licenses > /dev/null
sdkmanager \
    "platform-tools" \
    "platforms;android-${COMPILE_SDK}" \
    "build-tools;${BUILD_TOOLS}" \
    "ndk;${NDK_VERSION}" \
    "cmake;${CMAKE_VERSION}"

echo "sdk.dir=${ANDROID_HOME}" > "$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/local.properties"
echo "=== Chune Android SDK + NDK ${NDK_VERSION} Ready! ==="
