# macOS (Apple Silicon and Intel)

Not run yet, on 2026-12-09. Everything here comes from the [setup](https://github.com/scala-native/scala-native/blob/v0.5.13/docs/user/setup.md) of Scala Native 0.5.13 and from [the setup of its macOS CI](https://github.com/scala-native/scala-native/blob/v0.5.13/.github/actions/macos-setup-env/action.yml) at that tag. Verify each point on the first run, then replace this paragraph with what was found.

## What must be there

1. **clang**, from the command line tools of Xcode, which `xcode-select --install` brings. The documentation gives `brew install llvm` as its own way, and Xcode as an alternative; LLVM/Clang 16 or newer is needed, 16 being its baseline. The CI of Scala Native runs on `macos-26-intel` with JDK 25 and takes the LLVM that Homebrew installed on the runner, which it prefers to the clang of Xcode: `LLVM_BIN="$(brew --prefix llvm@<version>)/bin"`, or `brew install lld llvm@<version>` for a version the runner lacks.
2. **A JDK and sbt**, as for any build of this repository.
3. Nothing else: a version of zlib recent enough comes with macOS, says the documentation, and the binary links it by itself there.

## Build

```sh
sbt --client cliNative/compile
sbt --client cliNative/nativeLink
```

Scala Native finds a `clang` on the `PATH` by itself. To name another one, evaluate the lines of `sh .agents/skills/wiremap-native-build/scripts/env.sh --llvm "$(brew --prefix llvm)"` first. The binary is `target/out/native0.5/scala-3.9.0/wiremap-cli-native/wiremap-cli-native`, with no `.exe`. A release ships two macOS binaries, built on `macos-15` for Apple Silicon and on `macos-15-intel` for Intel: build on each, since the `withTargetTriple` cross-compilation of the documentation was not tried.

## What to find out on the first run

- Which clang linked, the clang of Xcode or the LLVM of Homebrew, and whether the other one would do as well: the less there is to install, the better the skill gets.
- The time of a link and the size of the binary, next to the 113 s to 130 s and the 6,145,536 bytes of Windows.
- What the binary needs of other libraries, with `otool -L <binary>`.
- The checks of the skill: `--version`, the golden report and the page of `otel-demo`. A page that differs from `docs/public/examples/otel-demo.html` is a finding of its own, since the layout computes in floating point: report it rather than regenerate the page.
- `view` without `--no-open` starts the default browser through `open`: leave that to the user.
