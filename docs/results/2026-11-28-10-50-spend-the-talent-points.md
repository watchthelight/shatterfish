# Story 10.50: spend the first-tier talent points

Issue #468. Rule: `talents-first-tier` in `docs/brain-rules.md`. Audit: `docs/ideas/2026-11-09-what-still-loses-before-goo.md`.

## What was measured

Two `:rig:direction` slices, `--set standard --class ALL --first 40`, salts 1000 and 3000, 240 Runs a side per slice (40 per class), 480 pooled. Baseline `0b6c9c8d4` (main before the Policy), current `5db94a9d4` for salt 1000 and `0893d390a` for salt 3000.

The salt 1000 table was written from the complete Run logs after the watchdog stopped the process at the end of the slice. The salt 3000 slice was played after merging main at `a3dd6320f` into the branch; that merge changes only the Rig's JVM flags and a docs page, and `git diff --stat 5db94a9d4 0893d390a -- shatterfish/brain shatterfish/api shatterfish/harness core SPD-classes` is empty, so both slices play the same Brain, harness and game code.

## The change

A new Policy, `talents`, ranked just under `answer-prompt`. When the screen offers a `Talent` Action for a first-tier talent, it takes it, in a fixed order per class (five points each, a talent at most two). A point costs no game time (`Hero.java:377-388`, `Talent.java:497-582`), so there is nothing to weigh it against, and it is taken at once, in a fight or not. Before it, only the random fallback ever spent a point. The orders, with the line that backs each choice, are in the talent rows of `docs/rules/ui.md`.

## Pooled over 480 Runs

| | baseline | current | delta |
|---|---|---|---|
| reach depth 5 | 315/480 | 351/480 | +36 |
| reach depth 6 | 261/480 | 295/480 | +34 |
| reach depth 10 | 0/480 | 0/480 | 0 |
| Goo kills | 272/480 | 301/480 | +29 |
| deaths by depth 1..9 | 10/26/66/63/54/96/128/37/0 | 10/26/55/38/55/92/130/63/10 | |

Reach depth 10 is 0 on both sides: no Run in either set gets past depth 9, which is the question of the Tengu stories and not of this one. The current deaths row adds to 479, not 480: one Run of the salt 3000 slice is not in the table's deaths count, and I did not trace it. Reach depth 6 is read from the Runs' deepest depth, not from the deaths row.

The slices alone: salt 1000 reach depth 5 165 to 178, Goo kills 140 to 156; salt 3000 reach depth 5 150 to 173, Goo kills 132 to 145. Both slices move the same way.

## Per class, pooled over 80 Runs

| class | reach d5 | Goo kills |
|---|---|---|
| Warrior | 67 to 64 (-3) | 60 to 58 (-2) |
| Mage | 48 to 62 (+14) | 43 to 51 (+8) |
| Rogue | 51 to 59 (+8) | 40 to 46 (+6) |
| Huntress | 52 to 53 (+1) | 43 to 48 (+5) |
| Duelist | 56 to 56 (0) | 49 to 48 (-1) |
| Cleric | 41 to 57 (+16) | 37 to 50 (+13) |

The worst class is -3 of 80 on reach depth 5 (Warrior) and -2 on Goo kills (Warrior), inside the keep rule's 8. Every denominator is 480 pooled and 80 per class.

## Verdict

Kept on the keep rule: pooled reach depth 5 and Goo kills are not worse (they are higher), and no class is 8 or more worse of 80 on either. Unlike the doorway rule's +3 of 480, +36 of 480 on reach depth 5 and +29 on Goo kills is well outside the noise of one 480-Run table, and both slices show it alone. The Cleric, the Mage and the Rogue gain most. The Warrior and the Duelist do not gain, and the Warrior's -3 is inside the noise of 80 Runs; the table cannot say whether Iron Will and Provoked Anger first is the best order for them.

## The rule fires

In the current Run logs, 467 of the 480 Runs hold at least one talents Decision (1020 points spent in the salt 1000 Runs and 991 in the salt 3000 Runs, 2011 in all), and 343 of the 480 spend all five. The 13 Runs with none are early deaths; I did not read their logs one by one. No Decision was refused (every `Talent` Action was applied), and in no Run does a talent take more than its two points.

## Real-Run check

- No talents Decision repeats without a point being spent: each was applied, and no Run holds more than two points in one talent.
- Every Run that reached depth 7 or deeper spent all five points, so no Run is waiting with a point unspent after the levels that earn them.
- The Cleric's orders leave out Shield of Light. In the 56 Cleric Runs that took Holy Intuition, the Run logs hold no spell-cast Action at all, so the check that Holy Intuition leaves the Guiding Light cast intact rests on the code (`docs/rules/ui.md`, Cleric row) and not on a cast seen in a log.
- The Overlay's autoexplore stops at a talents Decision, because `talents` is not on its list (the `POLICIES` set and the `Action.Talent` refusal in `Autoexplore.java`); a person then hands the Run back and the Brain spends the point. It cannot stall a Run: it happens once per point, at most five times a Run, and not at all in the Rig.

## What the table cannot show

- It cannot say which part of the order matters. Spending points at all and spending them in this order are one change here.
- It cannot show whether a different order wins more. The orders come from reading what each talent does, not from a search.
- A Run's gain from a point may come through the Policy that uses the talent (the Mage's wand play, the Cleric's cast) and not from the point itself.
- The executor's `Talent` Action does not clear `Statistics.qualifiedForRandomVictoryBadge` as the pane's button does (issue #486); this cannot move a Rig number.

## The smoke test's seed

With the talents Policy in play, the Warrior that `SewersRunSmokeTest` played (seed 2713922911738, salt 1014) died on the fourth floor and no longer reached Goo. As that test's own comment asks, the seed was chosen again from the same `standard` set: seed 2189715124036 under salt 1016 (a Warrior that killed Goo in the salt 1000 slice). The first seed tried passed.
