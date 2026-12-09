#!/bin/sh
# Builds zlib 1.3.1 as a static library for the clang of an LLVM directory on Windows, where Scala Native does not link zlib by itself. The
# output directory holds include/zlib.h and lib/zlib.lib, for the --zlib of scripts/env.sh. The zlib of vcpkg for its x64-windows-static
# triplet serves as well, when it is installed; one of another triplet was not tried.
#
#   sh scripts/build-zlib.sh --llvm <LLVM directory> --out <zlib directory>
#
# The C files are compiled with clang's default runtime library, the static one, which is also what the binary's own code uses.
set -eu

version=1.3.1
# The archive of the tag v1.3.1 on GitHub.
sha256=17e88863f3600672ab49182f217281b6fc4d3c762bde361935e436a95214d05c
url="https://github.com/madler/zlib/archive/refs/tags/v$version.tar.gz"

usage() {
  echo "usage: build-zlib.sh --llvm <LLVM directory> --out <zlib directory>" >&2
  exit 2
}

llvm=
out=
while [ $# -gt 0 ]; do
  case "$1" in
    --llvm) [ $# -ge 2 ] || usage; llvm=$2; shift 2 ;;
    --out) [ $# -ge 2 ] || usage; out=$2; shift 2 ;;
    *) usage ;;
  esac
done
[ -n "$llvm" ] && [ -n "$out" ] || usage
clang=
if [ -x "$llvm/bin/clang.exe" ]; then clang="$llvm/bin/clang.exe"; elif [ -x "$llvm/bin/clang" ]; then clang="$llvm/bin/clang"; fi
llvm_ar=
if [ -x "$llvm/bin/llvm-ar.exe" ]; then llvm_ar="$llvm/bin/llvm-ar.exe"; elif [ -x "$llvm/bin/llvm-ar" ]; then llvm_ar="$llvm/bin/llvm-ar"; fi
[ -n "$clang" ] && [ -n "$llvm_ar" ] || { echo "build-zlib.sh: no clang and llvm-ar in $llvm/bin" >&2; exit 2; }

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/src" "$work/obj"
echo "downloading $url"
curl -fsSL "$url" -o "$work/zlib.tar.gz"
echo "$sha256 *$work/zlib.tar.gz" | sha256sum -c - > /dev/null || { echo "build-zlib.sh: the archive of zlib $version is not the one expected" >&2; exit 1; }
tar -xzf "$work/zlib.tar.gz" -C "$work/src" --strip-components=1

rm -rf "$out"
mkdir -p "$out/lib" "$out/include"
# The two defines silence the warnings with which the headers of the C runtime mark the POSIX names that zlib uses, as zlib's own build does.
for source in "$work"/src/*.c; do
  "$clang" -O2 -D_CRT_SECURE_NO_DEPRECATE -D_CRT_NONSTDC_NO_DEPRECATE -c "$source" -o "$work/obj/$(basename "${source%.c}").obj"
done
"$llvm_ar" rcs "$out/lib/zlib.lib" "$work"/obj/*.obj
cp "$work/src/zlib.h" "$work/src/zconf.h" "$out/include/"
echo "built $out/lib/zlib.lib and $out/include/zlib.h"
