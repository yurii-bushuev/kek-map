# Install

`wiremap` brings its own agent skills: the command comes first, then `wiremap skill install` writes the skills into the repository, where its agents read them and where they are committed with its code.

## The command

::: info
Where `wiremap` is downloaded from is not public yet. Until it is, get it from the person who builds it, or build it from this repository with the skill in `.agents/skills/wiremap-native-build/`.
:::

## The skills

In the repository, run:

```bash
wiremap skill install
```

This writes the skills into `.claude/skills/`, which Claude Code reads. For Codex, `--target codex` writes them into `.agents/skills/`, and `--target <dir>` into a directory you name, for any other agent with skills support. The command ends with a line it suggests for the repository's `AGENTS.md`, which it doesn't write: add it by hand, and commit the skills with the code.

An agent can do this for you: when `wiremap` is missing, or the repository has no Wiremap skill yet, say so and ask it to set up Wiremap.

After a `wiremap` update, `wiremap skill check` prints the skill files that differ from the installed version, and `wiremap skill install` rewrites them.

::: warning Windows
`wiremap check` expects LF line endings in the model files: add `wiremap/** text eol=lf` to `.gitattributes`.
:::

Next: [your first model](first-model.md).
