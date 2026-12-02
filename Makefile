# ==============================================================================
# Chune — Unified Native C++17 DSP & Android Studio Build Makefile
# ==============================================================================
CXX ?= g++
CXXFLAGS_COMMON := -std=c++17 -Wall -Wextra -Iapp/src/main/cpp -Iapp/src/main/cpp/dsp
DSP_SOURCES := $(wildcard app/src/main/cpp/dsp/*.cpp) tests/cpp/test_chune_dsp.cpp

.PHONY: help test-dsp test-asan test-tsan bench setup-toolchain test-jvm lint apk verify-apk all clean

help:
	@echo "Chune Studio Build & Verification Targets:"
	@echo "  make test-dsp         Run ASan+UBSan, ThreadSanitizer & Release (-O3) C++17 DSP suites"
	@echo "  make test-asan        Build & run C++17 DSP suite with AddressSanitizer + UBSan"
	@echo "  make test-tsan        Build & run C++17 DSP suite with ThreadSanitizer (data-race check)"
	@echo "  make bench            Build & run Release (-O3) real-time CPU benchmark"
	@echo "  make setup-toolchain  Bootstrap pinned JDK 17 + Android SDK 35 + NDK 27.2 + CMake 3.22.1"
	@echo "  make test-jvm         Run Kotlin JVM unit tests (./gradlew testDebugUnitTest)"
	@echo "  make lint             Run Android Lint verification (./gradlew lintDebug)"
	@echo "  make apk              Assemble Debug & Release APKs + verify 16-KB ELF alignment"
	@echo "  make clean            Remove local build directories"

test-dsp:
	./scripts/run_dsp_tests.sh

test-asan:
	@mkdir -p build-host
	$(CXX) $(CXXFLAGS_COMMON) -O1 -g -fsanitize=address,undefined -fno-omit-frame-pointer $(DSP_SOURCES) -lpthread -o build-host/chune_dsp_asan
	./build-host/chune_dsp_asan

test-tsan:
	@mkdir -p build-host
	$(CXX) $(CXXFLAGS_COMMON) -O1 -g -fsanitize=thread -fno-omit-frame-pointer $(DSP_SOURCES) -lpthread -o build-host/chune_dsp_tsan
	./build-host/chune_dsp_tsan

bench:
	@mkdir -p build-host
	$(CXX) $(CXXFLAGS_COMMON) -O3 -DNDEBUG $(DSP_SOURCES) -lpthread -o build-host/chune_dsp_release
	./build-host/chune_dsp_release

setup-toolchain:
	./scripts/setup_android_toolchain.sh

test-jvm:
	./gradlew testDebugUnitTest --stacktrace

lint:
	./gradlew lintDebug --stacktrace

apk:
	./gradlew assembleDebug assembleRelease --stacktrace
	python3 ./scripts/verify_apk_alignment.py

verify-apk:
	python3 ./scripts/verify_apk_alignment.py

clean:
	rm -rf build-host build-host-tsan build-host-release app/build .gradle
