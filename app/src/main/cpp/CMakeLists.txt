cmake_minimum_required(VERSION 3.22.1)
project("draftrig_native" LANGUAGES C CXX)

include(FetchContent)

# Fetch Google Draco v1.5.7 (Apache 2.0) decoder-only static library
set(DRACO_TESTS OFF CACHE BOOL "" FORCE)
set(DRACO_UNITY_PLUGIN OFF CACHE BOOL "" FORCE)
set(DRACO_MAYA_PLUGIN OFF CACHE BOOL "" FORCE)
set(DRACO_JS_GLUE OFF CACHE BOOL "" FORCE)
set(DRACO_WASM OFF CACHE BOOL "" FORCE)
set(DRACO_TRANSCODER_SUPPORTED OFF CACHE BOOL "" FORCE)
set(DRACO_GLTF OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

FetchContent_Declare(
    draco
    GIT_REPOSITORY https://github.com/google/draco.git
    GIT_TAG 1.5.7
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(draco)

# Fetch Jolt Physics v5.2.0 (MIT License) static library
set(TARGET_UNIT_TESTS OFF CACHE BOOL "" FORCE)
set(TARGET_HELLO_WORLD OFF CACHE BOOL "" FORCE)
set(TARGET_PERFORMANCE_TEST OFF CACHE BOOL "" FORCE)
set(TARGET_SAMPLES OFF CACHE BOOL "" FORCE)
set(TARGET_VIEWER OFF CACHE BOOL "" FORCE)
set(INTERPROCEDURAL_OPTIMIZATION OFF CACHE BOOL "" FORCE)
set(DOUBLE_PRECISION OFF CACHE BOOL "" FORCE)
set(GENERATE_DEBUG_SYMBOLS OFF CACHE BOOL "" FORCE)
set(OVERRIDE_CXX_FLAGS OFF CACHE BOOL "" FORCE)
set(ENABLE_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(CPP_RTTI_ENABLED OFF CACHE BOOL "" FORCE)
set(CPP_EXCEPTIONS_ENABLED OFF CACHE BOOL "" FORCE)
set(DEBUG_RENDERER_IN_DEBUG_AND_RELEASE OFF CACHE BOOL "" FORCE)
set(PROFILER_IN_DEBUG_AND_RELEASE OFF CACHE BOOL "" FORCE)
set(USE_ASSERTS OFF CACHE BOOL "" FORCE)
set(FLOATING_POINT_EXCEPTIONS_ENABLED OFF CACHE BOOL "" FORCE)

FetchContent_Declare(
    JoltPhysics
    GIT_REPOSITORY https://github.com/jrouwe/JoltPhysics.git
    GIT_TAG v5.2.0
    GIT_SHALLOW TRUE
    SOURCE_SUBDIR Build
)
FetchContent_MakeAvailable(JoltPhysics)

# Jolt requires strict IEEE-754 float semantics (not -ffast-math) and section-level GC for small .so size
if(TARGET Jolt)
    target_compile_options(Jolt PRIVATE "-fno-fast-math" "-ffunction-sections" "-fdata-sections")
endif()

# Fetch PocketPy v2.2.0 (MIT License) sandboxed static library (no OS/file/network/thread access, native watchdog enabled)
set(PK_BUILD_STATIC_LIB ON CACHE BOOL "" FORCE)
set(PK_BUILD_SHARED_LIB OFF CACHE BOOL "" FORCE)
set(PK_ENABLE_OS OFF CACHE BOOL "" FORCE)
set(PK_ENABLE_THREADS OFF CACHE BOOL "" FORCE)
set(PK_ENABLE_WATCHDOG ON CACHE BOOL "" FORCE)
set(PK_ENABLE_MIMALLOC OFF CACHE BOOL "" FORCE)
set(PK_BUILD_MODULE_LZ4 OFF CACHE BOOL "" FORCE)
set(PK_BUILD_MODULE_CUTE_PNG OFF CACHE BOOL "" FORCE)
set(PK_BUILD_MODULE_MSGPACK OFF CACHE BOOL "" FORCE)
set(PK_BUILD_MODULE_PERIPHERY OFF CACHE BOOL "" FORCE)
set(PK_BUILD_WITH_UNITY ON CACHE BOOL "" FORCE)

FetchContent_Declare(
    pocketpy
    GIT_REPOSITORY https://github.com/pocketpy/pocketpy.git
    GIT_TAG v2.2.0
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(pocketpy)

if(TARGET pocketpy)
    target_compile_options(pocketpy PRIVATE "-fno-fast-math" "-ffunction-sections" "-fdata-sections" "-w")
    target_compile_definitions(pocketpy PUBLIC PK_ENABLE_OS=0 PK_ENABLE_WATCHDOG=1)
endif()

add_library(
    draftrig_native
    SHARED
    draftrig_native.cpp
    autorig_gvb.cpp
    draco_jni.cpp
    jolt_jni.cpp
    pocketpy_jni.cpp
    pbr_baker.cpp
    cloth_vbd_dat.cpp
    cloth_v2_solver.cpp
    physics_chain.cpp
    uv_baker.cpp
    modeling_modifiers.cpp
    turbo_batch_engine.cpp
    turbo_v2_engine.cpp
    draftrig_py_transpiler.cpp
    pbr_uv_kit.cpp
    pbr_uv_kit_jni.cpp
)

set_source_files_properties(
    autorig_gvb.cpp
    jolt_jni.cpp
    pocketpy_jni.cpp
    pbr_baker.cpp
    cloth_vbd_dat.cpp
    physics_chain.cpp
    uv_baker.cpp
    modeling_modifiers.cpp
    PROPERTIES
    COMPILE_OPTIONS "-fno-fast-math;-ffunction-sections;-fdata-sections"
)

set_source_files_properties(
    cloth_v2_solver.cpp
    turbo_batch_engine.cpp
    turbo_v2_engine.cpp
    draftrig_py_transpiler.cpp
    pbr_uv_kit.cpp
    pbr_uv_kit_jni.cpp
    PROPERTIES
    COMPILE_OPTIONS "-O3;-Wall;-Wextra;-Werror;-fno-fast-math;-ffunction-sections;-fdata-sections"
)

target_include_directories(
    draftrig_native
    SYSTEM PRIVATE
    ${draco_SOURCE_DIR}/src
    ${draco_BINARY_DIR}
    ${joltphysics_SOURCE_DIR}
    ${pocketpy_SOURCE_DIR}/include
    ${CMAKE_BINARY_DIR}
)

# Android 15/16 (API 35/36) 16 KB ELF page-size alignment compliance + strip unused sections
target_link_options(
    draftrig_native
    PRIVATE
    "-Wl,-z,max-page-size=16384"
    "-Wl,--gc-sections"
)

find_library(log-lib log)
find_library(jnigraphics-lib jnigraphics)

if(TARGET draco_dec)
    set(DRAFTRIG_DRACO_TARGET draco_dec)
elseif(TARGET draco::draco_dec)
    set(DRAFTRIG_DRACO_TARGET draco::draco_dec)
elseif(TARGET draco::draco)
    set(DRAFTRIG_DRACO_TARGET draco::draco)
elseif(TARGET draco_static)
    set(DRAFTRIG_DRACO_TARGET draco_static)
elseif(TARGET draco)
    set(DRAFTRIG_DRACO_TARGET draco)
else()
    message(FATAL_ERROR "Google Draco decoder CMake target not found")
endif()

target_link_libraries(
    draftrig_native
    PRIVATE
    ${DRAFTRIG_DRACO_TARGET}
    Jolt
    pocketpy
    ${jnigraphics-lib}
    ${log-lib}
    m
)
