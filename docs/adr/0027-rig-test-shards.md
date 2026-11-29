---
status: accepted
date: 2026-11-29
deciders: watchthelight (product owner), Claude (engineer)
---

# ADR-0027: The rig tests run in three CI shards chosen by a hash of the class name

Amends [ADR-0002](0002-ci-shape.md): the `build` gate and its meaning are unchanged, and the module jobs under it change shape. Issue #487.

## Context and problem statement

A pull request's CI took about 43 minutes of wall time, and the merge train waits on it for every pull request. The long pole is the `rig` entry of the `test` matrix in `.github/workflows/build.yml`, which runs `:rig:check` alone in 32 to 47 minutes; `harness` takes 12 to 16 and the others under 3. The rig has 67 top-level test classes and 409 tests, and the JUnit results of main's run 46224511068 show 3,903 seconds of test time summed over classes, with four classes holding 3,139 seconds of it: `TunableNoChangeTest` (1,135 s, one test), `PlaybookEquivalenceTest` (897 s, one test), `RunnerRegistrationTest` (681 s) and `StarvationRegressionTest` (426 s, one test). The question is how to run the rig tests in several jobs at once without a hand-kept list of which class goes where.

Non-negotiables touched: #5 (everything measured and reproducible: no test may silently stop running), #7 (docs carry knowledge; no register to keep).

## Decision drivers

- A new test class must land in a shard without anyone editing a list.
- Every class runs in exactly one shard, a nested class runs with its outer class, and CI must show that on every run.
- `./gradlew build`, `:rig:check`, the self-hosted job and the merge queue's local gate behave as before.
- Each shard pays checkout, JDK, vanilla fetch and compile again, so more shards are not free.
- One engineer; nothing that needs babysitting.

## Considered options

1. **A list of class names per shard.** Rejected: it is the register this project is trying to get rid of, and a class missing from the list silently never runs.
2. **Gradle's own test distribution (Develocity).** Rejected: a paid service and an outside dependency for a public, free-runner project (ADR-0002 drivers).
3. **Split by Java package or by class-name prefix.** Rejected: all rig tests share one package, and a prefix split follows naming habits, not time.
4. **Split by a hash of the top-level class name, `-Pshatterfish.shard=K/N`, with a measured salt.** Chosen. Deterministic, no list, and a nested class (`Outer$Inner`) hashes as `Outer`. The salt is one number tuned once against the measured class times so that the three shards come out even; any salt gives a valid partition, only a less even one.
5. **Greedy bin packing by committed per-class times.** Rejected: the better balance comes from a committed table of class times, which is a register by another name and goes stale at every change.
6. **Run the slow classes in a job of their own and the rest in another.** Rejected: that is option 1 for the slow classes.
7. **Cut the test time instead (narrow inputs, move doc-reading tests, split the 19-minute test).** Not an alternative but the next story; it makes the shards faster and does not replace them.

## Decision outcome

Option 4, with three shards. The `test` matrix has `rig 1/3`, `rig 2/3` and `rig 3/3`, each running `:rig:check -Pshatterfish.shard=K/3`. The property is read in `shatterfish/rig/build.gradle` and filters the `test` task by class file; it is an input of the task, so a build-cache hit for the unsharded task never stands in for a shard. Without the property nothing changes.

The partition is proved, not assumed. `tools/check-rig-shards.sh 3` runs Gradle's `--test-dry-run` unsharded and for each shard, compares the sets of top-level test classes, fails on a class in two shards, in none, or in a shard only, and prints the class and test counts. CI runs it in the shortest job and appends the table to the job summary; each shard job appends its own class and test counts (`tools/summarise-test-results.sh`).

Three, because the floor is the longest class. `TunableNoChangeTest` alone takes 1,135 s, so no shard finishes before about 19 minutes plus its fixed cost, and a fourth shard would pay that cost again for no gain. The measured table is in [tooling](../tooling.md), section 8.

### Consequences

- Good: the rig's 32 to 47 minutes becomes about a third of the test time plus the fixed cost, bounded below by the longest class.
- Good: a new test class needs no edit, and the dry-run proof fails the build if a change ever breaks the partition.
- Bad: three jobs repeat checkout, JDK, vanilla fetch and compile, so GitHub minutes (free for this public repository) go up, and a flaky test is one of more jobs.
- Bad: the matrix entries `rig 1/3` to `rig 3/3` and the `3` in the partition step must agree; the partition step cannot see the matrix, so a reviewer checks the two numbers that `build.yml` places side by side.
- Neutral: the gate job `build + test (ubuntu, JDK 21)` and `tools/merge-queue.sh` read check states only, not names, so they need no change.

## Pre-mortem

*If this is wrong in six months, why?*

- The class times shift and one shard grows long again. Mitigation: the salt is a retuning knob, the job summary shows each shard's summed test time, and the longest single class is named in the tooling page; the real fix is the follow-up story on the long tests.
- Someone adds a test that depends on running with, or after, another class. Mitigation: the Test task already runs classes in forked JVMs in no promised order, so such a test is already broken.
- A shard count change edits the matrix and not the partition step, or the reverse. Mitigation: a comment in `build.yml` beside both says so, and a matrix with a gap would show as a class count in the shard summaries that does not add up to the partition table.
- The dry run stops selecting tests the way a real run does in a later Gradle. Mitigation: each shard job's own summary counts classes and tests from the real results, so a difference between the two shows in the job summaries.
