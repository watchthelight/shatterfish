---
title: 'Story 10.50: Spend the first-tier talent points'
type: 'feature'
created: '2026-11-09'
status: 'review'
baseline_commit: '54fc50eaf'
review_loop_iteration: 0
context: []
---

## Intent

**Problem:** a hero earns a first-tier talent point at each of levels 2 to 6, five in all, and no Policy spends them.
Only the fallback ever takes one, at random, when nothing else has a Choice. The points are a resource every class
holds and almost never uses, and the day's lesson (stories 10.27 to 10.30) is that a kit resource no Policy uses pays
more than rule tuning. Since the Warrior-only try of 2026-10-26 (`docs/ideas/2026-10-26-spend-the-talent-points.md`,
slices of 40 and 80 Runs, not kept) every class has a kit Policy that a talent feeds: the seal's shield, the staff, the
cloak, the bow, the weapon ability, the tome.

**Approach:** a new Policy, `talents`, ranked just under `answer-prompt`, that spends a first-tier point the moment
the talents pane offers one, in a fixed order per class. Spending a point takes no game time
(`Hero.java:377-388` neither spends nor ends a turn), so there is nothing to weigh it against and it is done even in
a fight. The rule is `talents-first-tier` in `docs/brain-rules.md`; the game rule is a new row in `docs/rules/ui.md`.
Measured on the two ALL-40 standard slices (salt bases 1000 and 3000, `--jobs 4`, 240 Runs a slice) against the
merge-base, with the epic's keep rule: pooled over both slices not worse in reach depth 5 and Goo kills, no class 8 or
more worse.

## The orders

Each is the five points in the order they go, from what each talent does at `v4.0.2` and what the Brain already plays.
The citations are in the Javadoc of `Talents`.

| class | points 1 to 5 | why |
|---|---|---|
| Warrior | Iron Will, Iron Will, Provoked Anger, Provoked Anger, Hearty Meal | the seal's shield is up in every fight; the anger blow follows each time it breaks |
| Mage | Backup Barrier, Backup Barrier, Lingering Magic, Lingering Magic, Empowering Meal | the zap Policy empties the staff in most fights, which is when the barrier comes |
| Rogue | Cached Rations, Protective Shadows, Protective Shadows, Sucker Punch, Sucker Punch | the rations are placed when depths 2 and 4 are made, so that point goes first; the shadows pay while the cloak is on (story 10.27) |
| Huntress | Nature's Bounty, Followup Strike, Followup Strike, Nature's Aid, Nature's Aid | the berries come over depths 2 to 5, so that point goes first; the strike follows the bow (story 10.28) |
| Duelist | Aggressive Barrier, Aggressive Barrier, Patient Strike, Patient Strike, Strengthening Meal | a shield on a weapon ability at half health (story 10.29) |
| Cleric | Searing Light, Searing Light, Satiated Spells, Satiated Spells, Holy Intuition | the blow after Guiding Light, which the zap Policy casts (story 10.30) |

## Scope fences

- The `goo`, `holdout` and `tengu` sets are not played.
- Only the first tier is spent. A second-tier point can add a spell to the Cleric's tome, and with a second spell the
  zap Policy and the executor refuse the tome's cast (`Zap.onlyGuidingLight`); no second-tier order has been measured.
- The Cleric never takes Shield of Light, for the same reason.
- The fallback no longer draws a talent (fairness review): its random pick could give the Cleric Shield of Light or a
  second-tier spell and stop the tome. A point the `talents` Policy leaves stays unspent.
- No Policy is changed to play a talent it does not already play (no eating at low health for Hearty Meal, no resting
  for Patient Strike). A talent pays only as far as the Brain's present play triggers it.

## Alternatives weighed (before building)

1. Leave the fallback to spend them at random. Rejected: it spends one only when no other Policy has a Choice, and it
   can give the Cleric Shield of Light, which silently stops the tome.
2. Score each talent against the Observation each time (a value function). Rejected: there is no measure to fit one
   to, and a fixed order is one table that a later story can tune by class.
3. Spend only out of a fight. Rejected: the point costs no time, and a level gained in a fight is when Iron Will or a
   barrier is wanted.
4. A fixed order per class, spent at once. Chosen.
5. Put the orders in the Playbook as tunables. Rejected for now: SPSA tunes numbers, not orderings; the lists are
   named constants with their citations.

## Pre-mortem

- A talent changes what the executor accepts (the Cleric's second spell). Mitigation: the order leaves it out and a
  test holds it (`the_cleric_keeps_its_cast`).
- The pane's titles differ from the names in the order, so nothing is spent. Mitigation: a test per class on the
  titles the Observer draws, and the real-Run check counts `talents` Decisions in the strategy logs.
- The Policy loops, taking the top rank every turn without the points changing. Mitigation: it enters only when the
  offered Actions hold `Talent(name)`, which `ValidActions` drops when the tier has no point or the talent is full.
- The gain is inside the noise, as on 2026-10-26. Accepted: the keep rule asks for "not worse"; the page says so.

## Tests

- `TalentsPolicyTest` (brain): fails on main (5 of its tests fail without the registration in `Brain.policies()`).
- `TalentsPolicyTest` also holds the two guards of `Talents.enters` on their own: a Talent Action offered beside a Prompt, and a second-tier talent that carries a first-tier name.
- `TalentOrdersTest` (harness): every name in an order is a first-tier `Talent.title()` of exactly one class, none holds more than two points, and Shield of Light is in no order.
- `TalentActionTimeTest` (harness): across a Talent Action, in every class, the clock and the hero's pending action are as they were and one point moved.
- `PolicyArbitrationTest`, `ShatterfishRunTest`: the Policy list.
- `CoachLineTest`: the sentence for `talents/talent`.

## Outcome

Kept. Two ALL-40 slices (salts 1000 and 3000, 480 Runs a side), baseline `0b6c9c8d4`: reach depth 5 315 to 351 of 480, reach depth 6 261 to 295, Goo kills 272 to 301, reach depth 10 0 on both sides. The worst class is the Warrior, -3 of 80 on reach depth 5 and -2 on Goo kills, inside the keep rule's 8. The Cleric (+16, +13), the Mage (+14, +8) and the Rogue (+8, +6) gain most. 467 of the 480 current Runs hold a talents Decision, 2011 points in all, none refused, none past two in a talent. Page: `docs/results/2026-11-28-10-50-spend-the-talent-points.md`.

The fairness review found no information-parity violation. Its findings 1, 2, 3, 5 and 6 are fixed in this pull request (a harness test that holds the orders to the game's titles, a harness test that a Talent Action takes no game time, the two guard tests, per-talent rows with citations in `docs/rules/ui.md`, and the corrected citations on the death-audit page). Finding 4 (the executor does not clear `Statistics.qualifiedForRandomVictoryBadge` as the pane's button does) is issue #486. Hook 11 does not double-record the executor's spend: `Hooks.heroInput` is set only in HUMAN mode, where the Brain's executor does not run. Autoexplore stops at a talents Decision (`Autoexplore.java:46`, `:109`); that costs one hand-back per point in the Overlay and cannot stall a Run.
