# Story 10.53: the Brain shops at depth 6

Issue #475. The death audit ([what loses on depths 6 to 8](../ideas/2026-11-12-what-loses-on-depths-6-to-8.md)) found that of 145 Runs past Goo,
47 reach depth 6 hungry or starving with no food, 29 of them die there, and 131 hold at least 400 gold. The Brain never bought anything. This
story adds a `shop` Policy: when calm on a floor with a shop, it walks to a for-sale heap it wants and buys it. It wants food first (fewer than
`shop.food_below` food energy carried, default 600), then a healing potion shown by name (fewer than `shop.healing_held`, default 1 held), then
body armour the equip Policy would wear over the worn suit (`shop.armour`, default 1). Nothing is sold. The Observer is unchanged: for-sale
heaps, their printed prices and the hero's gold already reach the Brain (the heap view in `Observer`).

## How it was measured

`tools/measure.sh c53 --baseline 0b6c9c8d4`: `:rig:direction --set standard --class ALL --first 40 --jobs 4`, salts 1000 and 3000, 240 Runs per
slice, 480 pooled. The baseline is the merge-base `0b6c9c8d4`, so every difference is this change. The measured code is the branch at `2b29f0a10` (story commits up to `506089363` plus main at `a3dd6320f`), before #483 was on main; the
diff between `0b6c9c8d4` and `a3dd6320f` under `brain`, `api`, `harness`, `core` and `SPD-classes` is empty, so the Runs are the same as on that main.

The fairness review asked whether the shop Policy's pool skips the bounce withholding in `Brain.decide`. It does not matter for play: after
`Memory.BOUNCES` bounces `Beliefs.fold` blocks the cell of the Step back for `Memory.BOUNCE_WAITS` waits (the bounce block in `Beliefs.fold`), and the shop walk plans
around blocked cells like every other walk. `BuyPolicyTest.the_bounce_filter_reaches_the_shop_policy` holds that. It is not a failing-first test: it
passes on the branch with and without the edit that was tried and removed, so that edit changed nothing and the measurement above stands.

## Pooled, 480 Runs

| | base | current | delta |
|---|---|---|---|
| reach depth 5 | 315/480 | 315/480 | +0 |
| reach depth 10 | 0/480 | 1/480 | +1 |
| reach depth 15 | 0/480 | 0/480 | +0 |
| Goo kills | 272/480 | 272/480 | +0 |
| Tengu kills | 0/480 | 0/480 | +0 |
| heaps taken / seen | 32561/36871 | 33560/38134 | +999 |

Per class (80 Runs each), reach depth 5 and Goo kills are identical on both sides: WARRIOR 67 and 60, MAGE 48 and 43, ROGUE 51 and 40, HUNTRESS
52 and 43, DUELIST 56 and 49, CLERIC 41 and 37. No class is worse on any row. The only differences are one ROGUE Run reaching depth 10 and more
heaps taken (WARRIOR +187, MAGE +133, ROGUE +172, HUNTRESS +188, DUELIST +107, CLERIC +212). Reach depth 5 and Goo kills cannot move by
construction: the shop is on depth 6, past Goo.

## Where the Runs end

Depth of the last floor, counted from the Run logs' ending files, 480 Runs each side:

| ending depth | 5 | 6 | 7 | 8 | 9 | 10 |
|---|---|---|---|---|---|---|
| baseline | 54 | 115 | 115 | 31 | 0 | 0 |
| current | 55 | 73 | 146 | 38 | 2 | 1 |

Deaths on depth 6 fall from 115 to 73 and the Runs carry on to depths 7 to 10 (+31 on 7, +7 on 8, +2 on 9, +1 on 10). Depths 1 to 4 are
identical on both sides (13, 30, 73, 49), as expected for a change that does not act before depth 6.

## What it bought

Counted from the `current` Run logs: a buy is an applied `AnswerPrompt` whose reason is `buy: <name> <price>`.

- 235 of the 480 Runs bought something. 260 Runs reached depth 6 or deeper; 245 bought nothing, which includes the 220 that never reached the shop floor and some that arrived without the gold for a wanted heap.
- 678 purchases: 468 small food rations (100 gold each), 122 potions of healing (300), 88 leather armour.
- Purchases per Run among those 235: 1 purchase in 2 Runs, 2 in 70, 3 in 121, 4 in 37, 5 in 5.
- The walk to the heap is a median of 14 `buy:` Steps over a Run (the longest 149, over several purchases). The longest unbroken run of `shop`
  Decisions is 49.

Reading the strategy logs for loops: the walks are short (median 14 Steps) and every one of the 235 Runs that started a shop walk ends in a purchase. Three of the 235 Runs have
an A, B, A, B pattern in the shop Steps; in the one looked at the distance to the heap went 36, 37, 36 because another Policy took three turns
in between (a fight on the way), after which the walk resumed and finished.

## Keep rule

The two guard columns did not move: reach depth 5 is 315 of 480 on both sides and Goo kills are 272 of 480 on both sides, in every class. That is
by construction (the shop is on depth 6, past Goo), so they guard against harm and cannot show the gain. The gain is in the ending-depth table
above: depth 6 fewer by 42 (115 to 73), depth 7 more by 31 (115 to 146), depth 8 more by 7 (31 to 38), 678 purchases in 235 Runs.

Pooled over 480 Runs: reach depth 5 is not worse (315 and 315), Goo kills are not worse (272 and 272), no class is 8 or more worse of 80 (none is
worse at all). The change fires (235 Runs, 678 purchases) and moves deaths from depth 6 to depths 7 to 10. Kept.

## What the table cannot show

- No Run wins on either side, so the win rate does not move; the gain shows only as depth. Reach depth 10 is 1 of 480.
- The deaths-by-depth table is the depth of the last floor, not the cause of death; it does not say that food was the reason a Run lived.
- One baseline and one candidate on two salts. The `shop.*` defaults are the first values tried and are not tuned; the SPSA tuner
  (`:rig:tune`) can move `shop.food_below`, `shop.healing_held` and `shop.armour` later.

## Test that fails on main

ADR-0019: `BuyPolicyTest.a_ration_it_can_afford_is_walked_to_and_bought` fails against the brain of `a3dd6320f` (the test file compiles there
because it only uses `Brain`): the hero with a ration in sight and gold in the pack searches instead, `expected: <shop> but was: <explore>`.
