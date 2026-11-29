---
title: 'Story 10.52: Fight a pack from a doorway'
type: 'feature'
created: '2026-11-09'
status: 'review'
baseline_commit: '54fc50eaf'
review_loop_iteration: 0
context: []
---

## Intent

**Problem:** the largest single cause of loss in the death audit (`docs/ideas/2026-11-09-what-still-loses-before-goo.md`,
rank 1) is a healthy hero meeting three or more enemies within four cells: 30 of 114 losses, and 52% of the 84 final fights
before depth 5. The fight Policy judges such a fight unfavourable and retreats (mean 10.8 retreat decisions per final fight,
24 of 84 with no attack at all), which resolves nothing, then fights cornered in the open. Cornered and attack decisions are
87% of the hit points lost. "chokepoint" is the reason once in 2,265 loss decisions.

**Diagnosis (code, then logs):** `Fight.ranked` takes a chokepoint only on a favourable fight (`Fight.java`, the branch after
`!favourable` returns), so exactly the fights a pack makes unfavourable never reach it: the unfavourable branch returns the
retreat, which is "the Step that most increases the distance to the nearest enemy". Against a mob that walks at the hero's pace
that walk is free but never ends the pursuit (no attacks of opportunity, `Mob.java:1367-1395`), so it ends when the room does,
in a corner, with the pack adjacent on three sides. Against the crab (`baseSpeed` 2, `Crab.java:36`) retreat is already refused
and the hero fights where it stands, in the open. Hostile mobs never follow across stairs (`Mob.java:1725-1745`), so the stairs
retreat is a clean break and stays first. Every character attacks any of its eight neighbours (`Mob.java:561-563`,
`Level.java:1555-1557`), so a cell with two walkable neighbours (a corridor cell, a dead end) lets one enemy at a time at the
front. A swarm fly splits only into a free orthogonal cell (`Swarm.java:93-117`), which a corridor takes away.

**Approach:** in `Fight.ranked`, when the fight is not favourable, the floor is not sealed, the retreat is not the stairs, and
two or more awake mobile enemies are within eight cells: if the hero's own cell has at most two neighbours an enemy can stand
on, hold it (attack whatever is adjacent, else wait up to `HOLDS` times while they close); else walk to the nearest such cell
within `fight.doorway_steps` that the hero reaches before any of them (twice as far for a faster one; with a faster one near,
no walk longer than `fight.outpaced_stairs`). Reasons: `doorway N` (the walk), `hold: doorway` (the wait); the attack keeps
`attack: <name>`.

## Scope fences

- The `goo`, `holdout` and `tengu` sets are not played. The rule is off on a sealed floor.
- Only what the screen draws and shows is used: tiles, fog, enemy cells and emotes. No new Observer field.
- A favourable fight is untouched (the old chokepoint still serves two rats).

## Alternatives weighed (before building)

1. Raise the margin so more fights count as favourable. Rejected: it changes every fight and the margin is a tuned number
   (story 10.37); the damage is the open-room geometry, not the estimate.
2. Make the old chokepoint step apply to unfavourable fights too. Rejected: it only looks one Step away and only improves the
   count of neighbours; a corridor three steps off is never found.
3. A search over cells with a rollout of the pack's arrival (the tactical model). Rejected for a first rule: a 30 ms budget
   (ADR-0010, story 6.6) and the ordering is geometric.
4. Walk to the nearest cell of at most two neighbours reachable first, hold it. Chosen.
5. Fight at once instead of walking away from anything not slower (variant held in reserve if 4 fails the keep rule).

## Pre-mortem

- The pack never comes (it is asleep or passive across a chasm) and the hero stands in a corridor for ever. Mitigation: the
  hold is bounded by `HOLDS`, only awake mobile enemies count, and it waits only while they are closing.
- The walk goes toward the pack. Mitigation: the hero must reach the cell before any enemy (`firstThere`), and no cell on the
  walk may be beside an enemy unless the hero already is.
- A dead end becomes a trap. Accepted: one attacker at a time is still better than three; the stairs retreat is taken first.
- The corridor is open at both ends and the pack walks round. Accepted; the pack follows the hero's own scent and rarely does.
- A walk at a crab hands it attacks. Mitigation: with a faster enemy near, the walk is at most two steps.

## Outcome

Two ALL-40 slices (salts 1000 and 3000, 480 Runs, baseline 54fc50eaf): reach depth 5 290 to 293, reach depth 6 236 to 237, Goo kills 243 to 244, worst class -2 of 80 (Huntress Goo kills). Kept on the keep rule; the effect is inside noise. The rule fires in 149 of 480 Runs; 246 doorway episodes in the logs show no A-B-A stepping and no hold over 3 waits; 116 end in an attack. Full tables: docs/results/2026-11-12-10-52-fight-a-pack-from-a-doorway.md.
