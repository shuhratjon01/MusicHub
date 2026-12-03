cmake_minimum_required(VERSION 3.22.1)
project(nativebeat LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# curl и openssl приходят как Prefab-пакеты из Google Maven (см. app/build.gradle.kts)
find_package(curl REQUIRED CONFIG)
find_package(openssl REQUIRED CONFIG)

add_library(nativebeat SHARED
    src/log.cpp
    src/http_client.cpp
    src/cache.cpp
    src/parser.cpp
    src/innertube.cpp
    src/stream_session.cpp
    src/audio_fx.cpp
    src/jni_bridge.cpp)

target_include_directories(nativebeat PRIVATE src third_party)
target_compile_options(nativebeat PRIVATE -O2 -Wall -fexceptions -frtti -fvisibility=hidden)
target_link_options(nativebeat PRIVATE -Wl,-z,max-page-size=16384)

target_link_libraries(nativebeat
    curl::curl
    openssl::ssl
    openssl::crypto
    z
    log
    android)
