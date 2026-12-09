---
name: wiremap-setup
description: Set up Wiremap in a repository when it has no Wiremap skill yet, or bring the skill to the version of the installed `wiremap`. Use when asked to set up or install Wiremap, and whenever a task needs the wiremap skill and the repository doesn't have it.
---

# Wiremap setup

Wiremap's skills are written by its `wiremap` command: `wiremap skill install` copies the skills of the `wiremap` on `PATH` into the repository, where its agents read them. So `wiremap` comes first, then the skills. This skill is one of them: when the repository has it, `wiremap` was there.

1. Run `wiremap --version` from the repository root.

   - When it prints a version, go on.
   - When there is no `wiremap`, stop and tell the user: Wiremap needs the `wiremap` command, which is not installed here, and where to get it is their team's to say (the address it is downloaded from, or the person who builds it). Ask for it, and offer to install the command and to go on once they answer. Install nothing without their yes, and don't replace what they do by hand.

2. Read the target. `wiremap skill install` writes into `.claude/skills/<name>/` under the repository root, which Claude Code reads; `--target codex` writes into `.agents/skills/`, and `--target <dir>` into a directory the user names, which is what any other agent needs: ask for it when the user doesn't give one.

3. Run `wiremap skill install` there, such as `wiremap skill install --target codex`, or with `--root <dir>` for a repository root that isn't the current directory. It prints each file it wrote, then a suggested line for the repository's `AGENTS.md`. It is committed with the repository: propose committing the skills, and write the line into `AGENTS.md` only when the user says so.

4. Use the `wiremap` skill, next to this one, for what the user asked: write or update the model of the repository, or report a change.

When the skills are already there and only some differ from the `wiremap` installed, step 3 rewrites those. To know without writing, run `wiremap skill check` with the same target: it prints the files that differ and exits 1 when there are any.
