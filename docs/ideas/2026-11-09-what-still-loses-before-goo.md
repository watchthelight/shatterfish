# What still loses before Goo, and what the hero is holding when it does

Diagnosis only. No product code changed, no PR. Branch `diag-1109` from origin/main `f773638d8` (Story 10.28 merge).

## Method

- One slice played on current main: `:rig:direction --set standard --class ALL --first 40 --salt-base 1000 --jobs 4`, with `--debug-record`. That is 240 Runs (40 per class, salts 1000 to 1039). The `goo`, `holdout` and `tengu` sets were not used. The baseline side was not needed; only the current side's logs were read.
- Reading the logs: Run log (`<id>.jsonl`, the decision.policy and chosen.why of each wait), `*.debug.ndjson` (HP, hunger, enemies in view; it writes a wait line only when an enemy is in view, the log changed, or the floor is a boss floor), `*.ending.json`, `*.arrivals.tsv`, `*.heaps.tsv`. Per-decision HP is therefore sparse: each of the last 30 decisions was joined to the nearest earlier debug record.
- Disclosed throwaway patch: `harness/.../log/DebugRecord.java` was edited locally so its `end` line also snapshots level, experience, gold, hunger energy, unspent talent points, talents, and the whole pack with status, slot and actions (waterskin volume, charges). It was reverted with `git checkout` after the slice. The patch only adds fields to a debug side file; Run logs, chains and outcomes are unchanged (the first replay without `--debug-record` and the second with it gave identical direction tables).
- Denominators: 240 Runs; 126 Goo kills; 114 losses (86 died before depth 5, 23 died to Goo, 5 died on depth 5 to something else: Ooze 4, Hunger 1); 0 timeouts. 84 of the 86 pre-depth-5 losses and all 28 depth-5 losses have a fight record.
- Pinned-code claims are cited as `path:line` under `core/src/main/java/com/shatteredpixel/shatteredpixeldungeon/` at tag v4.0.2 and came from the `upstream-reader` agent, except where noted as read by me.
- Scaling: the slice is 240 Runs, the ranking is per 480, so counts are doubled. Single slice, single salt block: any difference under about 6 Runs of 240 is inside noise (the same standard the E7 lessons set).

## Outcome by class (T0, denominator 40 Runs per class, 240 pooled)

| | WARRIOR | MAGE | ROGUE | HUNTRESS | DUELIST | CLERIC | all |
|---|---|---|---|---|---|---|---|
| Goo killed | 29 | 24 | 14 | 19 | 22 | 18 | 126 |
| died on depth 5 to Goo | 2 | 2 | 6 | 7 | 3 | 3 | 23 |
| died on depth 5, not Goo | 1 | 0 | 1 | 2 | 1 | 0 | 5 |
| died before depth 5 | 8 | 14 | 19 | 12 | 14 | 19 | 86 |

Reach depth 5: 154/240. Goo kills given arrival: 126/154 (82%). The practice floor at full HP with the kit arrived gives about 95%, so the gap between 82% and 95% is arrival state, not the fight itself.

## Table (a): cause of loss by class

Proximate cause is what killed the hero (T1d). Upstream cause is the state the last fight began in. A loss gets exactly one upstream label, taken in this order: starving at the fight start, then under half health (under 75% on the Goo floor), then the number of enemies within 4 cells.

### Upstream cause (T1, denominator: the losses of each class)

| | WARRIOR | MAGE | ROGUE | HUNTRESS | DUELIST | CLERIC | all |
|---|---|---|---|---|---|---|---|
| healthy start, 3+ enemies within 4 cells | 2 | 7 | 6 | 5 | 7 | 3 | 30 |
| fight begun under half health | 3 | 2 | 2 | 2 | 2 | 10 | 21 |
| Goo floor: began healthy, lost the fight | 1 | 1 | 0 | 7 | 4 | 2 | 15 |
| fight begun starving | 1 | 2 | 5 | 0 | 2 | 3 | 13 |
| healthy start, 2 enemies within 4 cells | 1 | 1 | 4 | 3 | 2 | 2 | 13 |
| Goo floor: starving | 2 | 1 | 7 | 2 | 0 | 1 | 13 |
| starved to death (no fight at the end) | 0 | 2 | 0 | 2 | 0 | 1 | 5 |
| healthy start, one enemy at a time | 1 | 0 | 2 | 0 | 0 | 0 | 3 |
| no fight at the end (status or trap damage) | 0 | 0 | 0 | 0 | 1 | 0 | 1 |
| losses | 11 | 16 | 26 | 21 | 18 | 22 | 114 |

### Proximate cause (T1d, killers by depth, denominator: 114 losses)

| depth | losses | killers |
|---|---|---|
| 1 | 8 | Snake 5, Rat 2, Hunger 1 |
| 2 | 16 | Gnoll 8, Snake 3, Hunger 2, ToxicGas 1, Piranha 1, GnollExile 1 |
| 3 | 39 | Crab 13, Swarm 12, Gnoll 7, Albino 1, Ooze 1, HermitCrab 1 |
| 4 | 23 | Crab 7, Slime 3, Poison 3, SentryRoom$Sentry 2, Swarm 2, Hunger 2 |
| 5 | 28 | Goo 23, Ooze 4, Hunger 1 |

Depths 3 and 4 hold 62 of 114 losses (54%). Crab is 20 of 62 there, Swarm 14, Gnoll 7.

### Flags at the last fight (T1b, not exclusive)

Before depth 5 (n=84 with a fight record):

- began under half health 32/84 (38%); under a third 18/84 (21%)
- began starving 17/84 (20%); hungry or starving 33/84 (39%); starving on the last record 20/84 (24%)
- 3+ enemies within 4 cells at once 44/84 (52%); more enemies in view in the second half than at the start 48/84 (57%); two or more enemy kinds 71/84 (85%)
- 4+ retreat decisions in the last 30: 49/84 (58%); 4+ hold or cornered: 56/84 (67%)
- fight over 40 turns 35/84 (42%); no food in the pack 28/84 (33%)
- median level at death 3, median max HP 30

Depth 5 (n=28):

- began under half health 6/28 (21%); began starving 13/28 (46%); hungry or starving 17/28 (61%)
- fight over 40 turns 14/28 (50%); no food in the pack 16/28 (57%)
- median level at death 6, median max HP 45
- 15 began healthy and lost; every hurt arrival was also starving

### Which Policy made the last 30 decisions (T1c; denominators are decisions: 2580 before depth 5, 840 on depth 5)

| Policy | before depth 5 | depth 5 |
|---|---|---|
| fight | 59.5% | 86.9% |
| explore | 20.9% | 8.6% |
| pick-up | 9.8% | 0.1% |
| descend | 2.8% | 0.8% |
| fallback | 2.4% | 1.9% |
| zap | 1.2% | 0.0% |
| ranged | 1.0% | 0.0% |
| eat | 0.7% | 0.0% |
| heal | 0.2% | 1.4% |
| test-item, shoot, escape, open-chest | 0.3% to 0.4% each | 0.0% to 0.2% |
| equip, douse, plunge, tengu | 0.0% | 0.0% |

Reasons the fight Policy gave in the last 30 decisions of all 114 losses (2,265 fight decisions): retreat 592, goo 553, cornered 514, attack 328, dodge 152, approach 58, hold 57, chase 10, chokepoint 1.

Where the HP went in the final fights (HP lost between consecutive debug records, charged to the decision at the first record):

- Before depth 5 (84 fights): "cornered" decisions 46% of HP lost (1.28 HP per decision), "attack" 41% (1.05 per decision), retreat 3% (0.05 per decision). Retreating costs almost nothing and also resolves nothing: mean 10.8 retreat decisions per final fight, 45/84 had 5 or more, and 24/84 final fights contain zero attack decisions.
- Depth 5 (28 fights): the Goo volley and Goo melee decisions are 95% of HP lost (1.04 HP per decision).
- 28 of the 84 pre-depth-5 fights began at 90% HP or more; their median length was 33 turns. Starting healthy did not save them.

## Table (b): unused resources at death

Columns: share of Runs holding it. "Before 5" n=86, "Goo floor" n=28 (includes the 5 non-Goo depth-5 deaths), "All losses" n=114, "Wins" n=126. "Policy on main" says whether any Policy in `shatterfish/brain/src/main/java/org/shatterfish/brain/` can use it (grep of the brain module).

| Resource held at death | Before 5 | Goo floor | All losses | Wins | Can a Policy on main use it? |
|---|---|---|---|---|---|
| Waterskin with 1 or more dew drops | n/a | n/a | 106/114 (93%) | n/a | No. `Dew.java` only collects dewdrops and picks grass to walk to. No Policy emits a DRINK on the skin. 0 uses in 240 Runs. |
| Waterskin with 5 or more drops | n/a | 82% hold 5+, mean about 9 | 60/114 (53%) | n/a | No (same). Median about 6 drops in losses; one Goo-floor loser held 20 drops at 11/50 HP. |
| Unspent talent points (any) | n/a | n/a | 97/114 (85%) | n/a | No. No Policy emits Talent. Only the fallback's uniform draw does, and 90 of 114 losses spent none. |
| Unspent talent points, 3 or more | n/a | 24/28 | 49/114 (43%) | n/a | No. |
| Any unknown potion | 49/86 (57%) | 21/28 (75%) | 70/114 (61%) | 110/126 (87%) | Partly. `Heal.java` gambles on unknowns in an emergency; `TestItem.java` drinks unknowns under its own conditions. Winners hold them too, so this alone does not separate wins from losses. |
| Known healing potion | 4/86 (5%) | 2/28 | 6/114 (5%) | 9/126 (7%) | Yes, `Heal.java`. Small pool; not a lever. |
| Known harmful potion (throwable) | n/a | n/a | 17/114 (15%) | n/a | No. `Ranged.java` throws missiles only. |
| Known other potion (invisibility, purity, frost, mind vision, levitation, haste) | n/a | n/a | 48/114 (42%) | n/a | No. |
| Any unknown scroll | n/a | n/a | 27/114 (24%) | n/a | Yes, `TestItem.java` reads unknowns. Held at death means the Run ended first. |
| Known upgrade scroll unread | n/a | n/a | 0/114 | n/a | Yes, `TestItem.java`. Working. |
| Identify scroll unread | n/a | n/a | 7/114 (6%) | n/a | Yes, `TestItem.java`; the 7 are an order-of-Policy question (fight comes first). |
| Emergency scroll (teleport, terror, mirror image, lullaby) | n/a | n/a | 1/114 (1%) | n/a | Yes, `Heal.java`. Pool too small. |
| A wand (not the Mage staff) | n/a | n/a | 22/114 (19%) | n/a | No. Zero wand zaps in the slice. Charges are hidden until identified and about 30% are cursed (`docs/ideas/2026-10-31-loose-wands-are-never-zapped.md`). |
| Thrown weapons (missiles) | n/a | n/a | 32/114 (28%) | n/a | Yes, `Ranged.java` and `Missiles.java`. |
| Seeds | n/a | n/a | 97/114 (85%) | n/a | No. No planting or throwing of seeds. |
| Stones that are not throwing stones | n/a | n/a | 79/114 (69%) | n/a | Partly. Thrown stones were merged (+12 per 480); inventory stones as an item are not used. |
| Bombs | n/a | n/a | 3/114 (3%) | n/a | No. Pool too small. |
| Food in pack while starving at the end | n/a | n/a | 4/114 (4%) | n/a | Yes, `Eat.java`, but the fight Policy sits ahead of eat in the order (the policy list in `Brain.java`), so a fight in progress never eats. 15/114 (13%) held food while hungry or starving. |
| Starving at the end | n/a | 13/28 | 34/114 (30%) | 87/126 (69%) | Confounded by Run length: winners play longer and finish starving more often. Use "when did it start", not "was it starving at the end". |
| Unequipped heavier armour | n/a | n/a | 23/114 (20%) | 52/126 (41%) | Partly. `Equip.java` handles armour; the 23 are presumably strength or unknown-status blocks (not checked). |
| Any spare melee weapon | n/a | n/a | 61/114 (54%) | n/a | Partly, `Equip.java`. |
| Rings, never worn | n/a | n/a | 18/114 (16%) | n/a | No. No `ItemKind.RING` handling anywhere in brain. |
| Artifact other than the holy tome | n/a | n/a | 33/114 (29%) | n/a | No (Rogue cloak is pending in PR #465). |
| Trinket | n/a | n/a | 19/114 (17%) | n/a | No. |
| Rogue cloak of shadows, 3 of 3 charges | n/a | n/a | 26/26 Rogue losses | n/a | No on main; PR #465 adds it (measured +23 per 480, so not counted again below). |
| Iron or other key held | n/a | n/a | 36/114 (32%) | 63/126 (50%) | No. `Descend.java` unlocks only the boss exit. Vault rooms stay shut. |
| Gold of 200 or more | n/a | all Goo-floor losses hold 400 to 1000 | 85/114 (75%) | n/a | No use exists before depth 6: shops only on depths 6, 11, 16 (`Dungeon.java:433-435`). Not a lever for this goal. |

Not used for ranking: the Cleric tome charge status string (my read of "14 of 22 Cleric losses at 0 charges" is ambiguous), and the truth of unknown potions at death (the pack names do not match the debug `truth` names, 0 of 162 matched; see #435 and the dying-with-unknown-potions page instead).

Other facts from the packs and logs:

- Search: 67 searches per Run on average, 45 in loss Runs. A search costs 2 turns plus 6 hunger (`Hero.java:211-212, 2640-2645`), so 45 searches are about 270 hunger, close to one 300-turn ration (`Hunger.java:40-41`: Hungry 300, Starving 450).
- Starving blocks regeneration (`Regeneration.java:56`). Dew still heals: each drop heals 5% of max HP, rounded (`Dewdrop.java:83-84`), and DRINK takes the drops needed to reach full HP in one turn (`Waterskin.java:87-134`, read by me). At HT 35 to 45 a drop is about 2 HP, so 6 to 9 drops is 12 to 18 HP, about a third of the bar.

## Engine capabilities a human uses in the Sewers

Status is on main at f773638d8. Brain files are under `shatterfish/brain/src/main/java/org/shatterfish/brain/`; the Action vocabulary is `shatterfish/api/src/main/java/org/shatterfish/api/Action.java`.

| Capability | Status | Where |
|---|---|---|
| Melee fight, retreat, dodge | Present | `Fight.java` (reasons retreat, cornered, attack, dodge, approach, hold) |
| Fighting at a chokepoint or door | Partial | one "chokepoint" reason in 2,265 loss decisions; no door use. Doors close on leave (`Door.java:45-54`), block sight (`Terrain.java:90-91`), and a monster that walks onto a door cell opens it, because every walking character's step is a press of its cell (`Level.java:1225-1226`) and a press of a closed door opens it (`Level.java:1271-1272`), so a door is a corridor, not a wall |
| Throw missiles | Present | `Ranged.java`, `Missiles.java` |
| Throw stones | Present (merged) | `Ranged.java` |
| Throw potions or bombs | Absent | no Policy; Action exists (`UseItemAt`) |
| Throw or plant seeds | Absent | planting takes 1 turn (`Plant.java:182-186`); no Policy |
| Staff, tome, bow, Goo volley | Present | `Zap.java`, `Goo.java` |
| Rogue cloak | Pending | PR #465 |
| Other wands | Absent | none in `Zap.java` |
| Class weapon ability (Duelist lunge) | Absent | `ValidActions.java` lists ABILITY; no Policy; needs a target 2 or more cells away and 1 or more charge (`MeleeWeapon.java:107-145`, `Rapier.java:92-111`). Whether the harness executor carries `UseItemAt` with ABILITY is unverified: a grep for "ABILITY" in the harness returned nothing |
| Warrior seal | Present (automatic) | game side |
| Drink the waterskin | Absent | no Policy |
| Spend talent points | Absent | fallback draw only; points from level 2 on (`Talent.java:436`, `Hero.java:398-408`) |
| Eat | Present | `Eat.java`, `Larder.java` |
| Drink or read unknowns | Present | `TestItem.java` |
| Drink known healing, gamble in an emergency | Present | `Heal.java` |
| Equip better weapon or armour | Present | `Equip.java` |
| Wear rings | Absent | none |
| Open chests | Present | `Chests.java` |
| Unlock iron-key vault doors | Absent | `Descend.java` unlocks only the boss exit; sewer floors have 1 or 2 special rooms (`SewerLevel.java:95-99`, `SpecialRoom.java:82-178`) |
| Magic Well of Health | Absent | `Explore` treats the well as not walkable; its water cures, uncurses, satisfies hunger and sets HP to full (`WaterOfHealth.java:51-77`) |
| Alchemy pot | Absent | a laboratory is made on depth 3 or 4 of each floor set (always on 4 when depth 3 did not roll one: `Dungeon.java:589-597`, `SpecialRoom.java:134-138`, `SpecialRoom.java:165-168`); three seeds brew a potion at no cost (`Potion.java:503-529`) |
| Intentional search | Present | `Explore.java`, `Descend.java` |
| Shop | Not applicable | shops start at depth 6 |
| Subclass choice | Present | `Answers.java`, but Tengu's floor is depth 10 (`Dungeon.java:441-442` makes depths 5, 10, 15, 20 and 25 boss floors, and `Dungeon.java:320-321` builds `PrisonBossLevel` for depth 10; the mask that comes with the choice drops at `Tengu.java:214-216`) so it is out of range |
| Talk to or sacrifice at NPCs and altars | Absent | `Interact` is emitted only by the fallback draw |

## Ranked opportunities

Estimates are Goo kills gained per 480 Runs. They are my arithmetic from this one slice, not measurements. Every pre-depth-5 save is multiplied by 0.82 (the measured Goo kill rate given arrival), because a hero that survives depth 3 still has to beat Goo. "F" means a new Action or an Observer field (fairness-sensitive, run `fairness-reviewer`); "B" means Brain-only.

The Rogue cloak (PR #465, +23 measured) and the Cleric tome and stone fetching are already in hand and are not counted.

| Rank | Opportunity | Pool (per 240, then per 480) | Arithmetic | Estimate per 480 | Needs |
|---|---|---|---|---|---|
| 1 | Pack fights: refuse or reshape a 3-plus-enemy fight (door or corridor, leave the floor by stairs, do not retreat for 10 decisions and then get cornered) | healthy start, 3+ enemies 30, 2 enemies 13: 43, so 86 | 86 x 15% saved (range 6% to 25%) x 0.82 = 10.6; round down for overlap with ranks 2 and 3 | +8 (3 to 14) | B (terrain and enemy positions are already in the Observation). Check overlap with the pack-fight story in queue (the queue lists 462: 10-48-the-pack-fight) |
| 2 | Pre-Goo arrival gate: before taking the stairs on depth 4, top up (dew, eat, rest) when under about 90% HP or hungry | Goo-floor losses 28, of which 13 starving and 6 more hurt: 19, so 38; plus the 82% vs 95% gap on 308 arrivals (13 points = 40 kills if fully closed) | 38 x 25% = 9.5; cross-check 40 x 20% capture = 8 | +8 (2 to 14) | B. Overlaps rank 3 |
| 3 | Drink the waterskin when hurt or starving, in any fight (once under a third health, or starving with no food) | 21 hurt-start + 17 starving-start before 5 (some overlap), taking 50 with dew of 5 or more at about 60%: 30; plus Goo floor 19 with 82% holding 5+: 16; so 46 per 240, 92 per 480 | pre-5: 60 x 10% x 0.82 = 4.9; Goo floor: 32 x 20% = 6.4; total 11, less 40% for overlap with rank 2 | +6 (2 to 12) | B. Waterskin volume is already in the item status the bot sees. The earlier "heal-skin" lever was neutral on Warrior at n=40; the gotcha note of 2026-11-08 says slices of 40 are noise, so that verdict is weak |
| 4 | Goo fight for Huntress and Duelist: 11 of the 15 healthy-start Goo losses are these two classes | 7 + 4 = 11, so 22 | 22 x 25% = 5.5 | +5 (0 to 8) | B. Needs a trace read first: the Goo practice floor kills about 95%, so the full-Run fight differs in something (arrival kit, terrain, ooze count) |
| 5 | Hunger economy: cap searches, forage, plan food per depth | 31 losses begun starving or starved (13 + 13 + 5), so 62; no food at death 44/114 | 62 x 10% = 6; discount for the confound that 69% of winners also end starving | +5 (0 to 12) | B. Rest and search levers were rejected three times and measured neutral; rank is low on that evidence |
| 6 | Unknown-potion gamble earlier or at higher HP; drink-test on depth 1 to 2 when safe | 70 hold an unknown potion; healing weight 3 of 15 kinds (`Generator.java:342`), so about 14 hold a healer, 28 per 480 | 28 x 20% = 5.6; discount for winners holding them too | +4 (0 to 8) | B. Already partly there in `Heal.java`; see #435 |
| 7 | Spend talent points | 97 of 114 hold unspent points | Warrior tested no effect at n=120; other classes untested; 0 to 3% of 228 | +3 (0 to 6) | B. Action exists. Cheap to try; expect null |
| 8 | Throw known harmful potions, zap loose wands | harmful 17, wands 22: 39, so 78, 30% of wands cursed | 78 x 7% x 0.82 = 4.5; subtract cursed-wand deaths | +3 (0 to 6) | B for potions; wands carry hidden-charge and curse risk, no Observer field is needed |

Below the line (each under about +3, or unmeasurable here): Duelist lunge (18 Duelist losses, so 36 per 480, 10% x 0.85 = +3, 0 to 7, may be F because the executor carries ABILITY unverified); iron-key vaults and the Magic Well (36 hold a key, but which rooms are reachable is unknown, +2, 0 to 6, B if `Unlock` suffices); wearing rings (16%, unknown ring effects, +1); heavier armour not worn (20%, cause unchecked, up to +3 if a strength check is the block); alchemy (+1); gold (0, no shop before depth 6).

Sum of the top 8 before overlap: +42; after discounting overlap between ranks 1 to 3 and 5, I would expect about +20 to +25 per 480 if everything were built, which is 4 to 5 percentage points, about half the cloak's gain. The distance from 52% to 90% is about 180 kills per 480. Nothing found here closes it. The causes are spread thin: 114 losses split across nine upstream labels, none above 30.

## Checks of earlier pages against current main

- 10-42 (deaths before Goo): Crab as the largest pre-depth-5 killer holds (20 of 62 depth-3 and depth-4 losses; 13 on depth 3 and 7 on depth 4). Under a third of health at fight start: 18/84 (21%) now, against 39% in that page, so that finding has weakened on current main.
- 10-46 (why fatal fights start hurt): hunger as the dominant cause holds on the Goo floor (13 of 28 started starving, every hurt arrival was also starving) but is 20% before depth 5.
- 10-40 (sewers killers) and 10-38 (Goo fight): consistent with T1d; the Goo fight page's volley is merged and Goo-floor HP loss is 95% from the Goo decisions.
- Loose wands (2026-10-31) and spend-the-talent-points (2026-10-26): unchanged; both pools are still unused (wands 19%, talent points 85%).

## Caveats

- One slice of 240 Runs, one salt block. Rank-order is more trustworthy than the point estimates.
- HP traces use sparse debug records; "damage by decision" is the damage between two records, not the damage of a single turn.
- Dew heals about 2 HP per drop at HT 35 to 45; whether dew drinking buys a won fight depends on timing, which this slice cannot show.
- A wand's charges are shown as `?/max` until its charge is known, and not at all while its level is unknown (`Wand.java:338-344`).
- The per-class "primary cause" is a label by fight-start state, not a causal test.

## Appendix: every loss

Class, salt, depth, game turn, killer, level and max HP, HP% at decision -30, -20, -10 and -1 (nearest earlier debug record), hunger at -30 and -1, dew drops, Policy mix of the last 30 decisions.

| class | salt | d | turn | killer | L/HT | hp% -30/-20/-10/-1 | hunger -30/-1 | dew | last 30 by Policy |
|---|---|---|---|---|---|---|---|---|---|
| WARR | 1002 | 4 | 1184 | Bomb | L5/40 | 78/78/40/40 | HUN/HUN | 8 | explore 12 fight 11 pick-up 7 |
| WARR | 1006 | 4 | 1428 | Poison | L6/45 | 47/40/36/4 | HUN/HUN | 8 | fight 20 eat 8 explore 1 pick-up 1 |
| WARR | 1007 | 3 | 765 | Swarm | L3/30 | 97/100/67/7 | NON/NON | 7 | fight 19 descend 4 explore 4 test-item 2 |
| WARR | 1009 | 5 | 1904 | Goo | L6/45 | 91/69/62/4 | HUN/HUN | 11 | fight 29 heal 1 |
| WARR | 1012 | 5 | 2319 | Ooze | L7/50 | 52/52/36/2 | STA/STA | 13 | fight 19 explore 11 |
| WARR | 1015 | 4 | 1192 | Gnoll | L4/35 | 6/14/14/20 | HUN/HUN | 8 | explore 24 fight 6 |
| WARR | 1018 | 5 | 1326 | Goo | L5/40 | 40/32/22/2 | STA/STA | 12 | fight 30 |
| WARR | 1024 | 2 | 301 | GnollExile | L2/25 | 100/100/60/28 | NON/NON | 2 | fight 14 explore 9 pick-up 5 ranged 2 |
| WARR | 1026 | 4 | 1776 | Slime | L5/40 | 18/18/18/2 | STA/STA | 4 | explore 21 fight 9 |
| WARR | 1029 | 2 | 343 | Gnoll | L2/25 | 84/88/60/16 | NON/NON | 1 | fight 18 pick-up 6 explore 6 |
| WARR | 1030 | 3 | 1443 | Poison | L6/45 | 22/24/38/4 | HUN/HUN | 4 | fight 18 pick-up 6 descend 2 ranged 2 |
| MAGE | 1000 | 3 | 574 | Swarm | L3/30 | 63/40/43/3 | NON/NON | 9 | fight 22 explore 5 eat 1 pick-up 1 |
| MAGE | 1005 | 4 | 938 | Slime | L4/35 | 86/100/89/6 | NON/NON | 7 | explore 11 fight 10 descend 3 zap 3 |
| MAGE | 1011 | 3 | 1151 | Gnoll | L4/35 | 54/29/6/3 | STA/STA | 9 | fight 25 zap 2 explore 2 pick-up 1 |
| MAGE | 1014 | 4 | 1960 | Swarm | L6/45 | 58/40/9/4 | STA/STA | 1 | fight 30 |
| MAGE | 1015 | 4 | 877 | Crab | L4/35 | 97/97/71/14 | NON/NON | 7 | fight 16 explore 13 zap 1 |
| MAGE | 1017 | 3 | 436 | Gnoll | L2/25 | 72/88/32/4 | NON/NON | 3 | fight 28 zap 2 |
| MAGE | 1018 | 2 | 449 | Gnoll | L2/25 | 100/100/92/4 | NON/NON | 0 | fight 18 explore 8 zap 4 |
| MAGE | 1019 | 3 | 554 | Swarm | L2/25 | 36/40/32/4 | HUN/STA | 4 | fight 21 pick-up 5 explore 3 zap 1 |
| MAGE | 1020 | 3 | 837 | Swarm | L4/35 | 57/40/43/3 | NON/NON | 5 | fight 30 |
| MAGE | 1029 | 3 | 654 | Crab | L3/30 | 100/100/87/7 | NON/NON | 3 | fight 18 pick-up 7 explore 3 zap 1 |
| MAGE | 1030 | 3 | 599 | Crab | L3/30 | 33/33/37/13 | HUN/NON | 2 | fight 18 explore 9 zap 2 eat 1 |
| MAGE | 1032 | 3 | 1174 | Piranha | L5/40 | 32/32/30/2 | HUN/STA | 3 | fight 27 zap 2 descend 1 |
| MAGE | 1033 | 4 | 1479 | Hunger | L5/40 | 5/5/5/2 | STA/STA | 9 | pick-up 20 explore 5 fight 4 zap 1 |
| MAGE | 1035 | 5 | 1271 | Goo | L5/40 | 72/45/100/30 | NON/NON | 10 | fight 28 explore 1 heal 1 |
| MAGE | 1038 | 5 | 1676 | Goo | L6/45 | 44/42/18/9 | STA/STA | 6 | fight 27 explore 2 fallback 1 |
| MAGE | 1039 | 2 | 1897 | Hunger | L3/30 | 10/10/10/10 | STA/STA | 7 | fallback 30 |
| ROGU | 1000 | 3 | 888 | Crab | L3/30 | 83/30/67/3 | HUN/STA | 7 | fight 26 pick-up 3 heal 1 |
| ROGU | 1001 | 1 | 51 | Rat | L1/20 | 100/65/70/5 | NON/NON | 0 | fight 30 |
| ROGU | 1003 | 2 | 497 | Gnoll | L2/25 | 84/40/28/16 | NON/NON | 7 | fight 16 pick-up 7 ranged 4 explore 3 |
| ROGU | 1004 | 3 | 716 | Snake | L3/30 | 13/13/10/3 | STA/STA | 5 | fight 13 pick-up 11 explore 6 |
| ROGU | 1006 | 2 | 1652 | Snake | L4/35 | 29/29/29/6 | STA/STA | 2 | fight 26 explore 2 descend 2 |
| ROGU | 1008 | 5 | 1685 | Goo | L6/45 | 36/100/82/58 | STA/STA | 1 | fight 27 explore 2 heal 1 |
| ROGU | 1011 | 5 | 1896 | Goo | L6/45 | 44/36/24/16 | STA/STA | 11 | fight 29 explore 1 |
| ROGU | 1012 | 4 | 1330 | Piranha | L4/35 | 14/14/20/3 | HUN/HUN | 10 | explore 16 fight 12 pick-up 1 heal 1 |
| ROGU | 1013 | 3 | 1297 | Swarm | L3/30 | 67/57/43/3 | NON/NON | 11 | fight 28 explore 2 |
| ROGU | 1014 | 4 | 2379 | Poison | L6/45 | 9/29/24/9 | HUN/STA | 15 | fight 20 descend 6 explore 2 pick-up 1 |
| ROGU | 1016 | 4 | 597 | Crab | L3/30 | 43/43/50/7 | NON/NON | 1 | pick-up 10 fight 8 explore 8 escape 4 |
| ROGU | 1017 | 4 | 2437 | Poison | L7/50 | 90/66/48/2 | STA/HUN | 14 | fight 13 pick-up 7 explore 5 eat 3 |
| ROGU | 1018 | 3 | 1028 | Gnoll | L4/35 | 23/23/20/6 | STA/STA | 8 | explore 21 fight 9 |
| ROGU | 1020 | 5 | 1995 | Goo | L7/50 | 26/22/14/12 | STA/STA | 10 | fight 29 explore 1 |
| ROGU | 1022 | 4 | 1159 | Gnoll | L4/35 | 51/54/9/9 | HUN/HUN | 6 | fight 28 explore 1 ranged 1 |
| ROGU | 1023 | 1 | 47 | Snake | L1/20 | 100/100/45/10 | NON/NON | 0 | fight 18 explore 11 ranged 1 |
| ROGU | 1024 | 5 | 1648 | Goo | L4/35 | 69/66/17/6 | STA/STA | 2 | fight 25 explore 4 pick-up 1 |
| ROGU | 1026 | 3 | 1014 | Mimic | L4/35 | 31/14/17/6 | NON/NON | 3 | fight 30 |
| ROGU | 1030 | 3 | 558 | Crab | L2/25 | 76/76/52/12 | HUN/HUN | 2 | fight 23 explore 6 ranged 1 |
| ROGU | 1031 | 2 | 738 | Gnoll | L2/25 | 36/28/12/8 | NON/NON | 8 | fight 24 explore 6 |
| ROGU | 1033 | 3 | 817 | Crab | L2/25 | 40/12/12/12 | NON/NON | 7 | explore 18 fight 10 ranged 2 |
| ROGU | 1034 | 4 | 945 | Slime | L3/30 | 50/100/47/13 | NON/NON | 3 | fight 23 test-item 5 explore 1 heal 1 |
| ROGU | 1035 | 5 | 2965 | Hunger | L7/50 | 8/6/4/2 | STA/STA | 4 | fallback 15 fight 12 descend 3 |
| ROGU | 1037 | 5 | 1593 | Goo | L5/40 | 20/20/8/8 | STA/STA | 9 | fight 27 explore 3 |
| ROGU | 1038 | 2 | 550 | Snake | L3/30 | 33/33/30/7 | HUN/HUN | 4 | fight 30 |
| ROGU | 1039 | 5 | 1955 | Goo | L6/45 | 58/36/67/13 | STA/STA | 14 | fight 28 heal 2 |
| HUNT | 1002 | 1 | 256 | Snake | L1/20 | 35/25/25/30 | NON/NON | 1 | fight 26 explore 3 eat 1 |
| HUNT | 1003 | 3 | 1478 | Swarm | L4/35 | 6/6/9/6 | HUN/HUN | 5 | fight 13 descend 11 shoot 4 pick-up 2 |
| HUNT | 1004 | 3 | 529 | Gnoll | L2/25 | 100/100/100/24 | NON/NON | 2 | descend 18 fight 11 heal 1 |
| HUNT | 1005 | 5 | 1607 | Ooze | L6/45 | 98/62/47/2 | HUN/HUN | 8 | fight 30 |
| HUNT | 1008 | 4 | 935 | Swarm | L4/35 | 60/31/34/6 | NON/NON | 8 | fight 26 shoot 3 pick-up 1 |
| HUNT | 1010 | 5 | 1109 | Goo | L5/40 | 100/100/100/55 | NON/NON | 6 | fight 30 |
| HUNT | 1012 | 3 | 735 | Crab | L2/25 | 100/48/8/12 | NON/NON | 4 | fight 30 |
| HUNT | 1013 | 4 | 1155 | Crab | L5/40 | 38/32/32/10 | NON/NON | 7 | fight 29 shoot 1 |
| HUNT | 1016 | 5 | 2204 | Goo | L6/45 | 93/96/47/7 | HUN/HUN | 13 | fight 29 heal 1 |
| HUNT | 1017 | 3 | 639 | Swarm | L3/30 | 64/50/37/3 | NON/NON | 4 | fight 26 pick-up 3 explore 1 |
| HUNT | 1019 | 3 | 498 | Crab | L2/25 | 60/64/52/4 | NON/NON | 3 | explore 16 fight 13 eat 1 |
| HUNT | 1021 | 5 | 1539 | Goo | L6/45 | 100/100/58/62 | NON/NON | 19 | fight 25 explore 3 descend 1 heal 1 |
| HUNT | 1022 | 2 | 1198 | Hunger | L2/25 | 96/96/96/96 | STA/STA | 1 | fallback 30 |
| HUNT | 1027 | 4 | 895 | Hunger | L3/30 | 7/3/3/3 | STA/STA | 6 | explore 26 pick-up 3 fight 1 |
| HUNT | 1028 | 5 | 2142 | Goo | L7/50 | 22/20/20/8 | STA/STA | 20 | explore 19 fight 8 descend 3 |
| HUNT | 1030 | 5 | 1257 | Ooze | L6/45 | 38/24/11/13 | NON/NON | 9 | fight 30 |
| HUNT | 1033 | 5 | 2084 | Goo | L6/45 | 20/20/18/18 | STA/STA | 6 | explore 22 fight 8 |
| HUNT | 1034 | 3 | 1078 | HermitCrab | L4/35 | 37/40/17/3 | NON/NON | 3 | fight 30 |
| HUNT | 1035 | 5 | 1662 | Goo | L6/45 | 73/53/27/27 | NON/NON | 7 | fight 30 |
| HUNT | 1036 | 5 | 1501 | Goo | L6/45 | 100/91/84/64 | NON/NON | 16 | fight 30 |
| HUNT | 1037 | 2 | 339 | Piranha | L2/25 | 64/64/68/32 | NON/NON | 0 | fight 18 pick-up 5 explore 4 shoot 3 |
| DUEL | 1000 | 1 | 32 | Snake | L1/20 | 100/100/55/5 | NON/NON | 0 | fight 17 explore 10 ranged 2 pick-up 1 |
| DUEL | 1003 | 2 | 582 | Gnoll | L2/25 | 100/100/100/16 | NON/NON | 4 | explore 14 pick-up 8 fight 7 ranged 1 |
| DUEL | 1008 | 2 | 599 | Gnoll | L2/25 | 44/36/28/12 | NON/NON | 4 | fight 21 pick-up 7 explore 2 |
| DUEL | 1009 | 2 | 638 | ToxicGas | L2/25 | 100/100/60/60 | NON/NON | 2 | explore 15 open-chest 7 escape 4 pick-up 4 |
| DUEL | 1010 | 1 | 104 | Snake | L1/20 | 100/65/25/5 | NON/NON | 1 | fight 29 explore 1 |
| DUEL | 1012 | 5 | 1374 | Goo | L6/45 | 89/91/40/62 | HUN/HUN | 3 | fight 28 explore 1 heal 1 |
| DUEL | 1013 | 4 | 1410 | Crab | L5/40 | 15/18/20/5 | HUN/HUN | 7 | fight 16 explore 13 pick-up 1 |
| DUEL | 1014 | 3 | 678 | Ooze | L3/30 | 97/73/50/17 | NON/NON | 1 | explore 14 fight 14 descend 1 ranged 1 |
| DUEL | 1015 | 5 | 1817 | Goo | L7/50 | 72/40/42/28 | NON/NON | 12 | fight 26 heal 2 test-item 2 |
| DUEL | 1017 | 3 | 1016 | Swarm | L3/30 | 17/17/17/7 | STA/STA | 3 | fight 28 descend 2 |
| DUEL | 1019 | 4 | 1474 | SentryRoom$Sentry | L6/45 | 49/51/49/49 | HUN/STA | 19 | explore 18 fight 7 pick-up 4 ranged 1 |
| DUEL | 1025 | 3 | 1025 | Swarm | L3/30 | 10/10/10/7 | STA/STA | 1 | fight 30 |
| DUEL | 1026 | 1 | 39 | Rat | L1/20 | 100/40/20/15 | NON/NON | 0 | fight 30 |
| DUEL | 1027 | 3 | 813 | Crab | L3/30 | 100/97/60/3 | NON/HUN | 3 | fight 21 explore 8 ranged 1 |
| DUEL | 1029 | 5 | 1328 | Ooze | L5/40 | 85/65/55/2 | NON/NON | 7 | fight 29 heal 1 |
| DUEL | 1035 | 5 | 1505 | Goo | L6/45 | 36/13/16/11 | NON/NON | 11 | fight 30 |
| DUEL | 1037 | 4 | 1069 | Crab | L5/40 | 45/48/50/5 | NON/NON | 6 | pick-up 10 fight 9 explore 7 ranged 4 |
| DUEL | 1038 | 2 | 291 | Snake | L2/25 | 84/88/92/16 | NON/NON | 2 | fight 12 explore 10 pick-up 5 ranged 2 |
| CLER | 1000 | 3 | 992 | Gnoll | L4/35 | 14/14/6/6 | NON/HUN | 3 | fight 18 explore 11 pick-up 1 |
| CLER | 1006 | 4 | 956 | Crab | L4/35 | 14/9/9/3 | STA/STA | 7 | explore 13 fight 10 pick-up 6 zap 1 |
| CLER | 1008 | 2 | 383 | Gnoll | L2/25 | 96/60/12/16 | NON/NON | 3 | pick-up 13 explore 8 fight 8 zap 1 |
| CLER | 1009 | 3 | 919 | Crab | L4/35 | 29/31/34/3 | NON/NON | 4 | fight 28 zap 1 descend 1 |
| CLER | 1013 | 1 | 58 | Snake | L1/20 | 100/90/40/10 | NON/NON | 0 | fight 26 explore 2 zap 2 |
| CLER | 1015 | 3 | 915 | Gnoll | L3/30 | 7/7/3/3 | STA/STA | 6 | explore 14 fight 10 pick-up 4 zap 2 |
| CLER | 1016 | 5 | 1220 | Goo | L5/40 | 45/45/15/8 | NON/NON | 6 | fight 30 |
| CLER | 1017 | 3 | 711 | Swarm | L3/30 | 50/50/53/7 | NON/NON | 2 | fight 16 explore 12 pick-up 1 zap 1 |
| CLER | 1018 | 4 | 1342 | Crab | L5/40 | 15/15/5/2 | HUN/HUN | 2 | fight 29 zap 1 |
| CLER | 1020 | 1 | 1122 | Hunger | L2/25 | 8/8/8/8 | STA/STA | 6 | descend 20 explore 10 |
| CLER | 1022 | 3 | 671 | Gnoll | L2/25 | 16/20/28/12 | NON/NON | 6 | pick-up 18 fight 12 |
| CLER | 1023 | 3 | 929 | Crab | L3/30 | 33/37/43/17 | HUN/HUN | 2 | fight 17 pick-up 7 explore 6 |
| CLER | 1025 | 5 | 1659 | Goo | L6/45 | 20/4/4/4 | STA/STA | 3 | fight 28 explore 2 |
| CLER | 1028 | 2 | 308 | Gnoll | L2/25 | 44/48/52/8 | NON/NON | 0 | fight 26 explore 4 |
| CLER | 1029 | 3 | 798 | Swarm | L3/30 | 33/33/27/7 | HUN/HUN | 7 | fight 19 pick-up 6 explore 4 |
| CLER | 1030 | 3 | 1027 | Crab | L4/35 | 66/43/40/17 | NON/NON | 2 | fight 30 |
| CLER | 1031 | 3 | 485 | Crab | L2/25 | 40/40/40/20 | NON/NON | 2 | pick-up 21 fight 8 explore 1 |
| CLER | 1033 | 5 | 1143 | Goo | L5/40 | 88/68/38/5 | NON/NON | 8 | fight 29 heal 1 |
| CLER | 1034 | 4 | 1186 | SentryRoom$Sentry | L5/40 | 42/42/50/50 | NON/NON | 9 | explore 28 zap 1 fight 1 |
| CLER | 1035 | 3 | 660 | Crab | L3/30 | 50/43/47/7 | NON/NON | 5 | fight 16 pick-up 7 explore 6 zap 1 |
| CLER | 1036 | 3 | 1686 | Swarm | L4/35 | 14/14/11/6 | STA/STA | 7 | fight 17 pick-up 11 explore 2 |
| CLER | 1037 | 3 | 479 | Albino | L2/25 | 16/20/20/4 | NON/NON | 2 | explore 12 fight 11 pick-up 4 escape 2 |
