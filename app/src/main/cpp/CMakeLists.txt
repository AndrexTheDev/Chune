cmake_minimum_required(VERSION 3.22.1)
project(chune_audio LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# Build vendored Google Oboe v1.11.2 directly from repository root third_party/oboe
set(OBOE_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/oboe)
add_subdirectory(${OBOE_DIR} ./oboe-bin)

add_library(chune_audio SHARED
    jni_bridge.cpp
    OboeAudioEngine.cpp
    dsp/UniversalMicConditioner.cpp
    dsp/BarkSpectralDenoiser.cpp
    dsp/YinPitchDetector.cpp
    dsp/ScaleQuantizer.cpp
    dsp/PitchCorrectorPsola.cpp
    dsp/VocalEffectsChain.cpp
    dsp/BackingTrackPlayer.cpp
    dsp/WavRecorder.cpp
    dsp/ChuneDspPipeline.cpp
)

target_include_directories(chune_audio PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${OBOE_DIR}/include
)

target_compile_options(chune_audio PRIVATE
    -Wall
    -Wextra
    "$<$<CONFIG:RELEASE>:-O3>"
    "$<$<CONFIG:RELEASE>:-ffast-math>"
    "$<$<CONFIG:DEBUG>:-O2>"
)

# 16 KB ELF page alignment required for Android 15 / 16 (API 35+) devices
target_link_options(chune_audio PRIVATE "-Wl,-z,max-page-size=16384")

find_library(LOG_LIB log)
target_link_libraries(chune_audio PRIVATE
    oboe
    ${LOG_LIB}
)
