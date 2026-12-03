cmake_minimum_required(VERSION 3.22.1)
project("draftrig_native")

add_library(
    draftrig_native
    SHARED
    draftrig_native.cpp
)

# Android 15/16 (API 35/36) 16 KB ELF page-size alignment compliance
target_link_options(
    draftrig_native
    PRIVATE
    "-Wl,-z,max-page-size=16384"
)

find_library(log-lib log)

target_link_libraries(
    draftrig_native
    ${log-lib}
    m
)
