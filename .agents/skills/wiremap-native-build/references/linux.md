# Linux (x86_64 and aarch64)

Not run yet, on 2026-12-09. Everything here comes from the [setup](https://github.com/scala-native/scala-native/blob/v0.5.13/docs/user/setup.md) of Scala Native 0.5.13, from [the setup of its Linux CI](https://github.com/scala-native/scala-native/blob/v0.5.13/.github/actions/linux-setup-env/action.yml) at that tag and from the [list of what an `ubuntu-24.04` runner holds](https://github.com/actions/runner-images/blob/main/images/ubuntu/Ubuntu2404-Readme.md). Verify each point on the first run, then replace this paragraph with what was found.

## What must be there

1. **clang and the C++ standard library of GCC**: `sudo apt install clang libstdc++-12-dev` on Ubuntu, says the documentation; LLVM/Clang 16 or newer is needed, 16 being its baseline. The CI of Scala Native runs on `ubuntu-24.04` with the LLVM 18 that the runner holds, at `/usr/lib/llvm-18/bin`, which it exposes as `LLVM_BIN`, and installs `lld-18` and `libgc-dev`: `lld` is for link-time optimization and `libgc` for the Boehm collector, neither of which the `nativeConfig` of wiremap turns on.
2. **The header of zlib**, which `java.util.zip` needs, says the documentation, and which `zlib1g-dev` holds on Ubuntu. The CI of Scala Native installs no zlib on that runner, so the header is probably there already: check with `ls /usr/include/zlib.h` before installing anything.
3. **A JDK and sbt**, as for any build of this repository.

## Build

```sh
sbt --client cliNative/compile
sbt --client cliNative/nativeLink
```

Scala Native finds a `clang` on the `PATH` by itself. To name another one, evaluate the lines of `sh .agents/skills/wiremap-native-build/scripts/env.sh --llvm /usr/lib/llvm-18` first. The binary is `target/out/native0.5/scala-3.9.0/wiremap-cli-native/wiremap-cli-native`, with no `.exe`. A release ships two Linux binaries, built on `ubuntu-24.04` for x86_64 and on `ubuntu-24.04-arm` for aarch64: build on each.

## What to find out on the first run

- Which clang linked, and the time of a link and the size of the binary, next to the 113 s to 130 s and the 6,145,536 bytes of Windows.
- Whether `zlib.h` was there before anything was installed.
- What the binary needs, with `ldd <binary>`. `install.sh` promises "Linux with glibc 2.34 or later and zlib" for the binary it installs: one linked on the runner of the release keeps that promise, and one linked elsewhere may not. Alpine and the other distributions on musl are another matter, of which the release notes of 0.5.13 say only that their support "was improved"; a binary that is static altogether is not documented and was not tried.
- The checks of the skill: `--version`, the golden report and the page of `otel-demo`.
- `view` without `--no-open` starts a browser through `xdg-open`, which needs a desktop: pass `--no-open`, or set `CI` as the tests do.
