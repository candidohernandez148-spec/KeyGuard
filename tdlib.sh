#!/usr/bin/env bash
set -euo pipefail
root=$PWD
sdk=${ANDROID_HOME:?}
ndk=27.2.12479018
revision=ba53e6aefe05047ca11c476bfad519c5d580e7d5
mkdir -p .deps
if [[ ! -d .deps/td/.git ]]; then git init .deps/td; fi
cd .deps/td
git fetch --depth=1 https://github.com/tdlib/td.git "$revision"
git checkout --detach FETCH_HEAD
cd example/android
export CMAKE_BUILD_PARALLEL_LEVEL=3
ssl="$PWD/third-party/openssl-3.5.5"
if [[ ! -f "$ssl/arm64-v8a/lib/libcrypto.a" ]]; then
  ./build-openssl.sh "$sdk" "$ndk" "$ssl" openssl-3.5.5
fi
./build-tdlib.sh "$sdk" "$ndk" "$ssl" c++_static JSONJava 26 arm64-v8a
out="$root/app/src/main"
mkdir -p "$out/jniLibs/arm64-v8a" "$out/java/org/drinkless/tdlib"
cp tdlib/libs/arm64-v8a/libtdjsonjava.so "$out/jniLibs/arm64-v8a/"
cp tdlib/java/org/drinkless/tdlib/JsonClient.java "$out/java/org/drinkless/tdlib/"
cp ../../LICENSE_1_0.txt "$out/java/org/drinkless/tdlib/"
