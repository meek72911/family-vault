#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
ROOT=$PWD
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to an Android NDK r27c or compatible verified install}"
: "${BLOOD:=blood}"
NDK="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64"
mkdir -p host/include host/classes android
cp "$NDK/sysroot/usr/include/jni.h" host/include/
(
 cd core
 "$BLOOD" test
 "$BLOOD" check
 "$BLOOD" lint
 BLOOD_CC="$NDK/bin/clang" "$BLOOD" build vault_index --emit cdylib --emit-header "$ROOT/host/vaultblood.h" -o "$ROOT/host/libvaultblood.so"
 env -u BLOOD_CC "$BLOOD" build vault_index --target android-arm64 --emit cdylib --emit-header "$ROOT/android/vaultblood.h" -o "$ROOT/android/libvaultblood.so"
)
gcc -O2 -fPIC -shared -Ihost/include -Ihost core/jni.c -Lhost -lvaultblood -Wl,-rpath,'$ORIGIN' -o host/libfamilyindex.so
"$NDK/bin/aarch64-linux-android28-clang" -O2 -fPIC -shared -Iandroid core/jni.c -Landroid -lvaultblood -Wl,--no-undefined -Wl,-z,max-page-size=16384 -Wl,-soname,libfamilyindex.so -o android/libfamilyindex.so
