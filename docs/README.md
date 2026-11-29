# Documentation system

This folder is both the MkDocs source for <https://watchthelight.github.io/shatterfish/> and
the place GitHub readers land. The body below is pulled into the site's home page.

<!-- --8<-- [start:body] -->

**Build locally**

```sh
uv run --no-project --with-requirements docs/requirements.txt mkdocs serve
uv run --no-project --with-requirements docs/requirements.txt mkdocs build --strict
```

Dependencies are pinned in `docs/requirements.txt`, compiled from `docs/requirements.in` with
`uv pip compile`. CI runs the strict build on every pull request and deploys `main` to GitHub
Pages (`.github/workflows/docs.yml`). A warning is a failure.

**Hand-written, generated, mirrored**

| Kind | Where | Who edits it |
|---|---|---|
| Hand-written knowledge | `docs/*.md`, `docs/adr/`, `docs/rules/` | People and the engineer, in the same PR as the code it describes |
| Generated | `docs/codex/` | The `:codex:generate` Gradle task only (E2); CI fails if the committed copy drifts. Never hand-edited |
| Published measurements | `docs/results/<date>-<sha>.md` | The rig (E3), through a reviewed PR |
| Mirrored | `bmad/` on the site | Rendered from `_bmad-output/` by `docs/hooks/bmad_artifacts.py` at build time; edit the BMAD files, not the site |
| Kept verbatim from upstream | `docs/getting-started-*.md`, `docs/recommended-changes.md` | Nobody; they are upstream files served from GitHub, excluded from the site because they link to repo files |
| Program seed | `docs/BOOTSTRAP-PROMPT.md` | Frozen; approved BMAD artifacts override it |

**Rules**

1. Docs change in the same PR as the code they describe. A PR that changes behaviour and not
   `docs/` needs a sentence in its description saying why.
2. Every statement about a game mechanic carries a `path:line` citation into the pinned upstream
   tag and, once it exists, a link to the test that checks it. See [Rules](rules/index.md).
3. Decisions go in ADRs (`docs/adr/`, MADR format). Ideas that are not being acted on go in
   `docs/ideas/`, one new file each (`<yyyy-mm-dd>-<slug>.md`) with a rationale.
4. Generated files are never hand-edited.
5. `docs/UPSTREAM.md` is updated in the same PR as any hook (`touches-upstream`).
6. A register that only repeats what the code or a folder says is built when the site is
   built, never typed (below). A list that two pull requests would both edit is a merge that
   passes in git and fails in CI.

**Built registers**

A *mirror* only repeats what the code or a folder already says. It is computed or built, and no
typed copy exists. A *guard* pins a decision or holds a number down on purpose; it stays typed in
exactly one place with its reason beside it. Never turn a guard into a mirror: a test that
compares the Brain's order with the Brain's order checks nothing.

| Register | Kind | Where it is built, or where its one typed copy lives |
|---|---|---|
| Ideas list, `docs/ideas/index.md` | mirror | `docs/hooks/ideas_index.py`, from the folder; `IdeasIndexTest` |
| Dated Results pages not in the table of `docs/results/index.md` | mirror | `docs/hooks/built_registers.py`, from the folder; the pages are left out of the nav; `BuiltRegistersTest` |
| Heuristics counts line of `docs/brain-rules.md` | mirror | `docs/hooks/built_registers.py`, from the rows of the generated table, which `HeuristicLinkTest` holds against the code |
| Rows column of `docs/rules/index.md` | mirror | `docs/hooks/built_registers.py`, from the page each entry links; `RulesIndexCountTest` holds that the cell is the placeholder |
| Policy names and fight reasons in `ShatterfishRunTest` | mirror | `Brain.policyNames()` and the string literals of `Fight.java`, read by the test |
| Policy order | guard | `PolicyOrderTest`, one line per Policy, so a new Policy adds one line |
| The unlinked allowlist and its ceiling | guard | `HeuristicLinkTest.UNLINKED` and `UNLINKED_CEILING` (a ceiling, not an exact count: a story that links a heuristic deletes its own entry) |

A new mirror gets a marker or a placeholder and a hook, and a test that holds that nobody types the
number back. Do not use a `merge=union` attribute for a register: it is read from the tree doing the
merge, so it does not apply when `main` is merged into a branch that lacks the line; it keeps both
sides of two edits to one line and shows no conflict; and it does not keep an order.

<!-- --8<-- [end:body] -->
