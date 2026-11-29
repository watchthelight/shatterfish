---
title: 'Story 10.55: Wear and upgrade the armour worth keeping'
type: 'feature'
created: '2026-11-12'
status: 'in-review'
baseline_commit: '0b6c9c8d4'
review_loop_iteration: 0
context: []
---

## Intent

**Problem:** the death audit of depths 6 to 8 (`docs/ideas/2026-11-12-what-loses-on-depths-6-to-8.md`, lever 3) found 138
of 145 Runs past Goo arrive on depth 6 in cloth and 79 die with a heavier piece unworn. It guessed at a hidden-level
skip in `TestItem.java:585`. Why does found armour stay in the pack, and which piece do the scrolls of upgrade go into?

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

- `TestItem.java:585` is not the cause. `armour_pick` is `WORN` in every shipped Playbook, so `heaviest` never runs.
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

To be written after the measurement.
