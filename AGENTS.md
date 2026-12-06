# Agent instructions

Wiremap is a command-line tool that checks, reports on and draws an architecture model committed in a repository, and the contexts that say what its system does. It builds with sbt 2 and Scala 3 on JDK 25.

## Modules

- `model` holds the model: its format, parser and formatter, validator, model diff and change report, and the contexts of `wiremap/context`, `wiremap/job` and `wiremap/external` with their own parser, formatter and validator. It uses fastparse. The report's golden tests include otel-demo models under `model/src/test/resources/otel/`, kept in canonical form and following the skill's rules, and `model/src/test/resources/ticket-booking/` is the pilot `ticket-booking-aecor` in the format of the contexts.
- `viewer` draws a model as a self-contained page: the layout, the shapes and the page's data, and on the JVM the page template `page.html`, the fonts and what writes a page or a link. It depends on `model`.
- `cli` is the `wiremap` command-line tool, with the `check`, `fmt`, `report` and `view` commands that `skills/wiremap/cli.md` describes. It depends on the JVM builds of `model` and `viewer`, uses mainargs, and is released as a GraalVM native image. `Main.run` runs a command line and returns its exit status, so tests call it with their own streams; tests never open a browser, so they set `CI` or pass `--no-open`.

Tests in all three modules use munit. `model` and `viewer` cross-compile to the JVM and to Scala.js, for the editor to come: their shared sources stay in `<module>/src`, what only the JVM has in `<module>/jvm`, such as file access and the page's resources, and what only Scala.js has in `<module>/js`. Tests are shared too but run on the JVM only; `viewerJS/fastLinkJS` proves that the shared code links for Scala.js, through `Entry.scala`, which must call every shared entry point.

`skills/wiremap/` is the agent skill that writes a model, updates it and reports a pull request's change. It holds the format spec, `format.md`, of the architecture and of the contexts, and the command reference, `cli.md`, which the docs site includes as pages, so the skill is self-contained and there is one copy of each. When you change the format or the CLI's commands, update them and check the rest of the skill too; `SpecExampleSuite` reads the examples of `format.md` and fails when one is not canonical or not valid. `SKILL.md` still describes the architecture alone: writing contexts is the next stage's skill. The repository is its own plugin marketplace for Claude Code and Codex (`.claude-plugin/`). In Claude Code the plugin's `bin/` is on the `PATH` of Claude's shell: `bin/wiremap` runs the release that `skills/wiremap/wiremap-version.txt` names, which it downloads with `install.sh` into a per-version user cache directory on first use, or a `wiremap` on the `PATH` at least that recent, so binaries never go in git. `BinSuite` tests it with a fake release and never touches the real cache.

## Building and testing

- Run sbt with `sbt --client <command>`. Run `sbt --client reload` on its own when the build changes, and `sbt --client shutdown` before a command that needs new environment variables or JVM options.
- `test` runs the tests of all three modules, on the JVM. `viewerJS/fastLinkJS` links the Scala.js build, which CI runs too.
- `fmt` formats the sources and the build, and `check` verifies the formatting. Run `fmt` before you finish.
- `cli/nativeImage` builds the native image at `target/out/jvm/scala-3.9.0/wiremap-cli/native-image/wiremap`. The plugin downloads GraalVM through Coursier, or uses `GRAALVM_HOME` when it is set. The version printed by `wiremap --version` is the build's `version`, which sbt-dynver takes from the git tag (`v0.1.0` gives `0.1.0`).
- `.github/workflows/release.yml` builds the native image for each platform when a release is published, checks that `skills/wiremap/wiremap-version.txt` and the binary both give the release's version (so a release bumps that file first) and that it prints the golden report of `model/src/test/resources/otel/457/` byte for byte, and uploads it compressed to the release; `install.sh` installs it from there.
- None of the workflows in `.github/workflows/` starts on its own in this repository: each runs by hand only, from the Actions tab, since their `push`, `pull_request` and `release` triggers are taken out. Nothing checks a push here, so run the commands above before you push.
- `docs/` is the VitePress docs site; its reference pages include `skills/wiremap/format.md` and `cli.md`. `npm ci && npm run docs:build` in `docs/` builds it and fails on a dead link. Its live demo is the viewer page `docs/public/demo/bookshop.html`, embedded by `docs/.vitepress/theme/WiremapDemo.vue` with `?embed&theme=` and a tab (`?embed` shows only the map card, fitted whole, opens the full page on a click, and posts its height to the host): `scripts/docs-demo.sh` regenerates it from the made-up bookshop model in `docs/demo/{base,head}/`, so run it, with a `wiremap` built from this checkout, after changing that model or the viewer. It also writes the variants other guide pages embed, through the component's `page`: `docs/demo/violation/`, the head with a rule that only orders calls outside systems, which shipping's call to the carrier breaks, and `docs/demo/proposal/`, the head with a planned notifications service, with their pages `bookshop-violation.html` and `bookshop-proposal.html`. Last, it writes `docs/public/view/index.html`, the demo page with its data taken out, the viewer the site hosts for the links of `report --link` and `view --link`, which read their data from the URL fragment; `ViewerSuite` fails while that file is stale. `WIREMAP_VIEWER_URL` points those links elsewhere, such as `http://localhost:5179/wiremap/view/index.html` on the dev server, for testing.

## Scala

- Scala 3 code uses braces, never the indentation syntax, because the build compiles with `-no-indent`.
- Do not call operations that throw on inputs the type allows, such as `.head`, `.get`, `Map#apply`, casts and non-exhaustive matches.
- Code shared with Scala.js, everything under `<module>/src`, uses nothing of the JVM: `CodePoints` stands in for `String#codePoints` and `Arrays.compare`, and files are read only from `<module>/jvm`.
- Import names explicitly when they fit on one line; otherwise use a wildcard.
- Scaladoc goes on types only, with no `@param`: one short sentence on what the type is. Adding a field to a type doesn't extend its Scaladoc.

## Docs

- Markdown docs put each paragraph and list item on one line, never hard-wrapped.
