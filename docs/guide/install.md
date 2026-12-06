# Install

## Claude Code

```
/plugin marketplace add ghostdogpr/wiremap
/plugin install wiremap@wiremap
```

This installs the skill and the `wiremap` command, which downloads the release the skill needs the first time Claude runs it, and again when a plugin update needs a newer one.

::: info
The plugin's `wiremap` is on the `PATH` of Claude's shell only. To run `wiremap` in your own terminal, install it as below; that one takes precedence, so keep it at least as recent as the skill needs: the skill checks and offers to update it.
:::

## Codex

```bash
codex plugin marketplace add ghostdogpr/wiremap
codex plugin add wiremap@wiremap
```

This installs the skill; install the command as below.

::: tip
If `wiremap` is missing, or older than the release the skill needs, the skill asks before running the install script for you.
:::

## Other agents

The skill is a standard, self-contained `SKILL.md` folder, so any agent with skills support (Cursor, Gemini CLI, OpenCode and others) can use it. Install it with the [`skills`](https://github.com/vercel-labs/skills) command:

```bash
npx skills add ghostdogpr/wiremap
```

It asks which agents to install it for. Or copy [`skills/wiremap/`](https://github.com/ghostdogpr/wiremap/tree/main/skills/wiremap) into your agent's skills folder.

Then install the command as below.

## Terminal

```bash
curl -fsSL https://raw.githubusercontent.com/ghostdogpr/wiremap/main/install.sh | sh
```

This installs the latest `wiremap` in `~/.local/bin` on Linux and macOS; set `WIREMAP_INSTALL_DIR` to install it elsewhere, and `WIREMAP_VERSION` (such as `v0.1.0`) for another release.

::: warning Linux
The binary needs glibc 2.34 or later (Ubuntu 22.04, Debian 12, RHEL 9 and later) and zlib.
:::

On Windows, put `wiremap.exe` from the [latest release](https://github.com/ghostdogpr/wiremap/releases/latest)'s `wiremap-windows-x86_64.zip` on your `PATH`.

::: warning Windows
`wiremap check` expects LF line endings in the model files: add `wiremap/** text eol=lf` to `.gitattributes`.
:::

Next: [your first model](first-model.md).
