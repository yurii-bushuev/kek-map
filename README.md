# Wiremap

[![Release](https://img.shields.io/github/v/release/ghostdogpr/wiremap)](https://github.com/ghostdogpr/wiremap/releases/latest)
[![CI](https://github.com/ghostdogpr/wiremap/actions/workflows/ci.yml/badge.svg)](https://github.com/ghostdogpr/wiremap/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](https://opensource.org/licenses/Apache-2.0)

**Track your architecture.** A map of your system and how it evolves, maintained by an agent.

- **Written by your agent**: the Wiremap skill for Claude Code and Codex reads your code and writes the model.
- **Backed by evidence**: every node and edge points to the line of code that makes it. `wiremap check` fails when that line is gone.
- **Architecture rules**: say what must never happen, and `check` fails on the edge that does it.
- **Review the architecture**: a change report for each pull request, and an interactive map of the system.

### Read the [documentation](https://ghostdogpr.github.io/wiremap/).

## Install

The `wiremap` command carries its agent skills. In the repository, run:

```bash
wiremap skill install
```

This writes the skills into `.claude/skills/`, for Claude Code. For Codex, `--target codex` writes them into `.agents/skills/`, and `--target <dir>` into a directory you name, for any other agent. Commit them with the code: `wiremap skill check` later tells when they differ from the installed `wiremap`.

## Your first model

In the repository you want to map, ask your agent:

> Extract a Wiremap model of this repository.

It writes `wiremap/model.txt` and `wiremap/evidence.txt`, runs `wiremap check` until the model is valid, and ends with the choices it made, which you can keep as conventions in `wiremap/conventions.md`. Then look at it, and commit `wiremap/` with the code:

```bash
wiremap check
wiremap view
```

After a change, ask the agent to "update the Wiremap model", and see the change with `wiremap report --base <dir>` or `wiremap view --base <dir>`.

The [guide](https://ghostdogpr.github.io/wiremap/guide/introduction) covers the rest, and the reference is in the skill: the [model specification](skills/wiremap/format.md) and the [CLI usage](skills/wiremap/cli.md).

If you find Wiremap useful, consider [sponsoring me on GitHub](https://github.com/sponsors/ghostdogpr) to support continued development.
