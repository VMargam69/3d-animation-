cmake_minimum_required(VERSION 3.22.1)
project("draftrig_native" LANGUAGES C CXX)

# Shared lock-guarded source archive cache across all ABIs and build types (Debug + RelWithDebInfo)
# Eliminates 3x-6x redundant git clones (~1.5-3.0 GB of tmpfs RAM and several minutes per cold build).
set(DRAFTRIG_SHARED_DEPS_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../.cxx/_shared_deps")
file(MAKE_DIRECTORY "${DRAFTRIG_SHARED_DEPS_DIR}")

function(draftrig_fetch_shared_archive NAME URL EXPECTED_SUBDIR CHECK_FILE OUT_DIR_VAR)
    set(_dest_dir "${DRAFTRIG_SHARED_DEPS_DIR}/${NAME}")
    set(_lock_file "${DRAFTRIG_SHARED_DEPS_DIR}/${NAME}.lock")
    if(NOT EXISTS "${_dest_dir}/${CHECK_FILE}")
        file(LOCK "${_lock_file}" GUARD FUNCTION TIMEOUT 600)
        if(NOT EXISTS "${_dest_dir}/${CHECK_FILE}")
            set(_archive "${DRAFTRIG_SHARED_DEPS_DIR}/${NAME}.tar.gz")
            set(_extract_dir "${DRAFTRIG_SHARED_DEPS_DIR}/_extract_${NAME}")
            file(REMOVE_RECURSE "${_extract_dir}" "${_dest_dir}")
            file(REMOVE "${_archive}")
            message(STATUS "DraftRig: Downloading shared ${NAME} source archive...")
            file(DOWNLOAD "${URL}" "${_archive}"
                STATUS _dl_status
                TIMEOUT 300
                TLS_VERIFY ON
            )
            list(GET _dl_status 0 _dl_code)
            if(NOT _dl_code EQUAL 0)
                file(REMOVE "${_archive}")
                message(FATAL_ERROR "DraftRig: Failed to download ${NAME}: ${_dl_status}")
            endif()
            file(MAKE_DIRECTORY "${_extract_dir}")
            file(ARCHIVE_EXTRACT INPUT "${_archive}" DESTINATION "${_extract_dir}")
            file(REMOVE "${_archive}")
            file(RENAME "${_extract_dir}/${EXPECTED_SUBDIR}" "${_dest_dir}")
            file(REMOVE_RECURSE "${_extract_dir}")
            if(NAME STREQUAL "draco")
                file(REMOVE_RECURSE
                    "${_dest_dir}/testdata"
                    "${_dest_dir}/unity"
                    "${_dest_dir}/maya"
                    "${_dest_dir}/javascript"
                    "${_dest_dir}/docs"
                )
            endif()
        endif()
    endif()
    set(${OUT_DIR_VAR} "${_dest_dir}" PARENT_SCOPE)
endfunction()

# Google Draco v1.5.7 (Apache 2.0) decoder-only object libraries
set(DRACO_TESTS OFF CACHE BOOL "" FORCE)
set(DRACO_UNITY_PLUGIN OFF CACHE BOOL "" FORCE)
set(DRACO_MAYA_PLUGIN OFF CACHE BOOL "" FORCE)
set(DRACO_JS_GLUE OFF CACHE BOOL "" FORCE)
set(DRACO_WASM OFF CACHE BOOL "" FORCE)
set(DRACO_TRANSCODER_SUPPORTED OFF CACHE BOOL "" FORCE)
set(DRACO_GLTF OFF CACHE BOOL "" FORCE)
set(DRACO_INSTALL OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

draftrig_fetch_shared_archive(
    draco
    "https://github.com/google/draco/archive/refs/tags/1.5.7.tar.gz"
    "draco-1.5.7"
    "CMakeLists.txt"
    draco_SOURCE_DIR
)
set(draco_BINARY_DIR "${CMAKE_BINARY_DIR}/_deps/draco-build")
add_subdirectory("${draco_SOURCE_DIR}" "${draco_BINARY_DIR}" EXCLUDE_FROM_ALL)

# Jolt Physics v5.2.0 (MIT License) static library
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

draftrig_fetch_shared_archive(
    JoltPhysics
    "https://github.com/jrouwe/JoltPhysics/archive/refs/tags/v5.2.0.tar.gz"
    "JoltPhysics-5.2.0"
    "Build/CMakeLists.txt"
    joltphysics_SOURCE_DIR
)
add_subdirectory("${joltphysics_SOURCE_DIR}/Build" "${CMAKE_BINARY_DIR}/_deps/joltphysics-build" EXCLUDE_FROM_ALL)

# Jolt requires strict IEEE-754 float semantics (not -ffast-math), -g0 skips bloated third-party debug symbols
if(TARGET Jolt)
    target_compile_options(Jolt PRIVATE "-g0" "-fno-fast-math" "-ffunction-sections" "-fdata-sections" "$<$<CONFIG:Debug>:-O0>")
    set_target_properties(Jolt PROPERTIES UNITY_BUILD ON UNITY_BUILD_BATCH_SIZE 20)
endif()

# PocketPy v2.2.0 (MIT License) sandboxed static library (no OS/file/network/thread access, native watchdog enabled)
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

draftrig_fetch_shared_archive(
    pocketpy
    "https://github.com/pocketpy/pocketpy/archive/refs/tags/v2.2.0.tar.gz"
    "pocketpy-2.2.0"
    "CMakeLists.txt"
    pocketpy_SOURCE_DIR
)
add_subdirectory("${pocketpy_SOURCE_DIR}" "${CMAKE_BINARY_DIR}/_deps/pocketpy-build" EXCLUDE_FROM_ALL)

if(TARGET pocketpy)
    target_compile_options(pocketpy PRIVATE "-g0" "-fno-fast-math" "-ffunction-sections" "-fdata-sections" "-w" "$<$<CONFIG:Debug>:-O0>")
    target_compile_definitions(pocketpy PUBLIC PK_ENABLE_OS=0 PK_ENABLE_WATCHDOG=1)
endif()

# meshoptimizer v0.22 (MIT License) — GPU vertex-cache, overdraw, fetch optimization & attribute simplification
set(MESHOPT_BUILD_DEMO OFF CACHE BOOL "" FORCE)
set(MESHOPT_BUILD_GLTFPACK OFF CACHE BOOL "" FORCE)
set(MESHOPT_BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(MESHOPT_WERROR OFF CACHE BOOL "" FORCE)

draftrig_fetch_shared_archive(
    meshoptimizer
    "https://github.com/zeux/meshoptimizer/archive/refs/tags/v0.22.tar.gz"
    "meshoptimizer-0.22"
    "CMakeLists.txt"
    meshoptimizer_SOURCE_DIR
)
add_subdirectory("${meshoptimizer_SOURCE_DIR}" "${CMAKE_BINARY_DIR}/_deps/meshoptimizer-build" EXCLUDE_FROM_ALL)
if(TARGET meshoptimizer)
    target_compile_options(meshoptimizer PRIVATE "-g0" "-ffunction-sections" "-fdata-sections" "-w" "$<$<CONFIG:Debug>:-O0>" "$<$<NOT:$<CONFIG:Debug>>:-O3>")
    set_target_properties(meshoptimizer PROPERTIES UNITY_BUILD ON UNITY_BUILD_BATCH_SIZE 20)
endif()

# xatlas (MIT License, pinned commit f700c779) — distortion-free UV parameterization & atlas packing
draftrig_fetch_shared_archive(
    xatlas
    "https://github.com/jpcy/xatlas/archive/f700c7790aaa030e794b52ba7791a05c085faf0c.tar.gz"
    "xatlas-f700c7790aaa030e794b52ba7791a05c085faf0c"
    "source/xatlas/xatlas.cpp"
    xatlas_SOURCE_DIR
)
add_library(xatlas STATIC "${xatlas_SOURCE_DIR}/source/xatlas/xatlas.cpp")
target_include_directories(xatlas PUBLIC "${xatlas_SOURCE_DIR}/source")
target_compile_options(xatlas PRIVATE "-g0" "-ffunction-sections" "-fdata-sections" "-w" "$<$<CONFIG:Debug>:-O0>" "$<$<NOT:$<CONFIG:Debug>>:-O3>")

# Manifold v3.0.1 (Apache-2.0 License) — exact watertight 2-manifold CSG Booleans (no Clipper2/TBB/Assimp)
set(MANIFOLD_PAR OFF CACHE BOOL "" FORCE)
set(MANIFOLD_CROSS_SECTION OFF CACHE BOOL "" FORCE)
set(MANIFOLD_EXPORT OFF CACHE BOOL "" FORCE)
set(MANIFOLD_TEST OFF CACHE BOOL "" FORCE)
set(MANIFOLD_CBIND OFF CACHE BOOL "" FORCE)
set(MANIFOLD_PYBIND OFF CACHE BOOL "" FORCE)
set(MANIFOLD_JSBIND OFF CACHE BOOL "" FORCE)
set(MANIFOLD_DOWNLOADS OFF CACHE BOOL "" FORCE)
set(MANIFOLD_DEBUG OFF CACHE BOOL "" FORCE)
set(MANIFOLD_USE_BUILTIN_TBB OFF CACHE BOOL "" FORCE)
set(MANIFOLD_USE_BUILTIN_CLIPPER2 OFF CACHE BOOL "" FORCE)
set(MANIFOLD_USE_BUILTIN_NANOBIND OFF CACHE BOOL "" FORCE)

draftrig_fetch_shared_archive(
    manifold
    "https://github.com/elalish/manifold/archive/refs/tags/v3.0.1.tar.gz"
    "manifold-3.0.1"
    "CMakeLists.txt"
    manifold_SOURCE_DIR
)
add_subdirectory("${manifold_SOURCE_DIR}" "${CMAKE_BINARY_DIR}/_deps/manifold-build" EXCLUDE_FROM_ALL)
if(TARGET manifold)
    target_compile_options(manifold PRIVATE "-g0" "-fno-fast-math" "-ffunction-sections" "-fdata-sections" "-w" "$<$<CONFIG:Debug>:-O0>" "$<$<NOT:$<CONFIG:Debug>>:-O3>")
endif()

# ufbx v0.25.0 (MIT License) — single-file Binary & ASCII FBX importer
draftrig_fetch_shared_archive(
    ufbx
    "https://github.com/ufbx/ufbx/archive/refs/tags/v0.25.0.tar.gz"
    "ufbx-0.25.0"
    "ufbx.c"
    ufbx_SOURCE_DIR
)
add_library(ufbx STATIC "${ufbx_SOURCE_DIR}/ufbx.c")
target_include_directories(ufbx PUBLIC "${ufbx_SOURCE_DIR}")
target_compile_options(ufbx PRIVATE "-g0" "-ffunction-sections" "-fdata-sections" "-w" "$<$<CONFIG:Debug>:-O0>" "$<$<NOT:$<CONFIG:Debug>>:-O3>")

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
    lipsync_analyzer.cpp
    vfx_particles.cpp
    sculpt_engine.cpp
    mesh_uv_pro_engine.cpp
    pathtracer_engine.cpp
    fbx_importer.cpp
    subdiv_crease_engine.cpp
    sculpt_field_sdf.cpp
    smart_pbr_atlas_baker.cpp
    world_nature_pro.cpp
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
    lipsync_analyzer.cpp
    vfx_particles.cpp
    sculpt_engine.cpp
    mesh_uv_pro_engine.cpp
    pathtracer_engine.cpp
    fbx_importer.cpp
    subdiv_crease_engine.cpp
    sculpt_field_sdf.cpp
    smart_pbr_atlas_baker.cpp
    world_nature_pro.cpp
    PROPERTIES
    COMPILE_OPTIONS "$<$<NOT:$<CONFIG:Debug>>:-O3>;-Wall;-Wextra;-Werror;-fno-fast-math;-ffunction-sections;-fdata-sections"
)

target_include_directories(
    draftrig_native
    SYSTEM PRIVATE
    ${draco_SOURCE_DIR}/src
    ${draco_BINARY_DIR}
    ${joltphysics_SOURCE_DIR}
    ${pocketpy_SOURCE_DIR}/include
    ${meshoptimizer_SOURCE_DIR}/src
    ${xatlas_SOURCE_DIR}/source
    ${manifold_SOURCE_DIR}/include
    ${ufbx_SOURCE_DIR}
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

set(DRAFTRIG_DRACO_DEC_OBJLIBS
    draco_attributes
    draco_compression_attributes_dec
    draco_compression_attributes_pred_schemes_dec
    draco_compression_bit_coders
    draco_compression_decode
    draco_compression_entropy
    draco_compression_mesh_dec
    draco_compression_mesh_traverser
    draco_compression_options
    draco_compression_point_cloud_dec
    draco_core
    draco_dec_config
    draco_mesh
    draco_metadata
    draco_metadata_dec
    draco_point_cloud
    draco_points_dec
)

set(DRAFTRIG_DRACO_TARGET "")
if(TARGET draco_dec)
    set(DRAFTRIG_DRACO_TARGET draco_dec)
elseif(TARGET draco::draco_dec)
    set(DRAFTRIG_DRACO_TARGET draco::draco_dec)
elseif(TARGET draco_compression_decode AND TARGET draco_compression_mesh_dec AND TARGET draco_core)
    foreach(_dt IN LISTS DRAFTRIG_DRACO_DEC_OBJLIBS)
        if(TARGET ${_dt})
            target_compile_options(${_dt} PRIVATE "-g0" "-ffunction-sections" "-fdata-sections" "-w" "$<$<CONFIG:Debug>:-O0>")
            if(NOT _dt STREQUAL "draco_mesh")
                set_target_properties(${_dt} PROPERTIES UNITY_BUILD ON UNITY_BUILD_BATCH_SIZE 16)
            endif()
            list(APPEND DRAFTRIG_DRACO_TARGET ${_dt})
        endif()
    endforeach()
elseif(TARGET draco::draco)
    set(DRAFTRIG_DRACO_TARGET draco::draco)
elseif(TARGET draco_static)
    set(DRAFTRIG_DRACO_TARGET draco_static)
elseif(TARGET draco)
    set(DRAFTRIG_DRACO_TARGET draco)
else()
    message(FATAL_ERROR "Google Draco decoder CMake target not found")
endif()

foreach(_dtarget IN ITEMS draco_static draco)
    if(TARGET ${_dtarget})
        target_compile_options(${_dtarget} PRIVATE "-g0" "-w")
    endif()
endforeach()

target_link_libraries(
    draftrig_native
    PRIVATE
    ${DRAFTRIG_DRACO_TARGET}
    Jolt
    pocketpy
    meshoptimizer
    xatlas
    manifold
    ufbx
    ${jnigraphics-lib}
    ${log-lib}
    m
)
