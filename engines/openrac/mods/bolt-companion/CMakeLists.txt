# SPDX-License-Identifier: MIT
# Bolt companion mod for OpenRAC. Built by engines/openrac/build_android.sh against the pinned
# OpenRAC checkout's SDK:  -DOpenRACMod_DIR=<OpenRAC>/sdk/cmake -DBOLT_INCLUDE=<bolt>/app/src/main/cpp/include
cmake_minimum_required(VERSION 3.20)
project(bolt_companion LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)

find_package(OpenRACMod 1.9 REQUIRED)
openrac_add_mod(bolt_companion MANIFEST openrac-mod.json SOURCES src/bolt_companion.cpp)
target_include_directories(bolt_companion PRIVATE "${BOLT_INCLUDE}")
