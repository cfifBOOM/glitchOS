#!/bin/bash
# Rebuild the offline Android CPU runtime and evaluator with the pinned upstream and NDK.
set -euo pipefail
project=$(cd "$(dirname "$0")/.." && pwd)
: "${LLAMA_SRC:?Set LLAMA_SRC to a checkout of ggml-org/llama.cpp}"
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to Android NDK r28c}"
test "$(git -C "$LLAMA_SRC" rev-parse HEAD)" = b1b770d90d94cad9e9ea5b993bdbc383a522fb28
grep -q 'Pkg.Revision = 28.2.13676358' "$ANDROID_NDK_HOME/source.properties"
tree=${GLITCHOS_ANDROID_TREE:-"$(dirname "$project")/lineage"}
cmake=${CMAKE:-"$tree/prebuilts/cmake/linux-x86/bin/cmake"}
ninja=${NINJA:-"$tree/prebuilts/build-tools/linux-x86/bin/ninja"}
abi=${DIALOG_ABI:-arm64-v8a}
case "$abi" in
    arm64-v8a) target=aarch64; cpu_flags=(-DGGML_CPU_ARM_ARCH=armv8.2-a+fp16) ;;
    x86_64) target=x86_64; cpu_flags=(-DGGML_AVX=OFF -DGGML_AVX2=OFF -DGGML_BMI2=OFF -DGGML_FMA=OFF -DGGML_F16C=OFF) ;;
    *) echo "Unsupported Android ABI: $abi" >&2; exit 2 ;;
esac
out=${DIALOG_BUILD_DIR:-"$project/build/dialog-$abi"}
"$cmake" -S "$LLAMA_SRC" -B "$out" -G Ninja -DCMAKE_MAKE_PROGRAM="$ninja" \
    -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-31 -DANDROID_STL=c++_static \
    -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=OFF -DGGML_NATIVE=OFF \
    "${cpu_flags[@]}" -DGGML_OPENMP=OFF -DGGML_CPU_KLEIDIAI=OFF \
    -DGGML_LLAMAFILE=OFF -DGGML_BACKEND_DL=OFF -DLLAMA_BUILD_COMMON=OFF \
    -DLLAMA_BUILD_TOOLS=OFF -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF \
    -DLLAMA_BUILD_MTMD=OFF -DLLAMA_BUILD_SERVER=OFF -DLLAMA_OPENSSL=OFF
"$cmake" --build "$out" --target llama -j "${DIALOG_BUILD_JOBS:-4}"
bin="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
sources="$project/native/dialog"
compiler="$bin/$target-linux-android31-clang++"
includes=(-I"$LLAMA_SRC/include" -I"$LLAMA_SRC/ggml/include")
libs=("$out/src/libllama.a" "$out/ggml/src/libggml.a" "$out/ggml/src/libggml-cpu.a" "$out/ggml/src/libggml-base.a" -ldl -llog)
"$compiler" -O2 -std=c++17 -static-libstdc++ "${includes[@]}" "$sources/dialog.cpp" \
    "$sources/bench.cpp" "${libs[@]}" -o "$out/glitchos-dialog-bench"
"$compiler" -O2 -std=c++17 -static-libstdc++ -shared -fPIC -fvisibility=hidden \
    -Wl,--exclude-libs,ALL -Wl,-soname,libglitchos_dialog.so -Wl,-z,defs "${includes[@]}" \
    "$sources/dialog.cpp" "$sources/jni.cpp" "${libs[@]}" -o "$out/libglitchos_dialog.so"
"$bin/llvm-strip" "$out/glitchos-dialog-bench" "$out/libglitchos_dialog.so"
dest="$project/vendor/contour/home/native/$abi"
mkdir -p "$dest"
install -m 0644 "$out/libglitchos_dialog.so" "$dest/libglitchos_dialog.so"
