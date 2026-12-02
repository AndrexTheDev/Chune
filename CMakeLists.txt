cmake_minimum_required(VERSION 3.22)
project(ChuneHostDspTests LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

option(CHUNE_ENABLE_ASAN "Enable AddressSanitizer and UndefinedBehaviorSanitizer" OFF)
option(CHUNE_ENABLE_TSAN "Enable ThreadSanitizer for lock-free concurrency verification" OFF)

set(CHUNE_DSP_SOURCES
    app/src/main/cpp/dsp/UniversalMicConditioner.cpp
    app/src/main/cpp/dsp/BarkSpectralDenoiser.cpp
    app/src/main/cpp/dsp/YinPitchDetector.cpp
    app/src/main/cpp/dsp/ScaleQuantizer.cpp
    app/src/main/cpp/dsp/PitchCorrectorPsola.cpp
    app/src/main/cpp/dsp/VocalEffectsChain.cpp
    app/src/main/cpp/dsp/BackingTrackPlayer.cpp
    app/src/main/cpp/dsp/WavRecorder.cpp
    app/src/main/cpp/dsp/ChuneDspPipeline.cpp
)

add_library(chune_dsp_core STATIC ${CHUNE_DSP_SOURCES})
target_include_directories(chune_dsp_core PUBLIC app/src/main/cpp)
target_compile_options(chune_dsp_core PRIVATE -Wall -Wextra -Wpedantic -O3)

find_package(Threads REQUIRED)
target_link_libraries(chune_dsp_core PUBLIC Threads::Threads)

add_executable(chune_dsp_tests tests/cpp/test_chune_dsp.cpp)
target_link_libraries(chune_dsp_tests PRIVATE chune_dsp_core Threads::Threads)
target_compile_options(chune_dsp_tests PRIVATE -Wall -Wextra -O2)

if(CHUNE_ENABLE_ASAN)
    target_compile_options(chune_dsp_core PUBLIC -fsanitize=address,undefined -fno-omit-frame-pointer)
    target_link_options(chune_dsp_core PUBLIC -fsanitize=address,undefined)
    target_compile_options(chune_dsp_tests PRIVATE -fsanitize=address,undefined -fno-omit-frame-pointer)
    target_link_options(chune_dsp_tests PRIVATE -fsanitize=address,undefined)
elseif(CHUNE_ENABLE_TSAN)
    target_compile_options(chune_dsp_core PUBLIC -fsanitize=thread -fno-omit-frame-pointer -g)
    target_link_options(chune_dsp_core PUBLIC -fsanitize=thread)
    target_compile_options(chune_dsp_tests PRIVATE -fsanitize=thread -fno-omit-frame-pointer -g)
    target_link_options(chune_dsp_tests PRIVATE -fsanitize=thread)
endif()

enable_testing()
add_test(NAME ChuneDspAllTests COMMAND chune_dsp_tests)
