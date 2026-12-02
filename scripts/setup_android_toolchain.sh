#!/usr/bin/env bash
# Reproducible Full Toolchain Bootstrapper for Chune (Linux x86_64 / macOS)
# Pins and installs:
#   - Temurin OpenJDK 17 (if `java -version` < 17 or missing)
#   - Android Command-Line Tools 11076708
#   - Android Platform 35, Build-Tools 35.0.0
#   - Android NDK r27c (27.2.12479018) with 16-KB ELF linker support
#   - CMake 3.22.1 (includes bundled `ninja` binary!)
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TOOLCHAIN_ROOT="${CHUNE_TOOLCHAIN_DIR:-$HOME/.chune-toolchain}"
ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
CMDLINE_TOOLS_VERSION="11076708"
NDK_VERSION="27.2.12479018"
CMAKE_VERSION="3.22.1"
COMPILE_SDK="35"
BUILD_TOOLS="35.0.0"

mkdir -p "${TOOLCHAIN_ROOT}"

# 1. Ensure JDK 17 is available (required by AGP 8.7.3 & Kotlin 2.1.0)
NEED_JDK=1
if command -v java >/dev/null 2>&1; then
    JAVA_VER="$(java -version 2>&1 | head -n 1)"
    if echo "$JAVA_VER" | grep -Eq '"(17|21)\.'; then
        NEED_JDK=0
    fi
fi

if [ "$NEED_JDK" -eq 1 ]; then
    JDK_DIR="${TOOLCHAIN_ROOT}/jdk-17"
    if [ ! -x "${JDK_DIR}/bin/java" ]; then
        echo "=== Installing Temurin OpenJDK 17 into ${JDK_DIR} ==="
        mkdir -p "${JDK_DIR}"
        OS_TAG="linux"
        if [ "$(uname -s)" = "Darwin" ]; then OS_TAG="mac"; fi
        ARCH_TAG="x64"
        if [ "$(uname -m)" = "aarch64" ] || [ "$(uname -m)" = "arm64" ]; then ARCH_TAG="aarch64"; fi
        JDK_TAR="$(mktemp /tmp/temurin17-XXXXXX.tar.gz)"
        curl -fSL "https://api.adoptium.net/v3/binary/latest/17/ga/${OS_TAG}/${ARCH_TAG}/jdk/hotspot/normal/eclipse" -o "${JDK_TAR}"
        tar -xzf "${JDK_TAR}" -C "${JDK_DIR}" --strip-components=1
        rm -f "${JDK_TAR}"
    fi
    export JAVA_HOME="${JDK_DIR}"
    export PATH="${JAVA_HOME}/bin:${PATH}"
fi

echo "=== Bootstrapping Chune Android SDK ${COMPILE_SDK} + NDK ${NDK_VERSION} in ${ANDROID_HOME} ==="
mkdir -p "${ANDROID_HOME}/cmdline-tools"

if [ ! -x "${ANDROID_HOME}/cmdline-tools/latest/bin/sdkmanager" ]; then
    OS_SDK="linux"
    if [ "$(uname -s)" = "Darwin" ]; then OS_SDK="mac"; fi
    TMP_ZIP="$(mktemp /tmp/cmdline-tools-XXXXXX.zip)"
    curl -fSL "https://dl.google.com/android/repository/commandlinetools-${OS_SDK}-${CMDLINE_TOOLS_VERSION}_latest.zip" -o "${TMP_ZIP}"
    unzip -q "${TMP_ZIP}" -d "${ANDROID_HOME}/cmdline-tools"
    mv "${ANDROID_HOME}/cmdline-tools/cmdline-tools" "${ANDROID_HOME}/cmdline-tools/latest"
    rm -f "${TMP_ZIP}"
fi

export ANDROID_HOME
export ANDROID_SDK_ROOT="${ANDROID_HOME}"
export PATH="${ANDROID_HOME}/cmdline-tools/latest/bin:${ANDROID_HOME}/platform-tools:${ANDROID_HOME}/cmake/${CMAKE_VERSION}/bin:${PATH}"

yes | sdkmanager --licenses > /dev/null
sdkmanager \
    "platform-tools" \
    "platforms;android-${COMPILE_SDK}" \
    "build-tools;${BUILD_TOOLS}" \
    "ndk;${NDK_VERSION}" \
    "cmake;${CMAKE_VERSION}"

echo "sdk.dir=${ANDROID_HOME}" > "${ROOT_DIR}/local.properties"
echo "=== Chune Toolchain Ready (JDK + Android SDK ${COMPILE_SDK} + NDK ${NDK_VERSION} + CMake ${CMAKE_VERSION}) ==="
