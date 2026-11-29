package org.shatterfish.brain;

import org.shatterfish.api.Heuristic;

import org.shatterfish.api.Action;
import org.shatterfish.api.Codex;
import org.shatterfish.api.Hunger;
import org.shatterfish.api.ItemKind;
import org.shatterfish.api.ItemView;
import org.shatterfish.api.MapSection;
import org.shatterfish.api.NoteKind;
import org.shatterfish.api.Observation;
import org.shatterfish.api.RunLog;
import org.shatterfish.api.Tile;
import org.shatterfish.api.TransitionKind;
import org.shatterfish.api.TransitionView;

import java.util.List;

/**
 * Go down when this floor has given what it will (story 4.12, FR-31), and not before the hero is fit
 * for the next one.
 *
 * <p><b>When to leave.</b> The floor's remaining value is weighed against the risk of staying, and the
 * Policy leaves when the value no longer covers the risk. There are three ways that happens:
 * <ul>
 *   <li><b>Spent.</b> The explored fraction is whole -- no frontier the hero can reach -- and no search
 *       is worth making ({@link Explore#spent}): nothing left to find, and every wait on the floor
 *       costs food.</li>
 *   <li><b>Hungry with no food.</b> The hunger icon shows hungry or starving, no food the eat Policy
 *       knows is held, no frontier is left to reach, and the next floor is not a boss floor. Every
 *       regular floor of the main branch places a food item when it is built, and a boss floor places
 *       none (Level.java:224-226; the boss depths, Dungeon.java:441-443): so the next regular floor
 *       holds one, and this floor's own is in the part still to uncover while a frontier is left (the
 *       pick-up Policy, above this one, has walked to every heap drawn). The searches are skipped: a
 *       hungry hero regenerates, but only for 150 turns before it starves (Hunger.java:40-41), and a
 *       starving one regenerates nothing and loses health (Regeneration.java:56, Hunger.java:78-85).</li>
 *   <li><b>Overstayed.</b> The waits on this floor reach its {@linkplain #allowance allowance}:
 *       {@link #ALLOWANCE} waits, and {@link #PER_DROP} more for each guaranteed drop expected still on
 *       this floor. On every floor but the first, a wandering enemy spawns every 50 turns until the
 *       floor holds its limit (Level.java:149, :764-778; MobSpawner.java:39-52;
 *       RegularLevel.java:206-217), and hunger rises a point a turn (Hunger.java:40-41). The allowance
 *       counts waits, not turns: a wait is at least a turn, so it is a bound on a floor that has stopped
 *       paying, not a pace. The floors of the `smoke` set take 60 to 630 waits when nothing goes
 *       wrong.</li>
 * </ul>
 * A guaranteed drop -- a potion of strength, a scroll of upgrade, an arcane stylus -- is placed when a
 * floor of its set is built (Level.java:224-243; Dungeon.java:529-563), and its set is spent by the
 * last floor before the boss. The Brain counts what it has found ({@link Beliefs.Chapter}), and what
 * it picked up under an appearance that is still held, unidentified, and may still be the drop, as
 * found too, so a floor is not held for a potion already in the pack; what is owed and not found lies on this floor or the ones
 * left in the set, and the Policy expects {@code owed / floorsLeft} of it here. It cannot know what
 * earlier floors held and it missed.
 *
 * <p><b>Fit for the next floor.</b> The next floor is harder: more enemies and stronger ones
 * (RegularLevel.java:206-217; MobSpawner.java:71). The last Step onto the exit travels -- a click on a
 * transition cell with no enemy in view takes the stairs (Hero.java:2000-2007) -- so the Policy walks
 * to the cell beside the exit and rests there to full health first, then takes that Step. A rest
 * regenerates one hit point every ten turns (Regeneration.java:44). If an enemy comes meanwhile the
 * fight Policy does not flee down the exit hurt ({@link Fight#down}); it fights, steps away or takes
 * the stairs up. A hero standing on the exit already -- come up from the
 * floor below -- rests there and then takes the {@code Descend}. It does not rest while starving, which
 * regenerates nothing, and rests at most {@link #RESTS} times on a floor, so a rest the game keeps
 * cutting short does not hold the hero.
 *
 * <p><b>Never down while sealed.</b> The Policy does not enter while the header says the floor is
 * sealed ({@code Level.locked}, Level.java:181, :657-670), which a boss fight sets; and it takes only a
 * regular exit drawn as the open exit, never the boss floor's locked one (SewerBossExitRoom.java:63).
 *
 * <p><b>An exit never seen.</b> A regular floor's exit room joins the rest by regular doors, never a
 * locked one (ExitRoom.java:60; only special rooms lock theirs); but a regular door may be hidden, and
 * on a secrets floor a standard room may be reachable only through hidden doors
 * (RegularPainter.java:221-263). So when the Policy would leave and the screen has never shown an
 * exit, it searches on past the explore Policy's budget, up to {@link #SEARCHES} spots on the floor.
 *
 * <p><b>What it leaves to others.</b> It acts only on a calm screen: no Prompt open, no enemy in view.
 * It stands aside while the explore Policy owes a rest before going back to a floor it fled, and while
 * the hero stands inside a region the fight Policy retreated from with a Step farther out of it (story
 * 4.7): those plans come first.
 * It yields for one wait when the hero has stood still after {@link Explore#STUCK} - 1 refused Steps,
 * and the cell of the Step is then blocked ({@link Beliefs#fold}).
 *
 * <p><b>A locked exit is walked to and unlocked, not skirted.</b> The boss floor's exit draws
 * {@code LOCKED_EXIT} until a worn key is used on it, which turns it into {@code UNLOCKED_EXIT}
 * ({@code SewerBossExitRoom.java:63}, {@code Hero.java:1295-1300}, {@code :2452-2457}); it is solid
 * (Terrain.java:112), so it is never a Step's target ({@code ValidActions} offers {@link Action.Unlock}
 * at a neighbour instead, {@code ValidActions.java:207-210}), but it is still the {@code REGULAR_EXIT}
 * transition {@link #known} and {@link #toward} look for -- the transition record does not carry the
 * lock, only the tile drawn does (issue #163). So once leaving is worth it, the Policy walks to a cell
 * beside a locked exit, the same way it walks to an open one, and tries the Unlock the screen offers
 * there once, honestly, whether or not a key is held. A refusal is remembered in
 * {@link Memory#triedExits} rather than tried again every wait the hero happens to be beside the door
 * (a fairness review of the first cut found that, ranking above the explore Policy, this would
 * otherwise leave it at most one Step between refusals -- never enough to go looking for a key it has
 * not seen): while the journal shows no worn key for this depth ({@link #keyHeld}) and the door was
 * already tried, this method returns null and the explore Policy gets the wait uncontested. The key
 * that makes an Unlock good is the pick-up Policy's business ({@link Pickup#WORN_KEY}), never this
 * one's; once the journal shows it taken, the Policy walks back and tries again, needing no cleared
 * memory to say so.
 */
final class Descend implements Policy {

    /** The Policy's name, as the Decision records it and {@link Brain#policyNames()} lists it. */
    static final String NAME = "descend";

    /** The waits a floor is worth staying on with no guaranteed drop expected on it. An assumption. */
    @Heuristic(Heuristic.UNLINKED)
    static final int ALLOWANCE = 500;

    /** The waits more a floor is worth for each guaranteed drop expected on it. An assumption. */
    @Heuristic(Heuristic.UNLINKED)
    static final int PER_DROP = 250;

    /** The most rests the Policy hands over on a floor before going down. */
    @Heuristic("rest-before-descend")
    static final int RESTS = 20;

    /**
     * The share of the hit points, in thousandths, the descent rest reaches before the stairs down to a regular
     * floor (story 10.39): the whole of them, as before. A hit point rested costs {@link Larder#TURNS_PER_HP} turns
     * of the food (Regeneration.java:44), and a regular floor places one food of about 330 turns (Level.java:224-226).
     */
    @Heuristic("rest-before-descend")
    static final int REST_PER_MILLE = 1000;

    /** The same share while the larder is {@linkplain Larder#frugal tight} (story 10.39): the whole of them, as before. */
    @Heuristic("rest-before-descend")
    static final int REST_TIGHT_PER_MILLE = 1000;

    /**
     * The most spots searched on a floor while looking for an exit never seen. A search is certain only within one cell of
     * the hero (Hero.java:2569-2573), so a floor of any size has more wall to cover than three times explore's budget
     * reaches; past the old budget the fallback walked at random for hundreds of Decisions (story 10.56, Run
     * QYF-CSG-MOZ at salt 3016 on depth 4). The cap is now a ceiling no floor reaches, and the search ends when no wall
     * worth a spot is left.
     */
    @Heuristic("hidden-exit-search")
    static final int SEARCHES = 200;

    /** The exits a click on travels: the open exit, and the boss floor's once unlocked (Tile.java). */
    private static final java.util.Set<Tile> OPEN_EXITS = java.util.EnumSet.of(Tile.EXIT, Tile.UNLOCKED_EXIT);

    private final Codex.Knowledge knowledge;
    private final org.shatterfish.api.Playbook.Bosses bosses;
    private final org.shatterfish.api.Tunables.Vector tunables;

    Descend(Codex.Knowledge knowledge) {
        this(knowledge, org.shatterfish.api.Playbook.Bosses.REFERENCE);
    }

    /** The Policy that rests, before the stairs down to a boss floor, to the share of health the Playbook's boss entry says (story 7.5). */
    Descend(Codex.Knowledge knowledge, org.shatterfish.api.Playbook.Bosses bosses) {
        this(knowledge, bosses, org.shatterfish.api.Tunables.Vector.REFERENCE);
    }

    /** {@link #Descend(Codex.Knowledge, org.shatterfish.api.Playbook.Bosses)} deciding by the vector's {@code descend.*} and {@code explore.rests} numbers (story 10.35). */
    Descend(Codex.Knowledge knowledge, org.shatterfish.api.Playbook.Bosses bosses, org.shatterfish.api.Tunables.Vector tunables) {
        this.knowledge = knowledge;
        this.bosses = bosses;
        this.tunables = tunables;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String goal() {
        return "descend: floor";
    }

    @Override
    public boolean enters(Observation observation, Memory memory) {
        return (Calm.quiet(observation, knowledge) || Calm.stalled(observation, memory, knowledge))
                && !observation.header().sealed();
    }

    @Override
    public RunLog.Choice choose(Observation observation, Memory memory, List<Action> offered, Stream stream) {
        if (memory.streak() == Explore.STUCK - 1) {
            return null;
        }
        return plan(observation, memory, offered, knowledge, bosses, tunables);
    }

    /** The plan before the stuck rule: nothing while the floor is worth staying on, else toward the exit. */
    private static RunLog.Choice plan(Observation observation, Memory memory, List<Action> offered,
                                      Codex.Knowledge knowledge, org.shatterfish.api.Playbook.Bosses bosses,
                                      org.shatterfish.api.Tunables.Vector tunables) {
        if (Explore.restOwed(observation, memory, tunables) || Explore.away(observation, memory, offered) != null) {
            return null;
        }
        String why = leaving(observation, memory, knowledge, tunables);
        if (why == null) {
            return null;
        }
        RunLog.Choice trample = trample(observation, memory, offered, why, tunables);
        if (trample != null) {
            return trample;
        }
        RunLog.Choice unlock = unlock(observation, memory, offered, why);
        if (unlock != null) {
            return unlock;
        }
        MapSection map = observation.map();
        if (exit(map, observation.hero().cell())) {
            // Come up from below onto the exit: rest here, then down.
            RunLog.Choice rest = rest(observation, memory, offered, bosses, tunables);
            if (rest != null) {
                return rest;
            }
            Action descend = new Action.Descend();
            return offered.contains(descend) ? new RunLog.Choice(descend, Policies.CERTAIN, "descend: " + why) : null;
        }
        boolean grass = Explore.grassWanted(observation, tunables);
        Explore.Path path = toward(observation, offered, Explore.walkable(observation, memory, true), grass);
        if (path == null) {
            path = toward(observation, offered, Explore.walkable(observation, memory, false), grass);
        }
        if (path == null) {
            if (known(map)) {
                return null;
            }
            // No exit on the screen yet: search on for it, past explore's budget.
            RunLog.Choice search = Explore.searchOn(observation, memory, offered, SEARCHES);
            return search == null ? null
                    : new RunLog.Choice(search.action(), Policies.CERTAIN, "no exit: " + search.why());
        }
        // Beside the exit, the next Step travels: rest to full first.
        if (path.distance() == 1) {
            RunLog.Choice rest = rest(observation, memory, offered, bosses, tunables);
            if (rest != null) {
                return rest;
            }
        }
        return new RunLog.Choice(path.step(), Policies.CERTAIN, "exit: " + why + " " + path.distance());
    }

    /**
     * The most steps walked on a spent floor to tall grass while the waterskin is not full (issue #412). Each cell trampled
     * drops a dewdrop one time in six (HighGrass.java:148-157), halved on a grass-feeling floor, so a hop of ten
     * steps buys about a sixth of a drop at best and the walk is paid in food: it is made only while the pack's food and the
     * hunger clock leave {@link Larder#FRUGAL} turns and twice the hop besides, and only until the floor has been stayed on
     * as long as an overstay allows.
     * Off (0) as committed: the rig table of the #412 pull request played worse with it on (on value 10), so it waits for the owner's word and a tuning run.
     */
    @Heuristic("tall-grass-dew")
    static final int TRAMPLE_REACH = 0;

    /**
     * A Step toward the nearest tall grass within the vector's {@code descend.trample_reach} steps, on a spent floor with
     * a waterskin that is not full and food enough (issue #412), or null. The cell a Step onto tall grass reaches is trampled
     * and no longer tall grass (HighGrass.java:59-77), so the nearest one differs at each wait and the walk ends with the grass.
     */
    private static RunLog.Choice trample(Observation observation, Memory memory, List<Action> offered, String why,
                                         org.shatterfish.api.Tunables.Vector tunables) {
        int reach = tunables.getInt(org.shatterfish.api.Tunables.DESCEND_TRAMPLE_REACH);
        if (reach <= 0 || !why.equals("spent") || !Dew.wants(observation, Dew.CAPACITY)
                || Larder.budget(observation, memory) < Larder.FRUGAL + 2 * reach
                || memory.waits() - memory.arrived() >= tunables.getInt(org.shatterfish.api.Tunables.DESCEND_ALLOWANCE)) {
            return null;
        }
        MapSection map = observation.map();
        Explore.Path path = Explore.nearest(map, Explore.walkable(observation, memory, true), observation.hero().cell(),
                offered, cell -> Dew.tall(map.tiles().get(cell)));
        return path == null || path.distance() > reach ? null
                : new RunLog.Choice(path.step(), Policies.CERTAIN, "trample: dew " + path.distance());
    }

    /** A rest before going down, when {@link #rests} allows one and the screen offers it; else null. */
    private static RunLog.Choice rest(Observation observation, Memory memory, List<Action> offered,
                                      org.shatterfish.api.Playbook.Bosses bosses, org.shatterfish.api.Tunables.Vector tunables) {
        if (!rests(observation, memory, bosses, tunables)) {
            return null;
        }
        // The waterskin first (story 10.51): one turn and no hunger, where a rest is many turns of both.
        Action drink = Dew.drink(observation, offered);
        if (drink != null && Drink.worth(observation.hero(), Dew.gain(observation), tunables)) {
            return new RunLog.Choice(drink, Policies.CERTAIN, "drink: descent +" + Dew.gain(observation));
        }
        for (Action rest : List.of(new Action.Rest(true), new Action.Rest(false), new Action.Search())) {
            if (offered.contains(rest)) {
                return new RunLog.Choice(rest, Policies.CERTAIN, "rest: descent");
            }
        }
        return null;
    }

    /**
     * Why the hero leaves this floor, or null while it is worth staying on: {@code "spent"},
     * {@code "hungry"} or {@code "overstayed"}. See the class comment.
     */
    static String leaving(Observation observation, Memory memory, Codex.Knowledge knowledge) {
        return leaving(observation, memory, knowledge, org.shatterfish.api.Tunables.Vector.REFERENCE);
    }

    /** {@link #leaving(Observation, Memory, Codex.Knowledge)} by the vector's {@code descend.allowance} and {@code descend.per_drop}. */
    static String leaving(Observation observation, Memory memory, Codex.Knowledge knowledge,
                          org.shatterfish.api.Tunables.Vector tunables) {
        // Hunger first: a hungry hero with no food leaves for the next floor's, and says so, whether or
        // not the floor is also spent (with food tight, fewer searches spend it sooner; story 4.13).
        if (observation.hero().hunger() != Hunger.NONE && !fed(observation) && !bossNext(observation, knowledge)
                && !Explore.frontier(observation, memory)) {
            return "hungry";
        }
        if (Explore.spent(observation, memory, tunables)) {
            return "spent";
        }
        long stayed = memory.waits() - memory.arrived();
        // The allowance is never under ALLOWANCE, so the drops expected are read only past it.
        if (stayed >= tunables.getInt(org.shatterfish.api.Tunables.DESCEND_ALLOWANCE)
                && stayed >= allowance(observation, memory, knowledge, tunables)) {
            return "overstayed";
        }
        return null;
    }

    /**
     * Whether the floor below is a boss floor: the last of a set of floors, as the Codex counts them
     * (a set ends at a boss, Dungeon.java:441-443; CodexKnowledge reads the set's length from the boss
     * depths). With no set in the Codex, every floor below may be one.
     */
    static boolean bossNext(Observation observation, Codex.Knowledge knowledge) {
        if (knowledge.guarantees().isEmpty()) {
            return true;
        }
        return observation.header().branch() == 0
                && (observation.header().depth() + 1) % knowledge.guarantees().get(0).floorsPerSet() == 0;
    }

    /**
     * The waits this floor is worth: {@link #ALLOWANCE}, and {@link #PER_DROP} for each guaranteed
     * drop expected still on it -- of each drop owed in this set of floors, the share the floors left
     * in the set, this one among them, would hold if it were spread over them evenly. The boss floor
     * closing each set places none (Level.java:224), and neither does the surface.
     */
    static long allowance(Observation observation, Memory memory, Codex.Knowledge knowledge) {
        return allowance(observation, memory, knowledge, org.shatterfish.api.Tunables.Vector.REFERENCE);
    }

    /** {@link #allowance(Observation, Memory, Codex.Knowledge)} by the vector's numbers. */
    static long allowance(Observation observation, Memory memory, Codex.Knowledge knowledge,
                          org.shatterfish.api.Tunables.Vector tunables) {
        return tunables.getInt(org.shatterfish.api.Tunables.DESCEND_ALLOWANCE)
                + Math.round(tunables.getInt(org.shatterfish.api.Tunables.DESCEND_PER_DROP) * expectedHere(observation, memory, knowledge));
    }

    /** The guaranteed drops expected still on this floor: see {@link #allowance}. */
    static double expectedHere(Observation observation, Memory memory, Codex.Knowledge knowledge) {
        int depth = observation.header().depth();
        if (observation.header().branch() != 0 || knowledge.guarantees().isEmpty()) {
            return 0;
        }
        double expected = 0;
        Beliefs beliefs = Beliefs.view(memory, observation, knowledge);
        for (Beliefs.Chapter chapter : beliefs.chapters()) {
            Codex.Guarantee guarantee = knowledge.guarantees().stream()
                    .filter(g -> g.counter().equals(chapter.counter())).findFirst().orElseThrow();
            int floor = depth % guarantee.floorsPerSet();
            // What is owed, less what was picked up under an appearance of the drop's family and not
            // yet identified: it may be the drop.
            int owed = Math.max(0, chapter.owed() - unidentified(observation, memory, knowledge, guarantee, chapter.set()));
            if (floor == 0 || owed == 0) {
                continue;
            }
            expected += (double) owed / (guarantee.floorsPerSet() - floor);
        }
        return expected;
    }

    /**
     * How many items were picked up in {@code set} under an appearance that may still be {@code guarantee}'s
     * item: held now, still unidentified, and with the item among what the Beliefs say it may be
     * ({@link Memory#pending}). An appearance identified as something else, or no longer held, stops
     * counting, so a potion that turned out to be healing does not stand for the potion of strength.
     */
    private static int unidentified(Observation observation, Memory memory, Codex.Knowledge knowledge,
                                    Codex.Guarantee guarantee, int set) {
        int count = 0;
        for (Beliefs.Guess guess : Beliefs.identities(observation, knowledge, memory)) {
            if (guess.odds().stream().anyMatch(odds -> odds.name().equals(guarantee.name()) && odds.probability() > 0)) {
                count += Memory.count(memory.pending(), guess.label(), set);
            }
        }
        return count;
    }

    /** Whether the hero holds a food the eat Policy knows (story 4.9). */
    static boolean fed(Observation observation) {
        for (ItemView item : observation.inventory().items()) {
            if (item.kind() == ItemKind.FOOD && Eat.ENERGY.containsKey(item.name())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether to rest before going down: hurt, not starving, and under {@link #RESTS} on this floor. Hurt
     * means below the share of the hit points the Playbook's boss entry for the floor below names, which
     * is the whole of them (a full rest) for every floor but a boss floor the Playbook tunes (story 7.5).
     */
    static boolean rests(Observation observation, Memory memory, org.shatterfish.api.Playbook.Bosses bosses) {
        return rests(observation, memory, bosses, org.shatterfish.api.Tunables.Vector.REFERENCE);
    }

    /** {@link #rests(Observation, Memory, org.shatterfish.api.Playbook.Bosses)} by the vector's {@code descend.rests}. */
    static boolean rests(Observation observation, Memory memory, org.shatterfish.api.Playbook.Bosses bosses,
                         org.shatterfish.api.Tunables.Vector tunables) {
        int below = observation.header().branch() == 0 ? bosses.descentRest(observation.header().depth() + 1) : 1000;
        if (observation.header().branch() == 0 && !Explore.beforeBoss(observation)) {
            // A regular floor below (story 10.39): the rest is priced against the food it spends.
            below = Math.min(below, tunables.getInt(org.shatterfish.api.Tunables.DESCEND_REST_SHARE));
            if (Larder.frugal(observation, memory, tunables)) {
                below = Math.min(below, tunables.getInt(org.shatterfish.api.Tunables.DESCEND_REST_TIGHT));
            }
        }
        return 1000L * observation.hero().hp() < (long) below * observation.hero().ht()
                && observation.hero().hunger() != Hunger.STARVING
                && memory.rests() < tunables.getInt(org.shatterfish.api.Tunables.DESCEND_RESTS);
    }

    /**
     * The boss floor's exit while it is still locked (issue #163): the cell beside it and an
     * {@link Action.Unlock} onto it, once leaving is worth it, or null while no key has opened it or
     * none is offered yet (the hero not yet beside it, or none of the floor's exits locked at all).
     *
     * <p>Tried honestly once, whether or not a key is held: the screen offers Unlock beside any
     * locked tile regardless (ValidActions.java:207-210), and there is no other way to tell a floor
     * that never had one from one whose key is still to fetch. A refusal is recorded in
     * {@link Memory#triedExits} rather than walked back into every time the hero happens to move away
     * and back: a fairness review of this Policy's first cut found that, ranking above the explore
     * Policy, it would otherwise seize every wait it was adjacent and hand the same refused Unlock over
     * again, leaving explore at most one Step between refusals -- never enough to go looking for a key
     * heap that has not even been seen. Once {@link #keyHeld} reads a worn key for this depth off the
     * journal, the record is moot: this method walks to the door and tries again, needing no cleared
     * entry to say the key was taken, since {@link Pickup#WORN_KEY} is the pick-up Policy's to fetch,
     * never this one's.
     */
    private static RunLog.Choice unlock(Observation observation, Memory memory, List<Action> offered, String why) {
        MapSection map = observation.map();
        int locked = lockedExitCell(map);
        if (locked < 0) {
            return null;
        }
        int depth = observation.header().depth();
        int branch = observation.header().branch();
        if (!keyHeld(observation, depth) && memory.triedUnlock(depth, branch, locked)) {
            return null;
        }
        Action.Unlock hand = new Action.Unlock(locked);
        if (offered.contains(hand)) {
            return new RunLog.Choice(hand, Policies.CERTAIN, "unlock: " + why);
        }
        Explore.Path path = Explore.nearest(map, Explore.walkable(observation, memory, true),
                observation.hero().cell(), offered, cell -> adjacent(map, cell, locked));
        if (path == null) {
            path = Explore.nearest(map, Explore.walkable(observation, memory, false),
                    observation.hero().cell(), offered, cell -> adjacent(map, cell, locked));
        }
        return path == null ? null
                : new RunLog.Choice(path.step(), Policies.CERTAIN, "boss exit: " + why + " " + path.distance());
    }

    /**
     * Whether a worn key for {@code depth} is held (issue #163's fairness review): collected into the
     * journal's Notes on pickup, counted there and never in the pack (Key.java:53-69,
     * Notes.java:614), so the screen already says so before any Unlock is tried or retried.
     */
    private static boolean keyHeld(Observation observation, int depth) {
        return observation.journal().notes().stream().anyMatch(note -> note.kind() == NoteKind.KEY
                && note.depth() == depth && note.title().equals(Pickup.WORN_KEY));
    }

    /**
     * The cell of a {@code REGULAR_EXIT} transition the screen draws {@code LOCKED_EXIT}, or -1: the
     * boss floor's exit before its key opens it (issue #163). A {@code LevelTransition} carries only
     * its type, destination and centre cell ({@code core/.../levels/features/LevelTransition.java:42-47});
     * it does not carry the lock, only the tile drawn does.
     */
    private static int lockedExitCell(MapSection map) {
        for (TransitionView transition : map.transitions()) {
            if (transition.kind() == TransitionKind.REGULAR_EXIT && map.tiles().get(transition.cell()) == Tile.LOCKED_EXIT) {
                return transition.cell();
            }
        }
        return -1;
    }

    /** Whether {@code cell} is one of {@code target}'s eight neighbours (Chebyshev distance 1, never {@code target} itself). */
    private static boolean adjacent(MapSection map, int cell, int target) {
        int width = map.width();
        int dx = Math.abs(cell % width - target % width);
        int dy = Math.abs(cell / width - target / width);
        return cell != target && dx <= 1 && dy <= 1;
    }

    /** Whether {@code cell} is a regular exit drawn open. */
    private static boolean exit(MapSection map, int cell) {
        for (TransitionView transition : map.transitions()) {
            if (transition.cell() == cell && transition.kind() == TransitionKind.REGULAR_EXIT
                    && OPEN_EXITS.contains(map.tiles().get(cell))) {
                return true;
            }
        }
        return false;
    }

    /** Whether the screen shows a regular exit at all, open or not. */
    static boolean known(MapSection map) {
        return map.transitions().stream().anyMatch(t -> t.kind() == TransitionKind.REGULAR_EXIT);
    }

    /** The first Step toward the nearest open regular exit over {@code walk}, the exit itself allowed. */
    private static Explore.Path toward(Observation observation, List<Action> offered, boolean[] walk, boolean grass) {
        MapSection map = observation.map();
        boolean any = false;
        for (TransitionView transition : map.transitions()) {
            if (exit(map, transition.cell())) {
                walk[transition.cell()] = true;
                any = true;
            }
        }
        return any ? Explore.nearest(map, walk, observation.hero().cell(), offered, cell -> exit(map, cell), grass) : null;
    }
}
