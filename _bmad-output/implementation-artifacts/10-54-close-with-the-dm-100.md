---
title: 'Story 10.54: Close with the DM-100 or break line of sight'
type: 'feature'
created: '2026-11-12'
status: 'review'
baseline_commit: '0b6c9c8d4'
review_loop_iteration: 0
context: []
---

## Intent

**Problem:** the death audit of depths 6 to 8 (`docs/ideas/2026-11-12-what-loses-on-depths-6-to-8.md`, on branch
`docs/death-audit-depths-6-8`) ranks this lever second. Of 145 Runs past Goo the DM-100 kills 37, 29 of them on depth 7
where it first spawns, and only 12 of 35 final fights against it contain any attack. The fight Policy retreats from an
unfavourable fight by the step that most increases the distance, and against a shooter that stays on its bolt line.

**Approach:** read the mechanics first (`docs/rules/combat.md`, the DM-100 row, from `DM100.java`, `Mob.java`,
`Char.java`). The bolt has no range cap, rolls its hit with doubled accuracy, skips the armour roll, and the DM-100 stops
walking once it has a line, so a walk away along the line is shot on every step and ends nothing. In the fight Policy,
against an unfavourable fight whose awake, mobile enemies are all shooters of this kind (a bestiary tag, `attack: bolt`
on the ground at normal speed, `Bestiary.boltShooter`, not a name): strike back when adjacent; otherwise take the step
to a cell out of every line when that is fewer steps than closing (at most `Fight.COVER_STEPS`), else the step that
closes. The line is judged from the Observation only (known tiles and characters shown; a cell never shown does not cut
a line).

## Alternatives weighed (before building)

1. Always close on a shooter, even when healthy: the favourable path already approaches; rejected as no change.
2. Always break line of sight: a corner far off costs as many bolts as closing; rejected. Compare the steps instead.
3. A separate `cover` Policy above the missile Policy, as story 10.9 built and dropped: it changed one Run in 240. This
   story edits the retreat in the fight Policy instead, which is the pointer the audit gave, and covers the case the
   10.9 rule left open (a hero walking away on the line).
4. A name check for the DM-100: rejected, the bestiary tags give the property and also reach the gnoll shaman and the
   dwarf warlock, which shoot the same way.
5. Two awake shooters at once, one adjacent: the rule applies (all awake enemies are shooters) and the hero strikes back.

## Pre-mortem

- Closing from far with little health could cost more bolts than the old retreat did; the cover step and `COVER_STEPS`
  bound it, and the measure decides.
- A line judged clear that the game's line blocks only costs a step; a line judged cut that the game's line does not
  cut would cost bolts, so cover needs both ways of drawing the line cut.
- Story 10.52 (doorway hold) also edits `Fight.java`: this change is one call in `ranked` and one new method, apart from
  its block.

## Tests

`BoltShooterTest`: closes in the open (fails on main, which retreats), strikes back when adjacent (fails on main), steps
out of the line (fails on main), the shooter is known by tag, and controls: a brute is still retreated from, a favourable
fight is still approached, a sleeping DM-100 and a DM-100 with a wall between are left alone, the stairs are still taken.

## Outcome

Measured on two ALL-40 slices (480 Runs a side) against main at 5b2e41df4: reach depth 5 361 to 361, Goo kills 305 to 305, no class worse, DM-100 deaths 91 to 58, mean depth of death 5.781 to 5.802. The rule fires in 114 Runs (115 `close`, 190 `cover` reasons). The spared Runs mostly die to Guard and Skeleton instead. Flaw found in the strategy logs: a cover step can be undone by another Policy (4 Runs show 3 or more cycles, 4 at the most). Page: docs/results/2026-11-29-10-54-close-with-the-dm-100.md. Kept on the keep rule; no sequential test run.
