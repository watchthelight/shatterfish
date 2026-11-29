---
title: 'Story 10.53: The Brain buys food, a healing potion and better armour at the depth 6 shop'
type: 'feature'
created: '2026-11-12'
status: 'review'
baseline_commit: '0b6c9c8d4'
review_loop_iteration: 0
context: []
---

## Intent

**Problem:** the death audit of depths 6 to 8 (`docs/ideas/2026-11-12-what-loses-on-depths-6-to-8.md`) ranks this lever
first. Of 145 Runs past Goo, 47 arrive on depth 6 hungry or starving with no food and 29 of them die there, while 131
hold at least 400 gold. The Brain never buys: the prompt rule leaves every trade window (`Answers.java`), nothing walks
to a for-sale heap, and the fallback Policy draws Steps onto stock and talks with the shopkeeper at random, which the
audit found looping twice.

**Approach:** a new `shop` Policy after pick-up. On a calm screen it walks to a for-sale heap whose price is not over the
gold held and buys it, in this order: food while the turns of food carried are under `shop.food_below`; a potion of
healing shown by name while fewer than `shop.healing_held` are held; armour the equip Policy would wear over the worn
suit at the hero's strength (`shop.armour`). The prompt rule presses the trade window's buy button only for a window
that Step or Buy opened for a heap the Policy wants, and leaves every other. No other Policy is offered a Step onto
stock or a talk with the shopkeeper. Brain only: for-sale heaps, their prices and the gold already reach the Brain
(`Observer.java:299-312`, `HeroSection.gold`, `ValidActions` offers `Action.Buy` on a for-sale cell), so the Observer is
unchanged.

## Alternatives weighed (before building)

1. Press every buy button the window offers: spends gold on swords and scrolls the Brain cannot value. Rejected.
2. Let the explore or pick-up Policy treat stock as an item: pick-up skips non-HEAP heaps on purpose, and its walk
   would need the shop rules inside a Policy built for loose items. Rejected.
3. A separate Policy with one shared predicate for "wanted", used by the walk and by the window answer, so a window the
   Brain left (shunned opener) drops the heap from the wants and nothing ping-pongs. Chosen.
4. Buy through `Action.Buy` only, never by Step: the buy click is offered only when the hero already stands on the heap,
   and standing there needs the Step. Rejected.

## Pre-mortem

- A loop at the shopkeeper: the Step onto stock opens the window, the answer leaves it, the Step repeats. Closed by the
  shunned `Buy` opener and by the shared predicate; a test steps, leaves and shows the heap is no longer wanted.
- Gold spent on the wrong thing: only three wants, a named potion only, armour only when it beats the worn suit by the
  equip Policy's own margin.
- The change does not fire (no depth 6 shop reached, or no gold): counted in the Run logs, and a change that does not
  fire is not kept.
- A leak: nothing reads state the screen does not show; the price is the heap's printed price.

## Outcome

Measured on 480 Runs (standard set, ALL classes, 40 per class, salts 1000 and 3000, baseline `0b6c9c8d4`); the page is
[docs/results/2026-11-29-10-53-the-brain-shops.md](../../docs/results/2026-11-29-10-53-the-brain-shops.md).

- Reach depth 5 315 to 315, Goo kills 272 to 272, no class worse: the keep rule holds. The change fires: 235 Runs bought, 678 purchases
  (468 small food rations, 122 potions of healing, 88 leather armour). Deaths on depth 6 fall from 115 to 73; Runs ending on depths 7 to 10
  rise from 146 to 187 (depth 7 115 to 146, 8 31 to 38, 9 0 to 2, 10 0 to 1).
- Observer unchanged. The first buy test fails on the brain of main (`expected: <shop> but was: <explore>`), as ADR-0019 asks.
- Not shown: no Run wins on either side, and the defaults of the three `shop.*` tunables are untuned first values.
- Marker note: the sprint-status key is `10-53-the-brain-shops`; the branch is `story/10-53-buy-food-at-the-shop`.
