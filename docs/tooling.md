# Tooling inventory

*Written in Session 1 (2026-09-03). Re-verify when Claude Code, BMAD, or the skill set changes. Rule: for any task that BMAD has a workflow for, use the BMAD skill; use the user-level skill only where flagged below as complementary.*

## 1. Environment (laptop)

| Item | Found | Notes |
|---|---|---|
| OS / shell | Windows 11 Pro 10.0.26200; PowerShell 7.6 primary, Git Bash (MSYS) available | Commands in this repo are written for Git Bash unless noted; `pwsh` on PATH |
| git | 2.52.0.windows.1 | |
| gh | 2.93.0 | Logged in as `watchthelight`, SSH protocol; scopes `repo`, `admin:org`, `admin:public_key`, `delete_repo`, `gist` |
| Node.js / npm | v20.20.0 / 10.8.2 | Meets BMAD's 20+ requirement |
| Python | 3.11.9 (`python`), 3.13.14 (`python3`) | MkDocs will use `uv` |
| uv | 0.11.15 | Hosts `bmad-loop`; runs BMAD's `resolve_config.py` |
| JDK | Zulu 21.0.11 LTS (`JAVA_HOME`), also Microsoft OpenJDK 21.0.10 / 21.0.11 | Upstream recommends Java 21; `appJavaCompatibility = VERSION_11`; Gradle wrapper 9.4.0 |
| tmux / psmux | absent | Only matters for `bmad-loop run` (unattended loop); not needed for the interactive sessions |
| Android SDK | absent, by design | Must never be required |

## 2. BMAD Method

| Item | Value |
|---|---|
| Version | 6.11.0 (installed 2026-09-03) |
| Modules | core 6.11.0, **bmm** 6.11.0, **cis** v0.3.2, **tea** v1.24.0, bmb v2.2.2, gds v0.7.2 (unused; see note), bmad-loop v0.11.1 |
| Tool | Claude Code; skills under `.claude/skills/` (110 dirs) |
| Output folder (actual) | `_bmad-output/` — `planning-artifacts/`, `implementation-artifacts/`, `test-artifacts/`. The bootstrap prompt asked for `docs/bmad/`; the installer default was kept. MkDocs nav will point at `_bmad-output/planning-artifacts/`. |
| Project knowledge folder | `docs/` |
| Config | `_bmad/config.toml` (installer-owned, read-only), `_bmad/bmm/config.yaml`; overrides go in `_bmad/custom/` |
| User name / language | Bash / English |
| Help catalog | `_bmad/_config/bmad-help.csv`; `/bmad-help` reads it |

### 2.1 Phase → skill name map (this BMAD version)

| Phase | Bootstrap-prompt name | Skill to invoke | Notes |
|---|---|---|---|
| 1 | brainstorming | `bmad-brainstorming` | CIS techniques are inside it; `bmad-cis-*` are the persona/agent variants |
| 1 | research | `bmad-deep-recon` | Types: market, domain, technical, competitive, user-voice, academic-lit. `bmad-technical-research` / `bmad-domain-research` / `bmad-market-research` are deprecated forwards |
| 1 | product brief | `bmad-product-brief` | |
| 2 | create PRD | `bmad-prd` | `bmad-create-prd` / `bmad-edit-prd` deprecated forwards |
| 2 | validate PRD | `bmad-prd` (validate intent) or `bmad-validate-prd` | Run in an isolated subagent per §2.1 of the bootstrap prompt |
| 2 | create UX design | `bmad-ux` | |
| 3 | document-project | `bmad-project-context` | `bmad-document-project` deprecated forward. Produces the AGENTS.md block; `docs/codebase-map.md` is hand-folded from it |
| 3 | create architecture | `bmad-architecture` | `bmad-create-architecture` deprecated forward |
| 3 | create epics and stories | `bmad-create-epics-and-stories` (also `bmad-spec` "break into stories") | |
| 3 | check implementation readiness | `bmad-sprint-planning` (readiness gate) | No standalone readiness skill in bmm 6.11; the gds module's game-dev variant is not installed as a skill |
| 4 | sprint planning / status | `bmad-sprint-planning` | `bmad-sprint-status` deprecated forward |
| 4 | create story / dev story | `bmad-build` | `bmad-create-story`, `bmad-dev-story`, `bmad-quick-dev` are deprecated; `bmad-build` is the official implementation path |
| 4 | code review | `bmad-code-review`, `bmad-review` (multi-lens) | `bmad-review-*` singles are deprecated forwards |
| 4 | correct-course | `bmad-correct-course` | |
| 4 | retrospective | `bmad-retrospective` | Supports `-H/--headless` |
| any | advanced elicitation / critique | `bmad-advanced-elicitation` | Pre-mortem, red team, first principles — use for the §2.1 "three alternatives + pre-mortem" ritual |
| any | idea pressure test | `bmad-forge-idea`, `bmad-prfaq` | |
| any | help | `bmad-help` | |
| TEA | test design / ATDD / automate / CI / NFR / trace / review | `bmad-testarch-*`, `bmad-tea` | Fairness and determinism tests in E1 should be designed through `bmad-testarch-test-design` |
| unattended | loop orchestrator | `bmad-loop` CLI (uv tool), `bmad-loop-resolve`, `bmad-loop-sweep` | Requires tmux/psmux and a `sprint-status.yaml`; not for interactive sessions |

Agent personas available: `bmad-agent-analyst` (Mary), `bmad-agent-pm` (John), `bmad-agent-architect` (Winston), `bmad-agent-dev` (Amelia), `bmad-agent-ux-designer` (Sally), `bmad-agent-builder`; CIS: brainstorming coach (Carson), creative problem solver (Dr. Quinn), design thinking (Maya), innovation strategist (Victor), presentation (Caravaggio), storyteller (Sophia); `bmad-party-mode` for roundtables.

The Game Dev Studio (gds) module is installed under `_bmad/gds/` but **not used**: Shatterfish is an engine/bot project, not a game, and running both tracks would produce duplicate artifacts. Its 33 `gds-*` skills were removed from `.claude/skills/` on 2026-10-24, so they no longer fill every session's skill list; a BMAD reinstall would put them back unless gds is deselected.

!!! warning "gds config collision, worked around"
    `_bmad/scripts/render_skill.py` (used by `bmad-build` and `bmad-build-auto`) refuses any config key that appears more than once in the merged config, and gds repeats bmm's `implementation_artifacts` / `planning_artifacts`. Session 4 added an override in `_bmad/custom/config.toml` that turns gds's copies into empty tables, which makes `bmad-build` render again. The proper fix is to rerun `npx bmad-method install` and deselect gds, then delete the override.

## 3. User-level skills (`~/.claude/skills/`)

| Skill | What it does | Shatterfish use | Overlap |
|---|---|---|---|
| **supersearch** | Maximum-effort research: decomposes topic, dynamic parallel agents, source audit, contradiction hunt, adversarial synthesis, quality gates, expert-grade dossier | **The super-search skill.** Lore intake for E7 (`lore/` claims with provenance) and the deep dives in Session 6 research | Complements `bmad-deep-recon`: run deep-recon as the BMAD artifact producer, call `/supersearch` inside it for the hard questions; never both as standalone artifacts |
| deepsearch | Lighter research pipeline (parallel web agents, synthesis, quality gates); Exa MCP if present, else WebSearch | Quick technical lookups where supersearch is overkill | Same overlap rule as above |
| deepstorm | BMAD-aligned aggressive interrogation: question rounds, forced tradeoffs, option trees → architecture-ready direction | Micro-brainstorms (§2.2) on design decisions | Overlaps `bmad-brainstorming` / `bmad-forge-idea`. Use BMAD for Phase 1 artifacts; deepstorm optional for in-session micro-brainstorms that don't produce a BMAD artifact |
| graphify | Any input → knowledge graph, communities, HTML/JSON/audit | Session 10 codebase mapping of upstream; `docs/codebase-map.md` input | Complements `bmad-project-context` |
| mirror | Answers Claude Code internals questions from local source | Debugging hooks/skills behaviour | none |
| caveman, caveman-commit, caveman-compress, caveman-review | Compressed communication; commit messages; memory-file compression; one-line reviews | Chat style (active by default); `caveman-commit` for commit messages | `caveman-review` overlaps `bmad-code-review`; BMAD wins for story reviews |
| humanize | Strip AI writing patterns | README / docs prose pass | none |
| whatif | xkcd-style physical estimates | none | — |
| allbyte, bug-ticket | Pawtropolis Discord bot tasks | none (other project) | — |
| cloudflare, wrangler, workers-best-practices, durable-objects, agents-sdk, sandbox-sdk, cloudflare-email-service, turnstile-spin | Cloudflare platform | none | — |
| web-perf | Chrome DevTools performance audit | none | — |
| decompile | Binary reverse engineering | none (upstream is source-available) | — |
| updateextrausage | Statusline credit balance | none | — |

Invocation of the super-search skill: `/supersearch <question>` or, in prose, "use supersearch on …". Its outputs go into `_bmad-output/planning-artifacts/research/` when produced for BMAD, or one draft claim file per claim, which `./gradlew :codex:lore --args="intake <folder>"` validates and enters under `lore/` (ADR-0021).

## 4. Bundled / plugin skills and subagents

| Item | Type | Use |
|---|---|---|
| `code-review`, `simplify`, `security-review` | bundled skills | Second-opinion reviews on PRs; `bmad-code-review` remains primary for stories |
| `init`, `update-config`, `keybindings-help`, `fewer-permission-prompts` | bundled | Claude Code housekeeping (Session 4) |
| `loop`, `schedule` | bundled | Nightly rig runs are GitHub Actions, not these; possible local use for long rig runs |
| `run` | bundled | Launch `./gradlew :desktop:debug` / overlay for visual checks (E5) |
| `design`, `frontend-design`, `dataviz`, `artifact-*` | bundled/plugin | `dataviz` for `docs/results/` charts; `design` for overlay panel mockups in the UX spec (mockup only; real UI is Noosa) |
| `claude-api` | bundled | none (no LLM in v1) |
| `rust-analyzer-lsp` plugin | plugin | none (Java project; no Rust per non-negotiable 4) |
| `malware-static-analysis` plugin | plugin (project-scoped elsewhere) | none |
| Subagents: `Explore`, `Plan`, `general-purpose`, `claude-code-guide`, `statusline-setup` | built-in agent types | `Explore` for upstream code sweeps; `general-purpose` with an adversarial prompt for isolated BMAD validation; project subagents `fairness-reviewer` and `upstream-reader` are created in Session 4 |
| `~/.claude/agents/` | — | none exist |

## 5. MCP servers (`claude mcp list`)

| Server | Use |
|---|---|
| chrome-devtools, playwright, lighthouse | none for v1 (no web UI). Playwright could drive the MkDocs site check |
| blender | none |
| claude.ai Google Drive / Gmail / Calendar | none; not to receive project data |
| claude.ai Mermaid Chart | Architecture diagrams if MkDocs mermaid is insufficient |
| claude.ai Spotify / Booking.com / Expedia | none |

## 6. Global instructions

`~/.claude/CLAUDE.md`: graphify trigger only. `C:\Users\Claude-Code\CLAUDE.md`: folder conventions and caveman-mode default (prose only; code, commits, and warnings stay normal). Project `CLAUDE.md` is written in Session 4 and takes precedence for repo rules.

## 7. Project skills and subagents (session 4)

Project skills live in `.claude/skills/` and subagents in `.claude/agents/`; `CLAUDE.md` lists them. Micro-brainstorm (bootstrap prompt, section 2.2) on whether the user's existing skills should be **wrapped or referenced** by the project skills rather than duplicated:

| Option | Verdict |
|---|---|
| 1. Duplicate the useful logic into project skills | Rejected: two copies drift; the user's skills are theirs to evolve |
| 2. Copy the user's skill files into the repository | Rejected: they are personal tooling with no licence statement, and some (Cloudflare, Pawtropolis) are unrelated |
| 3. **Reference by name from project skills, with a stated fallback when the skill is absent** | Chosen: one laptop, one user, and the fallback keeps the repository usable for anyone else |
| 4. Reference with no fallback | Rejected: a contributor without the skill would be stuck |
| 5. Never reference; BMAD only | Rejected: `supersearch` is the designated lore intake and research driver |

Pre-mortem: the user renames or deletes a referenced skill and a project skill silently degrades. Mitigation: each reference names the fallback, and this table is the registry to re-check when the user-level inventory changes.

| Project skill / agent | References | Fallback |
|---|---|---|
| `adr` | `bmad-advanced-elicitation` (pre-mortem, red team); `/deepstorm` optional for forced-tradeoff interrogation | Run the protocol by hand |
| `next-story` | `bmad-build`, `bmad-correct-course`, `/sync-issues`, `fairness-reviewer` | none needed (all in-repo) |
| `rig`, `codex`, `upstream-sync`, `sync-issues`, `handoff` | in-repo only; `handoff` updates the memory note | none needed |
| Lore intake (E7, skill not yet written) | `/supersearch` for research dossiers, `/deepsearch` for quick lookups | Built-in `WebSearch` with the same provenance fields |
| Session 10 codebase map | `bmad-project-context`; `/graphify` optional for the dependency graph | `Explore` subagent sweeps |
| Commit messages | none (`caveman-commit` not used: commits are written normally and in full per the user's caveman rule) | |
| `fairness-reviewer`, `upstream-reader` | in-repo only; both cite `path:line` at the pinned tag | |


## 8. CI on a self-hosted runner

The `build` workflow can run on the owner's machine instead of GitHub's runners. GitHub's free
runners have four cores, so CI splits the build into parallel jobs. Until 2026-11-29 a pull
request build took 42.8 minutes at the median (measured 2026-11-12), because `:rig:check` alone
was one job of 32 to 47 minutes. It is now three shards (ADR-0027) and the pull request's run
took 15.5 minutes, set by the harness job. The owner's machine has 24 threads, and one
`./gradlew build --parallel` there does the same work in one Gradle JVM.

**The rig shards.** `-Pshatterfish.shard=K/N` runs only the rig test classes whose top-level
name hashes to shard K of N; a nested class runs with its outer class, and a new test class
lands in a shard with no list to edit. Without the property `:rig:test` runs everything, which
is what `./gradlew build`, the self-hosted job and the merge queue's local gate do. The proof
that the shards partition the tests is `sh tools/check-rig-shards.sh 3`, which compares
`--test-dry-run` selections (67 classes and 409 tests unsharded; 15, 25 and 27 classes in the
shards); CI runs it in the shortest job and prints the table to the job summary, and each shard
job prints its own class and test counts. Run the script locally behind `gradle-gate.sh` after
any change to the filter, with `GRADLE_ARGS="-Pshatterfish.testForks=1 --max-workers=1"`.

Measured on run 46237937505 (pull request #492, 2026-11-29), wall time per job:

| job | before (run 46224511068, a push to main) | after |
|---|---|---|
| rig | 34.2 minutes | `rig 1/3` 11.8, `rig 2/3` 10.7, `rig 3/3` 7.5 |
| harness | 16.1 | 15.4 |
| api, brain, overlay, upstream + assemble | 2.7 (without the partition check) | 3.9 (with it, 48 s) |
| codex | 2.7 | 1.7 |
| whole pull request | 34.3 (job start to gate) | 15.5 |

The longest rig class is `TunableNoChangeTest` (one test, 573 s in its shard, 1,135 s in the
unsharded run where two forks share four cores with others); it sits in `rig 1/3`, which is
the longest shard, and no shard can finish before it does. `PlaybookEquivalenceTest` (486 s) is
in `rig 2/3`. The fixed cost of a shard (job start to the first test) is about one minute: the
checkout, JDK, Gradle and vanilla steps take 15 to 20 seconds and compiling the rig's test
classes about 30 seconds, mostly from the build cache (read from the job log timestamps, not a separate measurement). That is why three shards and not four: a
fourth would save little, because the longest class is already 573 s of the 12 minutes, and
would repeat the minute. The salt in `shatterfish/rig/build.gradle` was picked from the class
times of run 46224511068 so that the summed times come out near 1,300 seconds each; it is a
tuning number and any value keeps the partition. The next pole is `harness` at 15.4 minutes;
narrowing the test inputs (`harness/build.gradle`, `rig/build.gradle`) is the next story.

- **Switch:** the repository variable `SF_RUNNER`. When it is `self-hosted`, the job
  `build (self-hosted)` runs on a runner labelled `shatterfish` and the four module jobs are
  skipped. Any other value, or no variable, sends everything back to GitHub:
  `gh variable delete SF_RUNNER -R watchthelight/shatterfish`. Do that whenever the machine will
  be off, or jobs wait in the queue for a runner that never comes.
- **Forks never run there.** A pull request from a fork always takes the GitHub path, whatever the
  variable says, and the repository requires approval before any outside contributor's workflow
  runs. The repository is public, so this is what keeps outside code off the machine.
- **The gate is unchanged.** `build + test (ubuntu, JDK 21)` still decides the merge; it passes
  when exactly one of the two paths ran and passed.
- **Runners:** two instances (`<host>-sf1`, `<host>-sf2`) of actions/runner 2.338.1 for Windows
  x64, unpacked in `~/.local/opt/actions-runner-1` and `-2` (zip checked against the release's
  sha256). Each has a `.env` that puts Git's `usr/bin` on `PATH` (the shell scripts need
  `mktemp`) and shares `GRADLE_USER_HOME` with local builds, so the dependency and build caches
  are warm. They run as the owner's user from `run.cmd`, not as a service, so they stop at logout
  or reboot; start them again with
  `Start-Process ~\.local\opt\actions-runner-N\run.cmd -WindowStyle Hidden`.
- **Measured 2026-10-25, and why it is off:** with agents and Rig runs busy on the same machine,
  the self-hosted build took 19.5 minutes (four test forks per module) and 25 minutes (six),
  against about 17.5 on GitHub then. The machine's cores are already in use, so CI there competes
  with the work it is checking; GitHub's runners are extra capacity. The variable is unset and the
  runners are stopped. Turn it on for a stretch when the machine is otherwise idle.
- **Other workflows** (`docs`, `nightly`, `replay`) still run on GitHub.


## 9. Operations (`tools/`)

The scripts that keep the owner's machine and the merge queue running live in `tools/`. They
need Git Bash, `gh`, `jq`, `uv` and PowerShell. Their state (locks, the cap file, logs, measurement
output) goes in the folder named by the environment variable `SF_STATE`, which defaults to
`$TEMP/shatterfish-ops`. Nothing in them depends on a session's scratch folder.

- **`merge-queue.sh <PR>[:<sprint key>] ...`** merges pull requests one at a time. Each waits for
  the PR's checks, takes a merge lock, merges `--no-ff` as `watchthelight` in the worktree
  `.claude/worktrees/merge` (created if missing), waits at `gradle-gate.sh` for room on the
  machine, and runs the local gate: `assemble`,
  `testClasses`, `:api:test :brain:test :overlay:test` and `mkdocs build --strict`. A failing
  test class is retried once alone, for at most three classes. The harness and rig tests are not
  repeated here; they ran in the PR's CI and run again on main. A merge makes **one push**:
  `tools/after-merge.py --phase files` edits sprint-status.yaml before it, the queue commits that
  as "Bookkeeping after #N", and one `git push` carries both commits, so main starts one build.
  After the push, `--phase github --close` waits for GitHub to mark the PR merged (up to five
  minutes) and checks or closes its issues.
  When `sprint-status.yaml` is the only conflicted file of a merge, the queue merges it by key
  with `tools/merge-sprint-status.py` and prints `SPRINT-STATUS-BY-KEY<N>`. Git merges that file
  by line, and the rows of neighbouring stories are neighbouring lines, so the second story of a
  train used to conflict with the bookkeeping of the first and cost a push and a CI round for a
  change to no code. The helper refuses a key that both sides changed and a branch that edited a
  comment line; the merge then stops with `MERGE-CONFLICT<N>` as before. The queue calls it with
  `--git HEAD MERGE_HEAD`, so the helper reads both sides from the repository and works the base
  out itself. A stacked branch (one that merged the branch ahead of it and main) has two merge
  bases with main once the branch ahead is merged; git makes its base by merging the two by line,
  which conflicts in the same rows, so the base it hands out holds conflict markers. The helper
  merges the two bases by key instead and refuses more than two. Its test is
  `python tools/merge-sprint-status.py --self-test`, which also checks that git's own line merge
  cannot do the planted cases and builds a small repository with a stacked train. CI runs it in
  the `api, brain, overlay, upstream + assemble` job (the step "Test the operations tools").
- **`gradle-gate.sh`** blocks until a new Gradle job is welcome: fewer Gradle wrapper JVMs than
  the number in `$SF_STATE/gw.cap` (2 if the file is absent; read on every check, so changing it
  needs no restart), fewer than 16 `java.exe` in all, at least 8 GB of RAM free, and commit charge
  under 72%. One waiter checks at a time, and the lock stays up to 180 seconds after the gate
  opens so the new job shows up in the next check. The gate lists the PIDs of the gradle-wrapper
  JVMs alive when it opens and polls every 10 seconds; from 30 seconds on it lets go once no
  wrapper born after the admit is alive, so a four-second test run no longer costs 180 seconds
  of lock (11 such runs held it about 33 minutes on 2026-11-29, #507). A long job stays visible
  and holds the lock to 180 seconds as before. A probe that prints nothing is no answer and
  never releases early. A caller that starts its job more than 30 seconds after the gate
  opened is released early; the next waiter still checks all four limits. `SF_GATE_HOLD_MIN`,
  `SF_GATE_HOLD_MAX` and `SF_GATE_HOLD_POLL` (30, 180 and 10 seconds) set the times, and
  `SF_GATE_STATE_CMD` and `SF_GATE_WRAPPERS_CMD` replace the two machine probes (the four
  numbers; `ok` and the wrapper PIDs) for the test. The waiter that holds the lock touches it on every
  check. A lock that nobody has touched for five minutes belongs to a waiter that died, and the
  next waiter takes it. `SF_GATE_LOCK_POLL` (seconds, 15 by default) sets how often a waiter
  tries for the lock; the merge queue uses 1, so a merge goes ahead of measurements and tests.
  The gate only waits and runs nothing: write `sh tools/gradle-gate.sh && ./gradlew ...`. A
  command passed to it is refused with exit 2 before the lock is taken, because a gate that
  accepted it would open, exit 0 and start no job, and the caller would wait on an empty log.
  `sh tools/test-gradle-gate.sh` checks that refusal and the refresh in about a minute, with its
  own state folder; run it after any change to the gate. CI runs it in the same step as the
  sprint-status test. The Linux runner has no PowerShell, so the gate's machine check prints
  nothing there and the gate never opens; the first two checks give it a cap of 0 for the same
  effect on Windows. The early-release checks replace both probes through the two variables
  above and run with short times (2, 10 and 1 seconds), about a minute more. What CI checks is
  therefore the refusal, the lock refresh and the hold, not the real limits or PowerShell probes.
- **`throttle.ps1`** keeps every `java.exe` at Idle priority on all logical cores, so the desktop
  stays usable while the rig runs.
- **`watchdog.ps1`** stops every `java.exe` and logs to `$SF_STATE/watchdog.log` when there are
  more than 32 of them, commit charge is over 85%, or C: has under 8 GB free. It then waits two
  minutes. Run both PowerShell scripts hidden and in the background; they end with the logon.
- **`measure.sh <label> [--baseline <git-ref|folder>]`** is the PR measurement: `:rig:direction`
  on the `standard` set, `--class ALL --first 40 --jobs 4`, at salts 1000 and 3000, each slice
  behind the gate, then `tools/pool-direction.py` pools the two slices into
  `$SF_STATE/measure/<label>/pooled.md`. It passes `--out` as a Windows-form path (`cygpath -m`),
  because an MSYS `/c/...` path makes Java write under `C:\c\`. It refuses the `goo`, `holdout`
  and `tengu` sets. Means and medians are not pooled; read them in each slice's `direction.md`.
- **`pool-direction.py <folder> [<folder> ...]`** is the pooling itself. It sums every row of
  the form `n/m | n/m` and the Runs row per class, and builds the pooled block from the classes
  instead of copying a slice's own. Past depth 5 it carries two more things. The
  `deaths by depth 1..N` row is summed depth by depth, per class and pooled. The table files a
  death under the deepest floor its Run reached, not the floor it died on (#503), so the columns
  from depth N down add up to the Runs that died after reaching depth N. The `reach depth 4` and
  `reach depth 6` rows, which a slice prints only in its own pooled block, are summed into the
  pooled block; there is no such figure per class. A folder that lacks a row the others have is
  refused by name, because the sum would be short. `python tools/pool-direction.py --self-test`
  checks all of this on planted tables, and CI runs it in the step "Test the operations tools".

Machine limits, and why each threshold has its number, are in the comments at the top of each script.

Registers that two stories used to edit on one line (counts, name lists, nav entries) are built
when the site is built or computed by a test, so the merge queue has no line to reconcile between
two pull requests. `docs/hooks/built_registers.py` fills the heuristics counts, the Rules index
Rows column and the list of Results pages; `docs/README.md`, "Built registers", has the table of
what is a mirror and what is a guard. The hook is registered in `mkdocs.yml` and held by
`BuiltRegistersTest`.

## 10. Run JVM flags

Every Run the rig plays is its own JVM (AD-6). A Run lasts about half a minute, and a JVM with no
flags spends most of that compiling on every core and commits about 0.7 GB, so a parallel table
competes with itself for CPU and memory. Every child that plays a Run (`Runner`, `Direction`
and with it `Tune`, `PracticeRuns`) is started with the flags named once in `Runner.runJvmFlags()`:

```
-XX:+UseSerialGC -Xms32m -XX:TieredStopAtLevel=1
```

The serial collector and a 32 MB initial heap stop the JVM from sizing itself for a long-lived
server; `TieredStopAtLevel=1` keeps the first compiler tier (C1) and drops the second, whose
compile threads are where most of the CPU went. There is no `-Xmx`: a cap adds a way for a Run to
fail, and the serial collector grows the heap only as a Run needs it. The Gradle tasks that only
start children (`run`, `direction`, `practice`, `tune`) take `-XX:+UseSerialGC -Xms32m` themselves,
so the parent stops committing memory it never touches. Test tasks are unchanged. A child that runs
git or another tool gets no flags.

The flags do not change play. `RunJvmFlagsTest` plays one short Run of a smoke tuple through the
child entry point with and without the flags and compares the chains, which cover every record of
a Run but the clock and the machine; it also checks that the direction and practice commands carry
the flags. The measurements below hash the whole Run log with the header, `chain`, `prev` and
`think_ms` set aside, and every variant of a Run gave the same hash.

Measured on 2026-11-28 on the 24-core development host, one Run per row, with another measurement
running on the host. Variant B is the serial collector alone, C adds `TieredStopAtLevel=1`, D adds
`CICompilerCount=2` instead. Variants B, C and D were measured with `-Xmx1g`; the shipped flags
leave it out, which a cap that the Runs never reached cannot have changed.

First Run (ROGUE, seed 435840324419, salt 1003, 2120 log lines):

| Flags | wall s | CPU s | peak private MB |
|---|---|---|---|
| none (before) | 33.7 | 86.7 | 771 |
| `-XX:+UseSerialGC -Xms32m -Xmx1g` | 32.4 | 84.1 | 261 |
| the same plus `-XX:TieredStopAtLevel=1` | 36.8 | 37.2 | 116 |
| the same plus `-XX:CICompilerCount=2` | 32.4 | 62.1 | 186 |

Four more Runs (A none, C `TieredStopAtLevel=1`, D `CICompilerCount=2`):

| Class | Variant | wall s | CPU s | peak private MB | log lines |
|---|---|---|---|---|---|
| WARRIOR | A | 22.9 | 58.1 | 770 | 1995 |
| WARRIOR | C | 27.5 | 27.1 | 113 | 1995 |
| WARRIOR | D | 24.1 | 46.1 | 175 | 1995 |
| MAGE | A | 23.9 | 66.3 | 772 | 1648 |
| MAGE | C | 25.1 | 26.4 | 113 | 1648 |
| MAGE | D | 22.5 | 45.3 | 176 | 1648 |
| HUNTRESS | A | 23.8 | 69.7 | 783 | 2063 |
| HUNTRESS | C | 25.2 | 26.3 | 116 | 2063 |
| HUNTRESS | D | 22.9 | 45.8 | 171 | 2063 |
| DUELIST | A | 27.6 | 68.3 | 772 | 1675 |
| DUELIST | C | 31.2 | 32.1 | 113 | 1675 |
| DUELIST | D | 28.5 | 53.5 | 177 | 1675 |

C used less than half the CPU of A on every Run and took 5 to 20 percent longer on the wall clock
(the first Run, 9 percent). C was chosen because, by the rule set before the second table was
read, its CPU seconds were below A's on every Run and its wall time never more than 30 percent
above A's. The tables cannot show: five Runs on one host, taken while another measurement was
running; one Brain; whether the extra wall time matters when 4 Runs share the CPU (with every core
busy the saved CPU should win, but that was not measured); or a Run that lives much longer than
half a minute, where the second compiler tier may pay for itself.

To repeat the comparison, play one Run through `RunOne` by hand (the command in
`RunJvmFlagsTest.child` is a complete one), once per flag set, each in its own empty folder. Time
it, read its CPU seconds and peak private bytes from the process (`TotalProcessorTime` and
`PrivateMemorySize64`, sampled while it runs), and compare the logs with the header, `chain`,
`prev` and `think_ms` set aside: they must be equal before any number means anything.
