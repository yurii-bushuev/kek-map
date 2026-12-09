#!/bin/sh
# Prints, as lines to evaluate, the environment that links wiremap with Scala Native on this system.
#
#   eval "$(sh scripts/env.sh --llvm <LLVM directory> --zlib <zlib directory>)"  on Windows, when clang is not on the PATH
#   eval "$(sh scripts/env.sh --zlib <zlib directory>)"                          on Windows, when it is
#   eval "$(sh scripts/env.sh --llvm <LLVM directory>)"                          on macOS or Linux, when clang is not on the PATH
#
# Scala Native finds clang through LLVM_BIN or the PATH. On Windows it links zlib only through SCALANATIVE_INCLUDE_DIRS,
# SCALANATIVE_LIB_DIRS and SCALANATIVE_LINKING_OPTIONS, and the library is whichever of libzs.lib, zs.lib and zlib.lib is in the directory,
# as in the CI of Scala Native. The LLVM directory holds bin/clang and the zlib directory include/ and lib/, as scripts/build-zlib.sh
# makes them. Paths are printed in the form of the system, so that Git Bash leaves them as they are.
set -eu

usage() {
  echo "usage: env.sh [--llvm <LLVM directory>] [--zlib <zlib directory>]: on Windows --zlib is needed" >&2
  exit 2
}

system_path() {
  if command -v cygpath > /dev/null 2>&1; then cygpath -w "$1"; else printf '%s\n' "$1"; fi
}

llvm=
zlib=
while [ $# -gt 0 ]; do
  case "$1" in
    --llvm) [ $# -ge 2 ] || usage; llvm=$2; shift 2 ;;
    --zlib) [ $# -ge 2 ] || usage; zlib=$2; shift 2 ;;
    *) usage ;;
  esac
done

if [ -n "$llvm" ]; then
  if [ -f "$llvm/bin/clang.exe" ] || [ -f "$llvm/bin/clang" ]; then echo "export LLVM_BIN='$(system_path "$llvm/bin")'"; else
    echo "env.sh: no clang in $llvm/bin" >&2
    exit 2
  fi
elif ! command -v clang > /dev/null 2>&1; then
  echo "env.sh: no clang on the PATH: give --llvm <LLVM directory>" >&2
  exit 2
fi

case "$(uname -s)" in
  Windows_* | MSYS* | MINGW* | CYGWIN*)
    [ -n "$zlib" ] || usage
    if [ ! -f "$zlib/include/zlib.h" ]; then echo "env.sh: no zlib.h in $zlib/include" >&2; exit 2; fi
    library=
    for candidate in libzs.lib zs.lib zlib.lib; do
      if [ -z "$library" ] && [ -e "$zlib/lib/$candidate" ]; then library=$candidate; fi
    done
    if [ -z "$library" ]; then echo "env.sh: none of libzs.lib, zs.lib and zlib.lib in $zlib/lib" >&2; exit 2; fi
    echo "export SCALANATIVE_INCLUDE_DIRS='$(system_path "$zlib/include")'"
    echo "export SCALANATIVE_LIB_DIRS='$(system_path "$zlib/lib")'"
    echo "export SCALANATIVE_LINKING_OPTIONS='-l${library%.lib}'"
    ;;
  *) [ -z "$zlib" ] || echo "env.sh: zlib comes with $(uname -s), so --zlib is not needed" >&2 ;;
esac
