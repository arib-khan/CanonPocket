cmake_minimum_required(VERSION 3.22.1)
project(pocketcodec C)
add_library(pocketcodec SHARED bridge.c upstream/hiscoa-compress.c upstream/hiscoa-common.c)
target_compile_options(pocketcodec PRIVATE -Wall -Wextra)
