# Story 10.51: the hero drinks its waterskin

Before this story the Brain never drank from the waterskin. The new `drink` Policy (issue #469) drinks it in a fight when hurt, on a calm screen
when hurt, and `Descend` drinks once before taking the stairs when the gain is worth it. A drink takes the drops needed to reach full health, each
drop heals 5% of maximum health, and it costs one turn (`docs/rules/pickup.md`, citing `Waterskin.java:74-78, :87-134` and `Dewdrop.java:83-84`).
The rule is `drink-waterskin` in `docs/brain-rules.md`; its three thresholds are in the tunable registry (`drink.min_gain_per_mille` 150,
`drink.fight_below_per_mille` 400, `drink.calm_below_per_mille` 600). The harness, `Observer` and the executor are unchanged: DRINK is already an
offered item action, and the volume comes from the item's displayed status.

A first measure found a fault: on a calm hungry screen with food the Policy drank before the Brain ate (`StarvationRegressionTest`). The Policy now
stands aside whenever the eat Policy would act, `DrinkPolicyTest` has a case that fails without that guard, and the numbers below are the
measure after the fix, against the current `main` as baseline.

## Method

Two ALL-40 slices of the `standard` set (40 Runs per class, 240 Runs per slice), salt bases 1000 and 3000, `--jobs 4`, current build (the branch
with the eat-first guard) against a baseline built from `0b6c9c8d4` (main after the 10.49 and 10.50 merges). Denominators are 240 per slice and 480
pooled in every row below. No goo, holdout or tengu seed was used. The baseline column plays the baseline's brain on the current host code.
Slice 3000 was played after merging main at `a3dd6320f`, which changes only the rig's JVM flags and a docs page (the play code is identical between
`b66afd8e4` and `d2b3366ed`); slice 1000 was played before that merge.

## Pooled over both slices (480 Runs)

| | baseline 0b6c9c8d4 | with drink | delta |
|---|---|---|---|
| reach depth 5 | 315 | 318 | +3 |
| reach depth 6 | 261 | 267 | +6 |
| reach depth 8 | 37 | 53 | +16 |
| Goo kills | 272 | 272 | 0 |

Slice 1000 alone: reach depth 5 165 to 162, Goo kills 140 to 139. Slice 3000 alone: reach depth 5 150 to 156, Goo kills 132 to 133. Reach depth 6
and 8 are the Runs that died at that depth or deeper (every Run dies in these sets; reach depth 5 computed this way matches the table).

Deaths by depth 1 to 9, pooled: baseline 10/26/66/63/54/96/128/37/0, with drink 10/24/64/64/51/78/136/50/3. Depth 6 deaths fall from 96 to 78 and
more Runs get to depths 7 and 8.

## Per class, both slices added (80 Runs each)

| class | reach d5 | Goo kills |
|---|---|---|
| WARRIOR | 67 to 69 (+2) | 60 to 62 (+2) |
| MAGE | 48 to 48 (0) | 43 to 42 (-1) |
| ROGUE | 51 to 49 (-2) | 40 to 37 (-3) |
| HUNTRESS | 52 to 54 (+2) | 43 to 47 (+4) |
| DUELIST | 56 to 52 (-4) | 49 to 43 (-6) |
| CLERIC | 41 to 46 (+5) | 37 to 41 (+4) |

The worst class is the Duelist, 6 worse in Goo kills pooled (2 worse in slice 1000, 4 worse in slice 3000) and 4 worse in reach depth 5. No class
is 8 or more worse, pooled or in either slice.

## How often the rule fired

942 waterskin drinks over the 480 current Runs, 1.96 a Run, in 417 of 480 Runs and at most 7 in one Run. By reason: calm 588, fight 217, before
descending 137 (slice 1000: 305, 107, 60; slice 3000: 283, 110, 77). The baseline Runs drank none from the skin. No Run drinks every turn.
Every `drink hp/ht +gain` reason carries a gain of at least 15% of maximum health (the floor), so none is taken at full health.

## Verdict

The keep rule holds, narrowly: pooled reach depth 5 is not worse (+3) and Goo kills are not worse (272 to 272), and no class is 8 or more worse.
The effect is small and within the noise of a 480-Run pool; the page claims "not worse", not a gain. The first measure, against an older baseline
and before the eat-first guard, read +10 reach depth 5 and +13 Goo kills; against today's main with the guard the gain shrinks to +3 and 0, so the
rule's value over the other changes since (the pack, ranged and gear stories) is smaller than that first table suggested. The one visible effect is
at depth: 16 more Runs reach depth 8 (37 to 53) and depth 6 deaths fall by 18. The Duelist is the class to watch. No sequential test was run.
