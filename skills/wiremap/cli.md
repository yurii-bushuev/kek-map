# The wiremap command

`wiremap` checks, formats, reports on and draws the model of one repository, as [the format](format.md) describes it: its architecture and its contexts.

```
wiremap check [--root <dir>]
wiremap fmt [--root <dir>]
wiremap report --base <dir> [--link] [--root <dir>]
wiremap view [--base <dir>] [--out <file> | --link] [--no-open] [--root <dir>]
wiremap skill install [--target claude | codex | <dir>] [--root <dir>]
wiremap skill check [--target claude | codex | <dir>] [--root <dir>]
```

Every command works on the repository root given by `--root`, the current directory by default. It doesn't look for `wiremap/` in parent directories, but `check` reads an anchor path that starts with `/` from the git root at or above it, so `--root services/billing` checks the model of one directory of a monorepo. Each problem's location and each file `fmt` prints start with `--root` as given, or with `--base` for the base's problems, so they hold from the current directory.

The exit status is 0 on success, 1 when a model has problems or a directory or file can't be read or written, and 2 on a wrong command line. `wiremap --help` prints the usage and `wiremap --version` the version. The exit status of `skill check` is 1 when the skills differ, as `check` returns it for a model's problems.

## check

`check` validates the model and evidence against the repository, and the files of the contexts against each other. A repository with contexts MAY have neither `wiremap/model.txt` nor `wiremap/evidence.txt`, in which case only the contexts are checked; one without the other is a problem. It prints one `file:line: message` line per problem, then the number of problems. A rule violation is followed by the anchors of the edge that breaks the rule, and an anchor that doesn't hold by its text, each on an indented line. On a valid model it prints nothing.

## fmt

`fmt` rewrites `wiremap/model.txt`, `wiremap/evidence.txt` and every file of the contexts in canonical form, and prints each file it changed, the architecture's first. It changes only layout and order. When a file doesn't parse, it prints the syntax problems and changes no file. There is no check mode: `check` already fails on a file that isn't canonical.

## report

`report --base <dir>` prints, in Markdown on stdout, what changed from the model of the repository root `<dir>` to the model at `--root`. Both are directories, such as two checkouts. A base without `wiremap/` is an empty model, so the change that adopts Wiremap reports everything as added; a base with contexts but no architecture is an error, since the report compares the two files of the architecture and says nothing of the contexts. Only the files need to parse: `report` doesn't validate them.

The report starts with `# Architecture change` and a summary line, then these sections, each left out when it is empty:

- Nodes: nodes added, removed and changed.
- Edges: Added, Removed and Changed.
- Groups: groups added, removed and changed, with their members and inner groups.
- Rules: rules added and removed.
- Anchors moved: the anchors gained and lost by nodes, edges and groups that both models have and the head doesn't change.

Items are written in model syntax and each change as `name: before → after`, followed by the item's anchors in evidence syntax: the head's for added and changed items, the base's for removed ones. When only anchors changed, the summary line is "No architecture change." followed by what moved. The same inputs always give the same bytes. A report, like a viewer page or link, holds the anchors' snippets, lines copied from the repository's files: anyone who has it can read those lines.

With `--link`, the report ends with a line `[Open in the viewer](<link>)`, which opens the change on the Change tab of the viewer that the docs site hosts, https://ghostdogpr.github.io/wiremap/view/. The link carries the whole page's data, compressed, after its `#`: browsers never send that part to a server, and the hosted page loads nothing else. It also carries the version of the data, and the hosted page opens only links of its own version, so a link made by an older or newer `wiremap` says so and asks for `view` instead. The model of the OpenTelemetry demo, about 20 nodes with their anchors, gives a link of 6 to 10 KB.

## view

`view` writes the viewer page, a self-contained HTML file, and prints its path. With `--base <dir>`, the page also shows the change from the model at `<dir>`, which may have no `wiremap/`, as for `report`. The page goes to `--out`, or `wiremap.html` in the current directory. Only the files need to parse.

The page has a **Map** tab for the architecture and a **Processes** tab for the contexts, and a **Change** tab with `--base`. A tab is there only when it has something to draw, so a repository with contexts and no architecture has the Processes tab alone.

On the Processes tab, each context is a region holding its aggregate, the states of that aggregate in a band along the top, and its commands and its events below, each job is a node outside the regions, and each external system is a dashed region holding its commands. A state sits where it is entered: after each event whose `to` edge reaches it, which is solid, and before the commands and the events that apply in it or from it, whose `in` and `from` edges are drawn back to it, grey and dashed. Hover or tap a node for its panel: what it is, its description, which is the comment before its declaration, the states of an aggregate, the commands and the events that reach a state, a job's service and when it runs, and its edges. Click a region, or pick a context or an external in the toolbar's `Show` list, to light all it holds together with the nodes it reaches; click it again for the overview. `#processes/<id>` in the page's fragment opens the tab on a node, a context or an external; a state is a node too, under `<context id>.<state id>`, such as `order.created`.

When the model has no groups, at least one outside node and at least two nodes that aren't outside, actors aside, the Map draws a boundary around those nodes, named after the directory `--root` names. The boundary is not part of the model: no other tab, and no report, shows it.

The Map draws three or more outside externals that the same nodes reach in the same ways, with no edges of their own and in no group, as one node such as "31 outside systems", whose panel lists each of them, and the Change tab bundles only those the change leaves as they were. A service, job, store or channel with no name and a dotted id is labelled on the Map and the Change tab with the last segments of its id, as few as keep labels apart, such as `Order` for `net.example.orders.domain.Order`.

`view` then opens the page in the default browser, through `xdg-open`, `open` or `start`, except with `--no-open` or when the `CI` environment variable is set. If the browser can't be opened, the path printed is all there is, and the exit status is still 0.

With `--link`, `view` writes no page and opens nothing: it prints the link to the hosted viewer that `report --link` prints, on the Change tab with `--base`, on the Map without it, and on the Processes tab when the repository has contexts and no architecture.

## skill

A `wiremap` command carries its agent skills, this one and the setup skill that installs it, and writes them into a repository, where its agents read them and where they are committed with its code. Both commands work on the repository root given by `--root` and write into the directory that `--target` names: `claude`, the default, for `.claude/skills/`, which Claude Code reads; `codex` for `.agents/skills/`; or any other value as a directory, for an agent with its own.

`skill install` writes every file of every skill, each under `<target>/<skill name>/`, creating the directories. It prints the path of each file it wrote and nothing for a file that is already there as this `wiremap` carries it, so a second run prints only the line it suggests for the repository's `AGENTS.md`, which it never writes: commit the skills and add that line by hand. A file that a skill no longer has stays where it is.

`skill check` writes nothing. It prints the path of each file that differs from what this `wiremap` carries, or is missing, with `1 problem` or their number, and exits 1; on skills up to date it prints nothing and exits 0. So it tells that the skills of a repository came from another `wiremap`.
