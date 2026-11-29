---
title: 'Story 10.55: Wear and upgrade the armour worth keeping'
type: 'feature'
created: '2026-11-12'
status: 'not-kept'
baseline_commit: '0b6c9c8d4'
review_loop_iteration: 0
context: []
---

## Intent

**Problem:** the death audit of depths 6 to 8 (`docs/ideas/2026-11-12-what-loses-on-depths-6-to-8.md`, lever 3) found 138
of 145 Runs past Goo arrive on depth 6 in cloth and 79 die with a heavier piece unworn. It guessed at a hidden-level
skip in `TestItem.heaviest`. Why does found armour stay in the pack, and which piece do the scrolls of upgrade go into?

**Approach:** read the Equip and item-testing Policies against the finished Run logs of the audit's slice (240 Runs,
`arrivals.tsv` per Run), count why each heavier armour stayed unworn, change the smallest thing the counts point at, and
measure it on the two ALL-40 slices (salt bases 1000 and 3000) against the merge-base `0b6c9c8d4`.

## Diagnosis

Of the 145 Runs that arrive on depth 6, 71 hold a heavier armour (tier above the worn one) unworn. The cause of each, by
the Equip Policy's own arithmetic (`Equip.gain`, `Equip.armourAbsorbed`) on the pack and strength shown at arrival:

| Cause | Runs |
|---|---:|
| Outvalued by the worn cloth: the scrolls were already in it (plain leather, 27 Runs) | 27 |
| Strength two or more short (mail 14, scale 16, plate 18 against 11 or 12) | 23 |
| A glyph in the name ("leather armor of thorns"), so `Equip.gear` takes it for something it cannot rate | 21 |
| Would be swapped by the rule as written | 0 |

- The skip in `TestItem.heaviest` is not the cause. `armour_pick` is `WORN` in every shipped Playbook, so `heaviest` never runs.
- Curse risk is not the cause either. No spare was left unworn by the 0.353 curse weight alone; none is above the swap
  margin and unworn.
- Timing is the cause behind the first row. The worn armour's mean level is 0.5 on depth 2, 1.1 on depth 4 and 1.6 on
  depth 5, and the heavier piece is first seen on arrival at depth 2 in 12 of the 71, depth 3 in 19, depth 4 in 14 and
  depth 5 in 26. By then one or two scrolls are in the cloth. Story 10.47 prices the scrolls to come only while the worn
  armour shows level 0; at +1 the rule weighs it as it stands and the spare at level 0, which never wins.
- A glyph name on an armour whose curse is hidden is a good glyph: `Armor.java:578` shows a glyph name before the curse
  is known only when it is not a curse glyph, and `Armor.java:670-675` makes an armour cursed only by putting a curse
  glyph on it. So such a spare cannot be cursed, and a human reads that off the name.

## Alternatives weighed (before building)

1. Hold the scrolls of upgrade until a heavier piece appears: measured in 10.41 (hold until depth 4) and much worse.
2. Allocate the scroll to a hidden-level spare and keep a ledger of scrolls read onto it. Needs a Memory field keyed by
   name, ambiguous with two pieces of one name, and the swap still needs the rule below. Rejected: the swap before the
   scroll puts the piece in the worn slot, where the existing allocation already sends the scrolls.
3. Weigh the worn armour that has had scrolls, against a spare, with the scrolls still to come added to both; wear a
   glyph-named spare like a plain one. Chosen.
4. Read a held scroll of remove curse to unstick a cursed piece (19 deaths hold one): needs a new item-picker Policy and a
   cursed-and-worn state that the data does not show to be common. Left out.

## Pre-mortem

- The horizon swaps cloth for leather that then has no scrolls to come: `equip.horizon_floors` cuts it off after depth 5,
  and `equip.horizon` at 0 is today's play.
- Ping-pong between the new leather (level hidden) and the spare cloth: both sides are weighed by the same arithmetic after
  the swap as before it, pinned by `EquipPolicyTest.horizon_does_not_ping_pong`.
- A glyph name that is a curse glyph: only an unworn piece whose curse state is hidden is accepted, where the game never
  shows a curse glyph.
- One slice pair cannot show a small effect; the page says what the table cannot show.

## Outcome

Not kept. Nothing of the play code merges; the code stays on this branch, unmerged. Full numbers and the reasoning are
on `docs/results/2026-11-29-10-55-wear-and-upgrade-the-armour.md` (docs-only branch).

Two measurements on the standard set, all classes, 40 per class, salts 1000 and 3000, baseline 0b6c9c8d4 (480 Runs a side):

| Variant | reach depth 5 | Goo kills | Worst class (of 80) |
|---|---:|---:|---|
| Both levers (`equip.horizon` 2 for floors up to 5, `equip.good_glyph` 1) | 315 to 301 | 272 to 261 | Duelist reach d5 56 to 50 |
| Glyph lever alone (c55b) | 315 to 316 | 272 to 273 | Cleric Goo 37 to 36 |

The first fails the keep rule. The glyph-only ablation (the only one run, per the coordinator's limit) is harmless on
depths 1 to 5.

### Step 1 table (glyph-only, c55b, current against baseline)

The rule fired when the chosen Decision of a Run was a `wear:` of an armour whose name shows a glyph.

| class | Runs | rule fired | reach d6 | reach d7 | reach d8 | reach d9 | better/equal/worse by deepest depth |
|---|---:|---:|---:|---:|---:|---:|---:|
| WARRIOR | 80 | 2 | 55/55 | 28/28 | 6/6 | 0/0 | 0/79/1 |
| MAGE | 80 | 4 | 40/42 | 26/28 | 6/9 | 0/1 | 3/76/1 |
| ROGUE | 80 | 1 | 38/38 | 21/21 | 5/5 | 0/0 | 0/80/0 |
| HUNTRESS | 80 | 0 | 43/43 | 30/30 | 6/6 | 0/0 | 0/80/0 |
| DUELIST | 80 | 0 | 48/48 | 25/25 | 4/4 | 0/0 | 0/80/0 |
| CLERIC | 80 | 1 | 37/36 | 16/16 | 4/4 | 0/0 | 0/79/1 |
| pooled | 480 | 8 | 261/262 | 146/148 | 31/34 | 0/1 | 3/474/3 |

(cells are baseline/current; the deepest depth is the `depth` of each Run's ending record.)

### Gate for spending a confirmation run (set 2026-11-29, after the first table, by the coordinator)

The rule fires in at least 10% of current Runs (48 of 480) AND (reach depth 7 is up by at least 10 of 480, OR better
pairs minus worse pairs is at least +10). Reason: a lever that fires in fewer Runs cannot move a pooled column, and +10
is about one and a half standard deviations of the pair difference at the Brain's tie rate; it is a bar for spending a
95-minute confirmation, not for keeping. Set after the first table, so it is written here with its reason (E7 lesson).

Result: fired in 8 of 480 (1.7%), reach depth 7 up by 2, pairs +3 and -3 (difference 0). Gate not met: no
confirmation run, no code PR.
