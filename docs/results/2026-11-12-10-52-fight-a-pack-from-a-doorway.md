# Story 10.52: fight a pack from a doorway

Issue #470. Rule: `doorway-hold` in `docs/brain-rules.md`. Audit: `docs/ideas/2026-11-09-what-still-loses-before-goo.md`, rank 1.

## What was measured

Two `:rig:direction` slices, `--set standard --class ALL --first 40`, salts 1000 and 3000, 240 Runs a side per slice (40 per class), 480 pooled. Baseline `54fc50eaf` (main before the rule), current `713c42887`. Both sides were played on the same host code, so the change shows only through the Fight Policy. The Runs were recorded with `--debug-record`.

## The change

When the hero is unfavourable against a pack of at least 2 awake enemies within 8 cells, the Fight Policy walks to the nearest cell with 2 or fewer open neighbours that it reaches before the pack (at most 5 steps, 2 when a fast enemy outpaces it), then holds there and attacks whatever steps beside it. Stairs stay first. Favourable fights keep the old `chokepoint` rule.

## Pooled over 480 Runs

| | baseline | current | delta |
|---|---|---|---|
| reach depth 5 | 290/480 | 293/480 | +3 |
| reach depth 6 | 236/480 | 237/480 | +1 |
| Goo kills | 243/480 | 244/480 | +1 |
| deaths by depth 1..8 | 18/34/70/68/54/99/105/32 | 16/32/69/67/56/105/97/35 | |

The slices alone: salt 1000 reach d5 150 to 150, Goo 129 to 128; salt 3000 reach d5 140 to 143, Goo 114 to 116.

## Per class, pooled over 80 Runs

| class | reach d5 | Goo kills |
|---|---|---|
| Warrior | 61 to 60 (-1) | 53 to 53 (0) |
| Mage | 48 to 50 (+2) | 44 to 45 (+1) |
| Rogue | 35 to 36 (+1) | 20 to 20 (0) |
| Huntress | 52 to 52 (0) | 43 to 41 (-2) |
| Duelist | 53 to 54 (+1) | 47 to 49 (+2) |
| Cleric | 41 to 41 (0) | 36 to 36 (0) |

The worst class is -2 of 80 on Goo kills (Huntress), inside the keep rule's 8.

## Verdict

Kept on the keep rule: pooled reach depth 5 and Goo kills are not worse, and no class is 8 or more worse of 80. The size is small. +3 of 480 on reach depth 5 is within noise; the table cannot tell this rule from no change. It is kept because it does what it should in the Runs and costs nothing measurable, not because the rig proves a gain. Deaths move from depth 7 (105 to 97) to depth 6 (99 to 105) and 8 (32 to 35); the table does not say why.

## The rule fires

In the current Run logs 149 of the 480 Runs hold at least one doorway Decision. The reason strings appear on 188, 100, 71, 48 and 35 log lines for `doorway 1` to `doorway 5` and on 42 for `hold: doorway` (a raw text count over both slices, which includes lines that merely list the reason among alternatives).

## Real-Run check

246 doorway episodes (a walk, a hold, or both in a row) in the 480 current Run logs. None steps A, B, A between two cells, and none holds more than 3 waits. What follows an episode: attack 116, retreat 31, cornered 14, frontier 13, hold 9, item 9, shoot 8, zap 6. So about half end in the fight the rule was built for, and 14 end cornered anyway, which the rule cannot prevent when the hero has no doorway within 5 steps.

## What the table cannot show

- It cannot show Runs where the pack was beaten at the doorway but the hero died later for another reason.
- The unseen-fog rule counts an unknown neighbour as open, so a doorway next to unseen floor is not taken. That is the safe side for information parity, and it also means some real corridors are missed.
- A sleeping enemy that was seen and then left the view is counted as awake, so the hero may walk to a doorway for a pack that is not coming.
