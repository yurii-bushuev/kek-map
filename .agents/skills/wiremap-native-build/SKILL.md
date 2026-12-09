---
name: wiremap-native-build
description: Build wiremap's native executable with Scala Native (`cliNative/nativeLink`) on a developer machine or a CI runner, and check that the binary is right. Use whenever the user asks to build, link, package or test the native wiremap binary (`wiremap`, `wiremap.exe`), to set up or check the Scala Native toolchain (LLVM/clang, the C++ tools of Visual Studio, zlib), or when a Scala Native build fails with unknown symbols, missing resources, clang or zlib errors, even when Scala Native is not named.
---

# Building the native wiremap

`cliNative/nativeLink` links `wiremap` with [Scala Native](https://scala-native.org/en/latest/) 0.5.13: the sources of `cli` on the Native builds of `model` and `viewer`, in `Mode.releaseSize` with embedded resources. The binary comes out at `target/out/native0.5/scala-<scala version>/wiremap-cli-native/wiremap-cli-native.exe` on Windows and without `.exe` elsewhere; `native/wiremap.cli.Main.exe` next to it is the same file. Compiling needs nothing beyond sbt. Linking needs clang, and zlib because `view --link` deflates its data with `java.util.zip`.

The Windows path was run end to end on Windows 10 x64 on 2026-12-09, and [references/windows.md](references/windows.md) records what was observed. The macOS and Linux paths come from Scala Native's documentation and from its own CI, and have not been run yet: expect to verify them, and write what you find back into their files.

## Steps

1. Read the reference for the system at hand before anything else: [windows.md](references/windows.md), [macos.md](references/macos.md) or [linux.md](references/linux.md). Each one lists what must be installed, how Scala Native finds it, and what is specific to that system.
2. Check the prerequisites with that file's checklist and tell the user what is missing. Install nothing into the system without the user's yes. With it, install as the reference says; without it, take the way the reference gives that leaves the system alone: a toolchain unpacked into a directory of its own and pointed at with environment variables.
3. Expose the toolchain. [scripts/env.sh](scripts/env.sh) prints the lines to evaluate: `eval "$(sh .agents/skills/wiremap-native-build/scripts/env.sh --llvm <LLVM directory> --zlib <zlib directory>)"` on Windows, where both directories are needed; `eval "$(sh .agents/skills/wiremap-native-build/scripts/env.sh --llvm <LLVM directory>)"` on macOS or Linux when clang is not on the `PATH`. On Windows, [scripts/build-zlib.sh](scripts/build-zlib.sh) builds the zlib directory from source when there is no vcpkg one.
4. Build. `sbt --client reload` after a change to the build files, then `sbt --client cliNative/compile`, then `sbt --client cliNative/nativeLink`. The link prints its stages and ends with `Total (<ms>)`. When `sbt --client` fails in its launcher, with an unresolved `scala-compiler`, the `sbt` on the `PATH` is too old for sbt 2: run a launcher that knows sbt 2 directly, such as the one of IntelliJ's Scala plugin, `java -jar <IntelliJ>/plugins/Scala/launcher/sbt-launch.jar <commands>`.
5. Check the binary, from the directory `sbt` printed: `<binary> --version` prints `wiremap <version>`, never `wiremap dev`, which means the resources were not embedded; `<binary> report --base model/src/test/resources/otel/457/base --root model/src/test/resources/otel/457/head` is byte for byte `model/src/test/resources/otel/457/report.md`; `<binary> view --root docs/examples/otel-demo --out <tmp>/otel-demo.html --no-open` writes a file equal to `docs/public/examples/otel-demo.html`, unless the viewer changed since that page was generated. The tests stay on the JVM, as everywhere in this repository: the Native projects have none, since their suites need what the javalib of Scala Native lacks.
6. Report the path of the binary, its size, the link time, everything you installed, and every difference from the reference file, and put those differences into the file.

## What breaks, and why

Scala Native compiles the JVM's own sources of wiremap (`<module>/jvm`) unchanged, so a failure is usually one of these:

- **`Not found: NativePlatform`** while loading the build: `sbt-scala-native` does not bring `NativePlatform` and `.native`; the plugin `org.portable-scala:sbt-scala-native-crossproject` does.
- **`value %%% is not a member of String`**: in sbt 2 a dependency on every platform is written with `%%`, which resolves to `_native0.5_3` for a Native project. `%%%` was the operator of sbt 1.
- **`Unknown type` or `Unknown static method` at `nativeLink`**: the code uses a class of the JDK that Scala Native's javalib lacks. `java.util.Locale` is one: compare `String`s with `regionMatches(true, ...)` or `equalsIgnoreCase` instead. The check comes before any C is compiled, so the fix is in Scala code.
- **`PatternSyntaxException: Lookbehind (?<=X) is not supported in Scala Native`** at run time: the regex engine of Scala Native has no lookbehind and no backreferences. Split with `indexOf` in a loop instead, as `Repository.lines` does.
- **`the viewer's resource page.html is missing from the build`**, or `wiremap dev`: resources are embedded only when `nativeConfig` has `withEmbedResources(true)`. The link then logs an `Embedded resource:` line for each one, `wiremap-version.txt` from the build's `resourceGenerators` included.
- **`clang` not found, or `No such file or directory`** on a header: `LLVM_BIN` does not point at the directory with `clang`, or on Windows the C++ tools of Visual Studio are missing, which clang finds by itself when they are installed.
- **Unresolved `deflateInit2_`, `deflate` or `inflate`** at the link: zlib is not linked. On Windows it never is automatically: set `SCALANATIVE_INCLUDE_DIRS`, `SCALANATIVE_LIB_DIRS` and `SCALANATIVE_LINKING_OPTIONS=-l<library>`, as [scripts/env.sh](scripts/env.sh) does.
- **A `.exe` that needs a DLL next to it**: not expected. The Windows binary imports only `KERNEL32.dll`, `ADVAPI32.dll`, `USERENV.dll` and `dbghelp.dll`, all of Windows; `llvm-readobj --coff-imports <binary>` from the LLVM directory lists them.
