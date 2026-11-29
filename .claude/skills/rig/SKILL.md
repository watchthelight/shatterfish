---
name: rig
description: Run the Shatterfish rig on a seed set for one brain or an A/B pair, summarize depth, turns, cause of death and the SPRT verdict, and optionally publish docs/results/<date>-<sha>.md. Use when the user says "run the rig", "rig N seeds", "compare brains", "publish rig numbers", or invokes /rig.
---

# rig

Nothing about the brain is believed until the rig says so. This skill runs it and writes the
numbers where the project expects them.

## Contract with the `rig` module (E3 implements this; this skill is the spec)

```sh
./gradlew :rig:run --args="--brain <name> [--against <name>] --seeds <set-name> [--parallel P] [--registration <id>] --out <dir>"
```

- `--brain` / `--against`: registered brain names (`random`, `baseline`, ...). With `--against`,
  the rig runs an SPRT comparison; without one, a single-brain measurement.
- `--seeds`: a named seed set from `seeds/<name>.json` (committed, written only by
  `./gradlew :rig:seeds`): `smoke` (25, direction checks), `standard` (development comparisons),
  `goo` (the E4 gate, registered use only), `tengu` (the E10 gate: 600, 100 per class, registered use only), `bosses`, and `holdout` (refused during development).
- `--registration`: the committed Registration id; without it nothing the invocation produces may
  be published. Also `--verify <folder>`, `--replay <log>`, `--finished`, `--cap`, `--deadline`.
- `--parallel`: how many single-Run processes run at once (one process per Run; never threads inside one game).
- `--out`: directory receiving `runs.jsonl` (one record per run: seed, brain, depth, turns,
  cause of death, Observation hash chain), `summary.json`, and `sprt.json` when comparing.
- `gallery.md`: written beside each side's summary when an invocation completes -- the Runs grouped
  by ending and depth (deaths first, then Runs the game did not end), with seeds and links to the
  logs. `./gradlew :rig:gallery --args="<folder> [--snapshots N]"` rewrites it for any Rig folder
  and, with `--snapshots`, writes each Run's last N waits into `snapshots/`. The log records the
  ending and depth, not what killed the hero, so the gallery cannot say "killed by a rat".
- Oracle mode cannot be enabled through this command. If any flag or config would enable it,
  the rig must refuse, and so must this skill.

## Direction check (the PR table)

For a Brain PR, the numbers come from the checked-in direction tool, not from ad-hoc scripts:

```sh
./gradlew :rig:direction --args="--set standard --class WARRIOR --first 40 --salt-base 1000 --baseline origin/main"
# every class at once (a column per class and a pooled one; killers by depth under the table):
./gradlew :rig:direction --args="--set standard --class ALL --first 20 --salt-base 1000"
```

It plays the subset with the current Brain, plays the baseline (a git ref is built in a worktree; a
folder is only read) under the same salts, and prints the table: reach of depth 5, Goo kills, median
turns, deepest mean and max, deaths by depth, searches and search waits per floor, oscillation Steps,
heaps taken of seen and heaps taking over 100 waits. `--set` is `standard`, `smoke` or `bosses`; `goo`
(registered use only) and `holdout` (never for development) are refused. The tuning set is the flags
shown, not a file. Mind the machine's Gradle limit: a git-ref baseline builds a second Gradle job.
Details are in `docs/methodology.md`, "The direction check".

## Tune runner

`./gradlew :rig:tune --args="--set standard --class ALL --first 20 --salt-base 5000 --iterations 10 --jobs 4 [--params a,b,c] [--resume <dir>]"` runs SPSA over the registry of tunable numbers (ADR-0026) on paired seeds and writes a trajectory and a candidate Playbook into a folder; it never edits a committed Playbook. It refuses `goo`, `holdout` and `tengu`, and any salt outside 5000-6999 (1000 is the lever PRs' slice, 3000 the confirmation, 7000 and up the tiebreaks). Start with a subset of `--params`. Details are in `docs/methodology.md`, "The tune runner".

## Steps

1. **Is the rig built?** If `shatterfish/rig/src/main/java/org/shatterfish/rig/` contains no
   `Runner.java` (the `:rig:run` entry point; `Direction.java` is `:rig:direction`), report that the rig is E3 work
   (https://github.com/watchthelight/shatterfish/milestone/4) and stop.
2. **Resolve the request.** Default: `--brain <current brain> --against <last published baseline> --seeds smoke`
   for a quick look; `--seeds standard` for numbers that will be published. Ask nothing; state
   the choice.
3. **Run** from a clean, built tree (`./gradlew build` first). Record the Shatterfish commit SHA
   and the upstream tag (`docs/UPSTREAM.md`).
4. **Summarize** in a short table: brains, seed set and size, depth reached (median, p90, max),
   turns, top three causes of death, and for comparisons the SPRT result (accept / reject /
   undecided, LLR, bounds). Include the `--out` path.
5. **Publish** when asked or when the run used a standard seed set: write
   `docs/results/<YYYY-MM-DD>-<short sha>.md` in the format described in
   `docs/results/index.md`, attach the `runs.jsonl` path, and add the file to the current branch
   so it lands in the same PR as the brain change. The page is the whole change to the docs: do
   not add it to the nav in `mkdocs.yml` and do not add a row to `docs/results/index.md`, because
   the site build lists every dated page the index's table does not link, from the folder
   (`docs/hooks/built_registers.py`, issue #489). Never publish an oracle run.

## Rules

- Same (tag, seed, action list) must reproduce the same run; if two runs of one seed differ,
  that is a determinism bug and outranks whatever was being measured. Report it first.
- Do not compare brains built from different upstream tags.
- From E3 onward, no brain change merges without a results file in the PR.
