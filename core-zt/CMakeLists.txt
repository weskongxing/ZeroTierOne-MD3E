cmake_minimum_required(VERSION 3.18.1)

project(ZeroTierOneJNI)

set(ZT_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../externals/ZeroTierOne")

file(GLOB CORE_SRC_GLOB "${ZT_ROOT}/node/*.cpp")

set(SRC_FILES
    ${CORE_SRC_GLOB}
    "${ZT_ROOT}/osdep/OSUtils.cpp"
    "${ZT_ROOT}/java/jni/com_zerotierone_sdk_Node.cpp"
    "${ZT_ROOT}/java/jni/ZT_jniutils.cpp"
    "${ZT_ROOT}/java/jni/ZT_jnicache.cpp"
)

add_library(ZeroTierOneJNI SHARED ${SRC_FILES})

target_include_directories(ZeroTierOneJNI PRIVATE
    "${ZT_ROOT}/include"
    "${ZT_ROOT}/node"
    "${ZT_ROOT}/ext"
    "${ZT_ROOT}/ext/prometheus-cpp-lite-1.0/core/include"
    "${ZT_ROOT}/ext/prometheus-cpp-lite-1.0/simpleapi/include"
    "${ZT_ROOT}/java/jni"
)

target_compile_definitions(ZeroTierOneJNI PRIVATE
    ZT_USE_MINIUPNPC=0
    ZT_USE_NATPMP=0
)

target_compile_options(ZeroTierOneJNI PRIVATE
    $<$<CONFIG:Release>:-Os>
    $<$<CONFIG:Release>:-fvisibility=hidden>
    $<$<CONFIG:Release>:-fvisibility-inlines-hidden>
    $<$<CONFIG:Release>:-ffunction-sections>
    $<$<CONFIG:Release>:-fdata-sections>
    $<$<CONFIG:Release>:-DNDEBUG>
)

target_link_options(ZeroTierOneJNI PRIVATE
    "-Wl,-z,max-page-size=16384"
    $<$<CONFIG:Release>:-Wl,--gc-sections>
    $<$<CONFIG:Release>:-Wl,--icf=safe>
    $<$<CONFIG:Release>:-Wl,--exclude-libs,ALL>
)

target_link_libraries(ZeroTierOneJNI
    log
)
