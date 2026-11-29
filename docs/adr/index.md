# Architecture decision records

One file per decision, MADR format, numbered, immutable once accepted (a later ADR supersedes
it). [ADR-0001](0001-record-architecture-decisions.md) explains the practice. The `adr` project
skill drafts new ones; add the new file to this list and to `mkdocs.yml`.

| ADR | Title | Status | Date |
|---|---|---|---|
| [0001](0001-record-architecture-decisions.md) | Record architecture decisions | accepted | 2026-09-03 |
| [0002](0002-ci-shape.md) | CI shape: PR gate, nightly rig, results PR | accepted | 2026-09-03 |
| [0003](0003-module-layout.md) | Module layout, Java level, brain boundary | accepted | 2026-09-03 |
| [0004](0004-documentation-system.md) | Documentation system | accepted | 2026-09-03 |
| [0005](0005-observation-schema-and-hashing.md) | Observation schema and hashing | accepted | 2026-09-04 |
| [0006](0006-observer-visibility-rules.md) | How the Observer handles each visibility rule | accepted | 2026-09-04 |
| [0007](0007-rng-seeding-strategy.md) | RNG seeding strategy and the other sources of nondeterminism | accepted | 2026-09-04 |
| [0008](0008-hook-guarding-and-tracking.md) | How hooks are guarded and tracked | accepted | 2026-09-04 |
| [0009](0009-snapshot-restore-and-redetermination.md) | Snapshot, restore, and redetermination | accepted | 2026-09-04 |
| [0010](0010-tactical-search-deferral-criteria.md) | Abstract tactical model versus engine rollouts, deferred to E6 with criteria | accepted | 2026-09-04 |
| [0011](0011-run-log-format.md) | Run-log format | accepted | 2026-09-04 |
| [0012](0012-rig-statistics.md) | The Rig's statistics: the Per-pair GSPRT | accepted | 2026-09-04 |
| [0013](0013-overlay-threading-model.md) | Threading model for the Overlay and the drivers | accepted | 2026-09-04 |
| [0014](0014-action-schema-and-executor-contract.md) | The Action type and the ActionExecutor contract | accepted | 2026-09-04 |
| [0015](0015-headless-scene-and-input-wait-detection.md) | The headless scene, the main loop, and Input-wait detection | accepted | 2026-09-04 |
| [0016](0016-hook-ledger-corrected-by-story-1-1.md) | The hook ledger, corrected by story 1.1 (supersedes ADR-0008's table) | accepted | 2026-09-04 |
| [0017](0017-codex-generation-and-citations.md) | Codex generation and citations: one task with no Run, api records as canonical text, citations read from the pinned source | accepted | 2026-09-16 |
| [0018](0018-seed-sets.md) | Seed sets are derived, committed and versioned, and `holdout` is guarded at the door | accepted | 2026-09-21 |
| [0019](0019-workflow-skills-ab-test.md) | The Matt Pocock skills were tested against the current method and are not adopted | accepted | 2026-10-25 |
| [0020](0020-memory-sections.md) | Split the Brain's Memory into versioned sections, one per Policy | proposed | 2026-10-25 |
| [0021](0021-lore-claim-format.md) | Lore claims are one file each under `lore/<topic>/`, checked and entered by Codex tooling | accepted | 2026-10-26 |
| [0022](0022-variant-classifier.md) | The variant classifier reads the vocabulary diff for items and mobs and classifies mechanics by source and declaration | accepted | 2026-10-26 |
| [0023](0023-playbooks-as-data.md) | The Playbook is a typed, versioned data file beside the weights, pinned by the configuration hash | accepted | 2026-10-26 |
| [0024](0024-boss-practice-runs.md) | A practice Run starts on the boss floor with a profile kit, is stamped in its header, and is never ranked | accepted | 2026-10-28 |
| [0025](0025-classloader-isolated-rollout-world.md) | A rollout world in its own class loader, built only from a scrubbed start | proposed | 2026-10-28 |
| [0026](0026-tunable-registry-and-spsa.md) | The Brain's numbers are tuned by SPSA through a registry; the rules stay code | accepted | 2026-10-28 |
| [0027](0027-rig-test-shards.md) | The rig tests run in three CI shards chosen by a hash of the class name | accepted | 2026-11-29 |

## Decisions still to make

Each gets a micro-brainstorm (bootstrap prompt, section 2.2) and an ADR when its epic comes:

- The tactical search design itself (E6, per the criteria of ADR-0010)
- GSPRT bounds, burn-in and the e-process comparison (E3 calibration story, per ADR-0012)
- Classloader isolation versus process per Run (E1 spike report)
