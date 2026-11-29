# Story 10.55, wear and upgrade the armour worth keeping

Story 10.55 (#478), epic E10. A negative result: two armour levers were built and measured, one is harmful, the other
is harmless and almost never fires, and nothing of the play code is merged. The code is on branch
`story/10-55-wear-and-upgrade-the-armour`, unmerged. No `fairness` review was needed because no brain code ships.

## Why

The death audit of depths 6 to 8 ([what loses on depths 6 to 8](../ideas/2026-11-12-what-loses-on-depths-6-to-8.md))
found 138 of 145 Runs past Goo arrive on depth 6 in cloth and 79 die with a heavier piece unworn. It guessed at a
hidden-level skip in `TestItem.java:585`.

## Diagnosis (arrival snapshots of the audit's 240 Runs; 145 reach depth 6)

71 of the 145 hold a heavier armour (a higher tier than the worn one) unworn at depth 6. By the Equip Policy's own
arithmetic on the pack and strength shown at arrival:

| Cause | Runs |
|---|---:|
| Outvalued by the worn cloth, the scrolls of upgrade already read into it (plain leather) | 27 |
| Strength two or more short (mail 14, scale 16, plate 18 against 11 or 12) | 23 |
| A glyph in the name ("leather armor of thorns"), which `Equip.gear` could not rate | 21 |

`TestItem.java:585` is not the cause: `armour_pick` is `WORN` in every shipped Playbook, so `heaviest` never runs. A
curse risk alone left no spare unworn. The first row is a timing effect: the heavier piece is first seen on depth 2 to 5
(12, 19, 14 and 26 of the 71), by when one or two scrolls are in the cloth, and story 10.47 prices the scrolls to come
only while the worn armour shows level 0. The diagnosis reads arrival snapshots, which carry no true level or curse, so
it is an estimate of the Policy's view, not of the game's.

A glyph name on an armour whose curse is hidden is never a curse glyph (`Armor.java:578`), and an armour is cursed only
by carrying one (`Armor.java:670-675`), so a human reads "of thorns" as safe.

## The two levers

- `equip.horizon` (2 scrolls, on floors up to `equip.horizon_floors` 5): when the worn armour has had scrolls, weigh it
  and a spare with the scrolls still to come added to both, instead of the worn one as it stands.
- `equip.good_glyph` (1): a spare whose name shows a glyph while its curse is hidden is rated as the plain piece it
  names, with no curse risk.

The first test of each failed on main (a leather spare at strength 11 over cloth +1; a "leather armor of thorns" spare)
and passed with the lever; the controls with the lever off restored the old choice.

## Measurement

Direction check, standard set, all classes, 40 per class, salts 1000 and 3000 (480 Runs a side), baseline `0b6c9c8d4`.
Never the goo, holdout or tengu sets.

### Both levers (c55)

| | base | current | delta |
|---|---:|---:|---:|
| reach depth 5 | 315/480 | 301/480 | -14 |
| Goo kills | 272/480 | 261/480 | -11 |
| heaps taken / seen | 32561/36871 | 32440/36811 | -121 |

By class, reach depth 5: Warrior 67 to 67, Mage 48 to 47, Rogue 51 to 48, Huntress 52 to 49, Duelist 56 to 50, Cleric 41
to 40; Goo kills Warrior 60 to 63, Mage 43 to 39, Rogue 40 to 38, Huntress 43 to 41, Duelist 49 to 45, Cleric 37 to
35. No class reached 8 of 80 worse, but the pooled columns are worse on both keep-rule measures, so it is not kept.

Paired by Run (same set entry, class and salt), the 83 Runs that wore more armour than their baseline Run ended
deeper in 30, equal in 22 and shallower in 31 (mean deepest depth -0.19); the other 397 Runs are identical to the
baseline Run. So the horizon changes few Runs and moves them both ways; no Run log was read for the cause of the pooled loss on
depths 1 to 5, so why the swaps cost Runs is not established. One reading the data allows: scrolls already read into
the cloth are given up, and the swap is priced on an expected two further scrolls that do not always come.

### Glyph lever alone (c55b)

The only ablation, by the coordinator's limit: no other variants or thresholds were tried on these seeds.

| | base | current | delta |
|---|---:|---:|---:|
| reach depth 5 | 315/480 | 316/480 | +1 |
| Goo kills | 272/480 | 273/480 | +1 |
| heaps taken / seen | 32561/36871 | 32645/36995 | +84 |

By class, Goo kills: Warrior 60 to 60, Mage 43 to 45, Rogue 40 to 40, Huntress 43 to 43, Duelist 49 to 49, Cleric 37
to 36. Harmless on depths 1 to 5, +1 of 480 is noise.

### Where the story aims: depths 6 to 9 (glyph-only logs)

The rule fired when the chosen Decision of a Run was a `wear:` of an armour whose name shows a glyph. Cells are
baseline/current; the deepest depth is the `depth` of each Run's ending record.

| class | Runs | rule fired | reach d6 | reach d7 | reach d8 | reach d9 | better/equal/worse |
|---|---:|---:|---:|---:|---:|---:|---:|
| WARRIOR | 80 | 2 | 55/55 | 28/28 | 6/6 | 0/0 | 0/79/1 |
| MAGE | 80 | 4 | 40/42 | 26/28 | 6/9 | 0/1 | 3/76/1 |
| ROGUE | 80 | 1 | 38/38 | 21/21 | 5/5 | 0/0 | 0/80/0 |
| HUNTRESS | 80 | 0 | 43/43 | 30/30 | 6/6 | 0/0 | 0/80/0 |
| DUELIST | 80 | 0 | 48/48 | 25/25 | 4/4 | 0/0 | 0/80/0 |
| CLERIC | 80 | 1 | 37/36 | 16/16 | 4/4 | 0/0 | 0/79/1 |
| pooled | 480 | 8 | 261/262 | 146/148 | 31/34 | 0/1 | 3/474/3 |

### The gate for a confirmation run

Set on 2026-11-29 after the first table (written into the story with its reason): the rule fires in at least 10% of
current Runs (48 of 480) and reach depth 7 is up by at least 10 of 480 or better minus worse pairs is at least +10. It
fired in 8 of 480 (1.7%), reach depth 7 is up by 2, and the pairs are 3 better and 3 worse. Not met, so no confirmation
run was spent (salts 7000 and 9000 stay unused) and nothing ships.

## What was not kept, and why

- Both levers: worse on reach depth 5 and Goo kills at 480 Runs.
- The glyph lever: harmless, but a rule that fires in under 2% of Runs cannot move a column. Why it fires so rarely
  against the 21 glyph-named spares the arrival snapshots showed was not traced.
- Allocation of upgrade scrolls to a hidden-level spare, and a reader for a held scroll of remove curse: not built.

## What the tables cannot show

- No debug record was taken, so the armour worn on arrival at depth 6 and the Runs that ended in cursed armour, which
  the brief asked for, are not reported. The step above counts depths reached, not armour.
- Deaths by depth 6 to 9 are the reach table above read the other way.
- Two slices of 480 Runs measure a few Runs in 480 poorly; a lever with a real effect of two or three Runs would not
  show, and the one measured with the horizon on might have helped on a different slice.
- The ablation separates only the glyph lever; the horizon alone was not run.

## Folders

`C:/Users/Claude-Code/scratch/sf-ops/measure/c55` (both levers), `.../c55b` (glyph alone); each holds `1000/`, `3000/`
(with `baseline/` and `current/`), logs and `pooled.md`.
