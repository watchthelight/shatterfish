package org.shatterfish.brain;

import org.shatterfish.api.Heuristic;

import org.shatterfish.api.Action;
import org.shatterfish.api.ActorView;
import org.shatterfish.api.Alignment;
import org.shatterfish.api.Codex;
import org.shatterfish.api.EquipSlot;
import org.shatterfish.api.Fog;
import org.shatterfish.api.HeroSection;
import org.shatterfish.api.ItemView;
import org.shatterfish.api.MapSection;
import org.shatterfish.api.Observation;
import org.shatterfish.api.ObservationCodec;
import org.shatterfish.api.PromptKind;
import org.shatterfish.api.RunLog;
import org.shatterfish.api.TransitionKind;
import org.shatterfish.api.TransitionView;
import org.shatterfish.api.Tunables;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Fight where only one enemy can reach the hero, or get away (story 4.7, FR-31).
 *
 * <p>The Policy enters while an enemy is in view and no Prompt is open, which is exactly when
 * {@link Explore} stands aside, and once it enters it always returns an Action the screen offers,
 * one per Input wait:
 *
 * <ul>
 *   <li><b>Attack</b> an adjacent enemy when the fight is favourable: the one it expects to kill
 *       soonest. The Policy attacks only an enemy the actors section carries, on its cell, so it
 *       never targets a character the Observation does not show; remembered sightings are not
 *       targets.</li>
 *   <li>With two or more mobile enemies in view, none adjacent, and the enemies closing in: <b>take
 *       a chokepoint</b> -- a neighbouring cell at most two enemies can engage, when the hero's own
 *       cell lets more in -- and <b>hold</b> it, at most {@link #HOLDS} waits in a row. Enemies that
 *       are not coming (asleep, rooted, shooting from afar) are approached instead of waited for, so
 *       neither the hold nor the chokepoint can loop against them. A character attacks
 *       any of its eight neighbours ({@code Mob.canAttack}, {@code Level.adjacent}), so how many can
 *       engage a cell is how many of its neighbours an enemy can stand on.</li>
 *   <li><b>Approach</b> an enemy when the fight is favourable; and when the enemy it approached drops out
 *       of view, <b>chase</b>: walk on to beside the cell the screen last showed it on, for at most
 *       {@link #CHASE_WAITS} waits (issue #174). The Policy enters for that on a screen with no enemy in
 *       view, which is the one case it does.</li>
 *   <li><b>Retreat</b> when it is not: by the regular stairs while the floor is not sealed -- the
 *       boss fight's seal refuses every transition -- and not along a path beside an enemy, and
 *       otherwise away from the enemies. The surface and branch stairs are not a retreat: the
 *       surface opens a window without leaving (SewerLevel.java:146-156) and a branch can refuse.
 *       A floor already fled twice is not fled by the stairs again. Cornered, it fights. On a sealed floor
 *       a walk away cannot break contact (the boss follows at the hero's pace or stands where it is),
 *       so the Policy retreats as elsewhere but at most {@link #SEALED_RETREATS} times on the floor, and
 *       then goes to the enemy and fights, which is what ends the seal (issue #180).</li>
 * </ul>
 *
 * <p>Enemies the game keeps passive until provoked ({@link #passive}, from the bestiary's tags) are
 * neither fought nor fled: the Policy treats them as scenery, and so does {@link Explore}.
 *
 * <p><b>The threat estimate.</b> For each enemy, the Codex's figures ({@link Codex.Threat}), or, for
 * an enemy the Codex has none for, a pessimistic figure scaled by depth ({@link #assumed}). The
 * Policy works out the hero's expected damage per turn against the enemy and the enemy's against the
 * hero from the game's hit rule and the exact expectation of the damage roll less the
 * damage-reduction roll, and takes the fight as favourable when the damage the hero expects to take
 * while killing its target is under half its hit points, and never while its health is low. The
 * inputs are what the screen shows. See {@link #favourable} for the assumptions.
 */
final class Fight implements Policy {

    /** The Policy's name, as the Decision records it and {@link Brain#policyNames()} lists it. */
    static final String NAME = "fight";

    /**
     * The share of the hero's hit points, in thousandths, that the damage expected while killing
     * the target must stay under for the fight to be favourable. An assumption, not a Codex fact.
     */
    @Heuristic(Heuristic.UNLINKED)
    static final int MARGIN_PER_MILLE = 500;

    /** The most waits in a row the Policy holds a chokepoint before it goes to meet the enemy. */
    @Heuristic(Heuristic.UNLINKED)
    static final int HOLDS = 4;

    /**
     * The fewest awake, mobile enemies in view for a fight to count as a pack worth taking to a doorway (story 10.52).
     * An assumption: one enemy is fought where it stands, two already reach a hero in the open from two sides.
     */
    @Heuristic("doorway-hold")
    static final int DOORWAY_PACK = 2;

    /**
     * The longest walk, in steps, to a cell few enemies can reach when a pack is closing in (story 10.52). An assumption:
     * a room's width; farther, the pack is on the hero before it gets there.
     */
    @Heuristic("doorway-hold")
    static final int DOORWAY_STEPS = 5;

    /** How near, in cells, an awake enemy has to be to count toward a pack. An assumption: a room's width. */
    @Heuristic("doorway-hold")
    static final int PACK_RANGE = 8;

    /** The most neighbours a cell may have an enemy stand on to be held against a pack: a corridor or a dead end. */
    @Heuristic("doorway-hold")
    static final int DOORWAY_ENGAGE = 2;

    /** The most times the hero leaves one floor by the stairs to get away. */
    @Heuristic(Heuristic.UNLINKED)
    static final int FLIGHTS = 2;

    /**
     * The most retreats the Policy makes on one sealed floor before it commits to the fight (issue #180):
     * the boss's seal refuses every transition (Level.java:657-662, Hero.java:1451), so a retreat there
     * cannot break contact, and one repeated without end only spends turns.
     */
    @Heuristic("sealed-floor-retreat-gain")
    static final int SEALED_RETREATS = 30;

    /**
     * Whether {@code actor} is an enemy the game keeps passive until provoked ({@link Bestiary#passive}:
     * the animated and armored statues and the gnoll exile) and still looks untouched: its health bar
     * full, no buff drawn on it and no alert over it. A statue a trap or a gas has hurt is hunting
     * (Statue.java:128-136), and so is a debuffed one (:117-126), and a debuffed exile turns
     * (GnollExile.java:146-156); what the screen shows
     * of either is the bar, the buff icons and the alert, so any of them ends the truce.
     */
    static boolean passive(Codex.Knowledge knowledge, org.shatterfish.api.HeaderSection header, ActorView actor) {
        return Bestiary.passive(knowledge, header.depth(), header.branch(), actor.name()) && actor.healthPips() == ObservationCodec.MAX_HEALTH_PIPS
                && actor.buffs().isEmpty() && actor.emote() != org.shatterfish.api.Emote.ALERT;
    }

    private final Codex.Knowledge knowledge;
    private final org.shatterfish.api.Playbook.Goo goo;
    private final org.shatterfish.api.Playbook.Tengu tengu;
    private final Tunables.Vector tunables;

    Fight(Codex.Knowledge knowledge) {
        this(knowledge, org.shatterfish.api.Playbook.Goo.REFERENCE);
    }

    Fight(Codex.Knowledge knowledge, org.shatterfish.api.Playbook.Goo goo) {
        this(knowledge, goo, Tunables.Vector.REFERENCE);
    }

    Fight(Codex.Knowledge knowledge, org.shatterfish.api.Playbook.Goo goo, Tunables.Vector tunables) {
        this(knowledge, goo, org.shatterfish.api.Playbook.Tengu.REFERENCE, tunables);
    }

    Fight(Codex.Knowledge knowledge, org.shatterfish.api.Playbook.Goo goo, org.shatterfish.api.Playbook.Tengu tengu,
          Tunables.Vector tunables) {
        this.knowledge = knowledge;
        this.goo = goo;
        this.tengu = tengu;
        this.tunables = tunables;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String goal() {
        return "fight: enemy";
    }

    /**
     * The most waits after an approach the Policy walks on toward where the enemy stood once it is out of
     * view (issue #174). An enemy seen from one cell and not from the next -- round a corner, across a
     * doorway -- made the Policy approach from the first and the Policy below it walk back from the
     * second, for hundreds of turns. An assumption: a sleeping enemy stays where it lies (docs/brain-rules.md#sleeping-mob-out-of-view), and an
     * awake one that walked off is not followed further than a room's width.
     */
    @Heuristic(Heuristic.UNLINKED)
    static final int CHASE_WAITS = 10;

    @Override
    public boolean enters(Observation observation, Memory memory) {
        return observation.header().prompt() == PromptKind.NONE
                && (!enemies(observation, knowledge).isEmpty() || chasing(observation, memory, knowledge, tunables));
    }

    /**
     * Whether the Policy walks on toward an enemy it approached that is out of view (issue #174): no
     * enemy in view, and the Memory's chase on this floor, handed over at most {@link #CHASE_WAITS} waits
     * ago, and not yet reached, and the hero not hungry: the eat Policy ranks below this one, and a chase
     * that goes on for waits kept a hungry hero from a meal (issue #184's rig run). The chase is where the screen showed the enemy, never where it is.
     */
    static boolean chasing(Observation observation, Memory memory, Codex.Knowledge knowledge) {
        return chasing(observation, memory, knowledge, Tunables.Vector.REFERENCE);
    }

    /** {@link #chasing(Observation, Memory, Codex.Knowledge)} with the chase lasting the vector's {@code fight.chase_waits}. */
    static boolean chasing(Observation observation, Memory memory, Codex.Knowledge knowledge, Tunables.Vector tunables) {
        Memory.Spot chase = memory.chase();
        return chase.cell() >= 0 && enemies(observation, knowledge).isEmpty()
                && observation.hero().hunger() == org.shatterfish.api.Hunger.NONE
                && chase.on(observation.header().depth(), observation.header().branch())
                && memory.waits() - memory.chased() <= tunables.getInt(Tunables.FIGHT_CHASE_WAITS)
                && chase.cell() < observation.map().tiles().size()
                && chebyshev(observation.map(), observation.hero().cell(), chase.cell()) > 1;
    }

    /**
     * How many waits a sighting of an enemy now out of view still counts toward whether a fight is
     * favourable (issue #174). An assumption: a sleeping enemy stays where it lies (docs/brain-rules.md#sleeping-mob-out-of-view), and an
     * awake one out of view is not assumed gone for this long.
     */
    @Heuristic(Heuristic.UNLINKED)
    static final int RECALL_WAITS = 20;

    /**
     * The enemies a fight is weighed against (issue #174): those in view, and those seen on this floor in
     * the last {@link #RECALL_WAITS} waits and out of view now, on a cell the screen does not show, at full
     * health. Weighed against the enemies in view alone, a fight turned favourable as the hero stepped
     * where one of two enemies was hidden, and unfavourable as it stepped back where both showed, and
     * the Policy approached and retreated between the two cells for hundreds of turns. A cell the screen
     * shows empty says the enemy is not there, which is how a killed one stops counting.
     */
    static List<ActorView> threats(Observation observation, Memory memory, List<ActorView> enemies,
                                   Codex.Knowledge knowledge) {
        return threats(observation, memory, enemies, knowledge, Tunables.Vector.REFERENCE);
    }

    /** {@link #threats(Observation, Memory, List, Codex.Knowledge)} recalling for the vector's {@code fight.recall_waits}. */
    static List<ActorView> threats(Observation observation, Memory memory, List<ActorView> enemies,
                                   Codex.Knowledge knowledge, Tunables.Vector tunables) {
        List<ActorView> threats = new ArrayList<>(enemies);
        MapSection map = observation.map();
        for (Memory.Seen seen : memory.monsters()) {
            if (seen.depth() == observation.header().depth() && seen.at() < memory.waits()
                    && memory.waits() - seen.at() <= tunables.getInt(Tunables.FIGHT_RECALL_WAITS) && !Bestiary.passive(knowledge, seen.depth(), observation.header().branch(), seen.name())
                    && !Bestiary.waterBound(knowledge, seen.depth(), observation.header().branch(), seen.name())
                    && seen.cell() < map.tiles().size() && map.fog().get(seen.cell()) != Fog.VISIBLE) {
                threats.add(new ActorView(seen.cell(), seen.name(), Alignment.ENEMY, ObservationCodec.MAX_HEALTH_PIPS,
                        false, org.shatterfish.api.Emote.NONE, List.of()));
            }
        }
        return threats;
    }

    /** The Chebyshev distance between two cells of {@code map}. */
    static int chebyshev(MapSection map, int a, int b) {
        int width = map.width();
        return Math.max(Math.abs(a % width - b % width), Math.abs(a / width - b / width));
    }

    /** The offered Step that starts the shortest walk to beside the cell of the Memory's chase, or null. */
    private static RunLog.Choice chase(Observation observation, Memory memory, List<Action> offered) {
        MapSection map = observation.map();
        int target = memory.chase().cell();
        Path path = walk(map, Explore.walkable(observation, memory, false), observation.hero().cell(), offered,
                cell -> chebyshev(map, cell, target) <= 1);
        return path == null ? null : new RunLog.Choice(path.step, Policies.CERTAIN, "chase " + path.distance);
    }

    /**
     * The cell of the enemy an approach handed over on {@code observation} goes for: the nearest in view,
     * ties to the lower cell; -1 with none (issue #174).
     */
    static int quarry(Observation observation, Codex.Knowledge knowledge) {
        MapSection map = observation.map();
        int hero = observation.hero().cell();
        int best = -1;
        int nearest = Integer.MAX_VALUE;
        for (ActorView enemy : enemies(observation, knowledge)) {
            int distance = chebyshev(map, hero, enemy.cell());
            if (distance < nearest || (distance == nearest && enemy.cell() < best)) {
                nearest = distance;
                best = enemy.cell();
            }
        }
        return best;
    }

    @Override
    public RunLog.Choice choose(Observation observation, Memory memory, List<Action> offered, Stream stream) {
        List<RunLog.Choice> ranked = ranked(observation, memory, offered, stream);
        return ranked.isEmpty() ? null : ranked.get(0);
    }

    @Override
    public List<RunLog.Choice> ranked(Observation observation, Memory memory, List<Action> offered, Stream stream) {
        List<ActorView> enemies = enemies(observation, knowledge);
        if (enemies.isEmpty()) {
            RunLog.Choice chase = chasing(observation, memory, knowledge, tunables) ? chase(observation, memory, offered) : null;
            return chase == null ? List.of() : List.of(chase);
        }
        MapSection map = observation.map();
        int hero = observation.hero().cell();
        List<ActorView> adjacent = new ArrayList<>();
        for (ActorView enemy : enemies) {
            if (offered.contains(new Action.Attack(enemy.cell()))) {
                adjacent.add(enemy);
            }
        }
        RunLog.Choice leave = leaveWater(observation, memory, offered, knowledge);
        if (leave != null) {
            return List.of(leave);
        }
        boolean favourable = favourable(observation, knowledge, threats(observation, memory, enemies, knowledge, tunables), tunables);
        RunLog.Choice retreat = retreat(observation, memory, offered, enemies, knowledge, tunables);
        List<RunLog.Choice> fight = Goo.engage(observation, memory, offered, enemies, goo);
        if (fight == null) {
            fight = Tengu.engage(observation, memory, offered, enemies, tengu);
        }
        if (fight == null) {
            fight = Guard.engage(observation, offered, enemies);
        }
        if (fight != null) {
            return fight;
        }
        List<RunLog.Choice> shot = favourable ? null : bolts(observation, memory, offered, enemies, adjacent, retreat);
        if (shot != null) {
            return shot;
        }
        List<RunLog.Choice> ranked = new ArrayList<>();
        // A pack the hero would lose to in the open (story 10.52): to a cell few of them can reach, and held there.
        Stand stand = favourable ? null : stand(observation, memory, offered, enemies, knowledge, retreat, tunables);
        if (stand != null && stand.walk() != null) {
            ranked.add(stand.walk());
            if (!adjacent.isEmpty()) {
                add(ranked, attack(observation, adjacent));
            }
            add(ranked, retreat);
            return ranked;
        }
        if (stand != null && !adjacent.isEmpty()) {
            ranked.add(attack(observation, adjacent));
            add(ranked, retreat);
            return ranked;
        }
        if (stand != null && memory.holds() < HOLDS && offered.contains(new Action.Wait())
                && (memory.before() < 0 || (memory.near() >= 0 && memory.near() < memory.before()))) {
            ranked.add(new RunLog.Choice(new Action.Wait(), Policies.CERTAIN, "hold: doorway"));
            add(ranked, retreat);
            return ranked;
        }
        if (!adjacent.isEmpty()) {
            RunLog.Choice attack = attack(observation, adjacent);
            if (favourable || retreat == null) {
                ranked.add(retreat == null && !favourable
                        ? new RunLog.Choice(attack.action(), Policies.CERTAIN,
                                "cornered: " + attack.why().substring("attack: ".length()))
                        : attack);
                add(ranked, retreat);
            } else {
                ranked.add(retreat);
                add(ranked, attack);
            }
            return ranked;
        }
        // On a sealed floor with no retreat worth making there is nothing else to do: the fight ends the seal
        // (issue #180), so an unfavourable one is gone into rather than held or fled in circles.
        if (!favourable && !(observation.header().sealed() && retreat == null)) {
            add(ranked, retreat);
            idle(ranked, offered, memory);
            return ranked;
        }
        int depth = observation.header().depth();
        int branch = observation.header().branch();
        List<ActorView> mobile = enemies.stream()
                .filter(enemy -> !Bestiary.immobile(knowledge, depth, branch, enemy.name())).toList();
        int here = engage(map, hero);
        boolean held = memory.holds() >= HOLDS;
        // Closing: the enemies stand nearer the hero's cell than they stood a wait ago (Memory.before
        // is measured from where the hero stands now, so the hero's own steps do not count).
        boolean closing = memory.before() < 0 || (memory.near() >= 0 && memory.near() < memory.before());
        if (mobile.size() >= 2 && !held && closing) {
            if (here > 2) {
                add(ranked, chokepoint(observation, offered, enemies, here));
            }
            if (ranked.isEmpty() && here <= 2 && offered.contains(new Action.Wait())) {
                ranked.add(new RunLog.Choice(new Action.Wait(), Policies.CERTAIN, "hold: chokepoint"));
            }
        }
        add(ranked, approach(observation, memory, offered, enemies, knowledge));
        add(ranked, retreat);
        idle(ranked, offered, memory);
        return ranked;
    }

    /**
     * Where the hero stands against a pack (story 10.52): null when it is no pack fight for this rule; a Stand with no walk when
     * the hero's cell is already one few enemies can reach; else a Stand with the first Step of the shortest walk to such a
     * cell that the hero gets to before any awake enemy does. A pack is {@link #DOORWAY_PACK} or more awake, mobile enemies
     * within {@link #PACK_RANGE} cells; the rule is off on a sealed floor (the boss fights have their own) and when the
     * retreat is the stairs, which break contact (only allies are carried across a level change, Mob.holdAllies, Mob.java:1725-1745; docs/rules/combat.md). A cell few can reach is
     * one with at most {@link #DOORWAY_ENGAGE} neighbours an enemy can stand on ({@link #engage}): every character attacks
     * any of its eight neighbours (Level.java:1555, Mob.java:561-563), so a corridor lets one enemy at a time at the front.
     * The walk keeps off cells beside an enemy, is at most {@code fight.doorway_steps} long, and with an awake faster enemy
     * near is at most {@code fight.outpaced_stairs} steps, as a walk away from one hands it attacks.
     */
    static Stand stand(Observation observation, Memory memory, List<Action> offered, List<ActorView> enemies,
                       Codex.Knowledge knowledge, RunLog.Choice retreat, Tunables.Vector tunables) {
        if (observation.header().sealed() || (retreat != null && "retreat: stairs".equals(retreat.why()))) {
            return null;
        }
        MapSection map = observation.map();
        int hero = observation.hero().cell();
        int depth = observation.header().depth();
        int branch = observation.header().branch();
        List<ActorView> pack = new ArrayList<>();
        for (ActorView enemy : enemies) {
            if (enemy.emote() != org.shatterfish.api.Emote.SLEEP && !Bestiary.immobile(knowledge, depth, branch, enemy.name())
                    && chebyshev(map, hero, enemy.cell()) <= PACK_RANGE) {
                pack.add(enemy);
            }
        }
        if (pack.size() < tunables.getInt(Tunables.FIGHT_DOORWAY_PACK)) {
            return null;
        }
        if (engage(map, hero) <= DOORWAY_ENGAGE) {
            return new Stand(null);
        }
        boolean outpaced = outpaced(observation, knowledge, enemies, tunables);
        int longest = outpaced
                ? Math.min(tunables.getInt(Tunables.FIGHT_DOORWAY_STEPS), tunables.getInt(Tunables.FIGHT_OUTPACED_STAIRS))
                : tunables.getInt(Tunables.FIGHT_DOORWAY_STEPS);
        boolean[] walk = Explore.walkable(observation, memory, false);
        int from = nearest(map, hero, pack);
        int keep = Math.min(2, from);
        int cells = walk.length;
        int[] first = new int[cells];
        int[] distance = new int[cells];
        java.util.Arrays.fill(distance, -1);
        distance[hero] = 0;
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (Action action : offered) {
            if (action instanceof Action.Step step && step.cell() < cells && walk[step.cell()] && distance[step.cell()] < 0
                    && nearest(map, step.cell(), pack) >= keep) {
                distance[step.cell()] = 1;
                first[step.cell()] = step.cell();
                queue.add(step.cell());
            }
        }
        int width = map.width();
        int bestCell = -1;
        int bestDistance = Integer.MAX_VALUE;
        int bestAway = -1;
        while (!queue.isEmpty()) {
            int cell = queue.poll();
            if (!transition(map, cell) && engage(map, cell) <= DOORWAY_ENGAGE
                    && firstThere(map, cell, distance[cell], pack, outpaced, knowledge, depth, branch)) {
                int away = nearest(map, cell, pack);
                if (distance[cell] < bestDistance || (distance[cell] == bestDistance && away > bestAway)) {
                    bestCell = cell;
                    bestDistance = distance[cell];
                    bestAway = away;
                }
            }
            if (distance[cell] >= longest || (bestCell >= 0 && distance[cell] >= bestDistance)) {
                continue;
            }
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = cell % width + dx;
                    int ny = cell / width + dy;
                    if ((dx == 0 && dy == 0) || nx < 0 || ny < 0 || nx >= width || ny >= map.height()) {
                        continue;
                    }
                    int next = nx + ny * width;
                    if (next != hero && walk[next] && distance[next] < 0 && nearest(map, next, pack) >= keep) {
                        distance[next] = distance[cell] + 1;
                        first[next] = first[cell];
                        queue.add(next);
                    }
                }
            }
        }
        if (bestCell < 0) {
            return null;
        }
        return new Stand(new RunLog.Choice(new Action.Step(first[bestCell]), Policies.CERTAIN, "doorway " + bestDistance));
    }

    /**
     * Whether the hero is on {@code cell} before any enemy of {@code pack} is beside it: an enemy farther from the cell than
     * the walk is long, or twice as far for one the screen shows faster (it closes two cells a turn, Crab.java:36). With a
     * faster enemy near ({@code outpaced}) its closing is not weighed: the walk is short, and a walk of any length hands it
     * attacks.
     */
    private static boolean firstThere(MapSection map, int cell, int steps, List<ActorView> pack, boolean outpaced,
                                      Codex.Knowledge knowledge, int depth, int branch) {
        for (ActorView enemy : pack) {
            int away = chebyshev(map, cell, enemy.cell());
            int pace = Bestiary.fast(knowledge, depth, branch, enemy.name()) ? 2 : 1;
            if (away - 1 < steps * pace && !(outpaced && pace == 2)) {
                return false;
            }
        }
        return true;
    }

    /** Where the hero stands against a pack: its first Step toward the cell to hold, or null when it holds the cell it is on. */
    record Stand(RunLog.Choice walk) {
    }

    /**
     * The longest walk, in steps, to a cell out of a bolt shooter's line that the hero takes rather than closing on it
     * (story 10.54). An assumption: a room's half width; a farther cell costs as many bolts as closing on a shooter
     * across the room.
     */
    @Heuristic("bolt-line")
    static final int COVER_STEPS = 4;

    /** The reason of a step toward an enemy that shoots, taken instead of a walk away along its line. */
    static final String CLOSE = "close ";

    /** The reason of a step to a cell out of the line of every enemy that shoots. */
    static final String COVER = "cover ";

    /**
     * Against an unfavourable fight with enemies that shoot a bolt (story 10.54, {@link Bestiary#boltShooter}): never a
     * walk away along their line. Such an enemy stops walking once it has a line and zaps on every turn the hero is in
     * view and on it (DM100.java:75-79, :85-128; Mob.java:1363-1370), the bolt skips the armour roll and has no range
     * cap, so each step of a retreat that stays on the line is a bolt, and the walk away does not end the fight. Only
     * two ways spend fewer bolts: close to melee, where the shooter melees (2 to 8 less armour) instead of zapping
     * (3 to 10, accuracy doubled), at the cost of one bolt for each step but the last; or step to a cell out of its
     * line, at the cost of one bolt for each step but the last, after which it has to walk round to the hero.
     *
     * <p>The rule applies when every awake, mobile enemy in view is such a shooter and at least one has a line to the
     * hero by what the screen shows ({@link #exposed}), and the floor is not sealed. Adjacent, the hero strikes back
     * instead of walking away, unless the retreat is the stairs it stands on. Otherwise it takes the cover step when a
     * cell out of every line is fewer steps away than the shooter (within {@link #COVER_STEPS}), else the step that
     * closes. A retreat by walking to the stairs is left alone when the stairs are no farther than either. Null when the
     * rule does not apply.
     */
    private List<RunLog.Choice> bolts(Observation observation, Memory memory, List<Action> offered, List<ActorView> enemies,
                                      List<ActorView> adjacent, RunLog.Choice retreat) {
        if (observation.header().sealed()) {
            return null;
        }
        MapSection map = observation.map();
        int hero = observation.hero().cell();
        int depth = observation.header().depth();
        int branch = observation.header().branch();
        List<ActorView> shooters = new ArrayList<>();
        for (ActorView enemy : enemies) {
            if (enemy.emote() == org.shatterfish.api.Emote.SLEEP || Bestiary.immobile(knowledge, depth, branch, enemy.name())) {
                continue;
            }
            if (!Bestiary.boltShooter(knowledge, depth, branch, enemy.name())) {
                return null;
            }
            shooters.add(enemy);
        }
        shooters.removeIf(shooter -> !exposed(observation, shooter.cell(), hero));
        if (shooters.isEmpty()) {
            return null;
        }
        // The hero stands on the stairs it retreats by: they break contact and cost no bolt, so nothing beats them.
        if (retreat != null && !(retreat.action() instanceof Action.Step)) {
            return null;
        }
        if (!adjacent.isEmpty()) {
            if (!shooters.containsAll(adjacent)) {
                return null;
            }
            List<RunLog.Choice> ranked = new ArrayList<>();
            ranked.add(attack(observation, adjacent));
            add(ranked, retreat);
            return ranked;
        }
        boolean[] walk = Explore.walkable(observation, memory, false);
        Path close = walk(map, walk, hero, offered, cell -> nearest(map, cell, shooters) == 1);
        Path cover = walk(map, walk, hero, offered, cell -> !transition(map, cell)
                && shooters.stream().noneMatch(shooter -> exposed(observation, shooter.cell(), cell)));
        int closing = close == null ? Integer.MAX_VALUE : close.distance;
        int hiding = cover == null || cover.distance > COVER_STEPS ? Integer.MAX_VALUE : cover.distance;
        if (retreat != null && retreat.action() instanceof Action.Step && "retreat: stairs".equals(retreat.why())) {
            int stairs = Integer.MAX_VALUE;
            for (TransitionView transition : map.transitions()) {
                if (transition.kind() == TransitionKind.REGULAR_ENTRANCE || transition.kind() == TransitionKind.REGULAR_EXIT) {
                    stairs = Math.min(stairs, chebyshev(map, hero, transition.cell()));
                }
            }
            if (stairs <= hiding && stairs < closing) {
                return null;
            }
        }
        List<RunLog.Choice> ranked = new ArrayList<>();
        if (hiding < closing) {
            ranked.add(new RunLog.Choice(cover.step, Policies.CERTAIN, COVER + hiding));
            if (close != null) {
                add(ranked, new RunLog.Choice(close.step, Policies.CERTAIN, CLOSE + closing));
            }
        } else if (close != null) {
            ranked.add(new RunLog.Choice(close.step, Policies.CERTAIN, CLOSE + closing));
        } else {
            return null;
        }
        return ranked;
    }

    /**
     * Whether a bolt shot from {@code from} could reach {@code to} by what the screen shows: not when a cell between them
     * is a known tile a bolt does not cross (a wall, a closed door; Ballistica.java:49, Terrain.java:90) or holds a
     * character other than the hero, in both directions the line can be drawn (the game's line and this one differ by a
     * cell here and there, so a cell counts as cover only when both lines are blocked). A cell never shown does not
     * block: it may be open.
     */
    static boolean exposed(Observation observation, int from, int to) {
        return !blocked(observation, from, to) || !blocked(observation, to, from);
    }

    private static boolean blocked(Observation observation, int from, int to) {
        MapSection map = observation.map();
        int width = map.width();
        int x0 = from % width;
        int y0 = from / width;
        int x1 = to % width;
        int y1 = to / width;
        int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        int hero = observation.hero().cell();
        for (int step = 1; step < steps; step++) {
            int x = x0 + Math.round((float) (x1 - x0) * step / steps);
            int y = y0 + Math.round((float) (y1 - y0) * step / steps);
            int cell = x + y * width;
            if (map.fog().get(cell) != Fog.UNKNOWN && !Ranged.OPEN.contains(map.tiles().get(cell))) {
                return true;
            }
            if (cell != hero) {
                for (ActorView actor : observation.actors().actors()) {
                    if (actor.cell() == cell) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Add {@code choice} at the next rank (its score 0 below the first), once. */
    private static void add(List<RunLog.Choice> ranked, RunLog.Choice choice) {
        if (choice != null && ranked.stream().noneMatch(other -> other.action().equals(choice.action()))) {
            ranked.add(ranked.isEmpty() ? choice : new RunLog.Choice(choice.action(), 0, choice.why()));
        }
    }

    /**
     * End the ranking with a turn spent in place, for at most {@link #HOLDS} waits in a row: an enemy
     * that neither comes nor can be reached or fled (asleep across a chasm, from a dead end) would
     * otherwise hold the hero forever. Past that the Policy offers nothing more, and the Policies
     * below it take the wait.
     */
    private static void idle(List<RunLog.Choice> ranked, List<Action> offered, Memory memory) {
        if (memory.holds() >= HOLDS) {
            return;
        }
        for (Action action : List.of(new Action.Wait(), new Action.Search())) {
            if (offered.contains(action)) {
                add(ranked, new RunLog.Choice(action, Policies.CERTAIN, "hold: no-way"));
                return;
            }
        }
    }

    /** The enemies the screen shows, less those the game keeps passive until provoked. */
    static List<ActorView> enemies(Observation observation, Codex.Knowledge knowledge) {
        List<ActorView> enemies = new ArrayList<>();
        boolean[] swum = swum(observation, knowledge);
        boolean exposed = swum != null && exposed(observation.map(), observation.hero().cell(), swum);
        for (ActorView actor : observation.actors().actors()) {
            if (actor.alignment() == Alignment.ENEMY && !passive(knowledge, observation.header(), actor)
                    && (exposed || !Bestiary.waterBound(knowledge, observation.header().depth(), observation.header().branch(),
                            actor.name()))) {
                enemies.add(actor);
            }
        }
        return enemies;
    }

    /**
     * The water cells the water-bound enemies in view can swim to (issue #219, step 6): the known water tiles joined to
     * the cell of any one of them, by the eight neighbours a character moves between (Piranha.java:139, :150 step
     * only through water, and it dies on land, :72-77). Null when none is in view.
     */
    static boolean[] swum(Observation observation, Codex.Knowledge knowledge) {
        return swum(observation, null, knowledge);
    }

    /**
     * {@link #swum(Observation, Codex.Knowledge)}, joined with the water of the water-bound enemies the Memory saw on this
     * floor and the screen does not show now (a piranha stays in its water, so where it was seen is where its water is).
     * A {@code null} memory leaves them out.
     */
    static boolean[] swum(Observation observation, Memory memory, Codex.Knowledge knowledge) {
        MapSection map = observation.map();
        int cells = map.tiles().size();
        int depth = observation.header().depth();
        int branch = observation.header().branch();
        boolean[] swum = null;
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        List<int[]> seeds = new ArrayList<>();
        for (ActorView actor : observation.actors().actors()) {
            if (actor.alignment() == Alignment.ENEMY && Bestiary.waterBound(knowledge, depth, branch, actor.name())) {
                seeds.add(new int[]{actor.cell()});
            }
        }
        if (memory != null && memory.at().on(depth, branch)) {
            for (Memory.Seen seen : memory.monsters()) {
                if (seen.depth() == depth && seen.cell() < cells && map.tiles().get(seen.cell()) == org.shatterfish.api.Tile.WATER
                        && Bestiary.waterBound(knowledge, depth, branch, seen.name())) {
                    seeds.add(new int[]{seen.cell()});
                }
            }
        }
        for (int[] seed : seeds) {
            if (seed[0] >= cells) {
                continue;
            }
            if (swum == null) {
                swum = new boolean[cells];
            }
            if (!swum[seed[0]]) {
                swum[seed[0]] = true;
                queue.add(seed[0]);
            }
        }
        int width = map.width();
        while (!queue.isEmpty()) {
            int cell = queue.poll();
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = cell % width + dx;
                    int ny = cell / width + dy;
                    if ((dx == 0 && dy == 0) || nx < 0 || ny < 0 || nx >= width || ny >= map.height()) {
                        continue;
                    }
                    int next = nx + ny * width;
                    if (!swum[next] && map.tiles().get(next) == org.shatterfish.api.Tile.WATER
                            && map.fog().get(next) != Fog.UNKNOWN) {
                        swum[next] = true;
                        queue.add(next);
                    }
                }
            }
        }
        return swum;
    }

    /** Whether a water-bound enemy could bite a hero on {@code cell}: the cell, or one beside it, is water it swims to. */
    static boolean exposed(MapSection map, int cell, boolean[] swum) {
        int width = map.width();
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                int nx = cell % width + dx;
                int ny = cell / width + dy;
                if (nx >= 0 && ny >= 0 && nx < width && ny < map.height() && swum[nx + ny * width]) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The Choice's reason for a walk out of a piranha's reach, which the Brain counts and avoids the water after. */
    static final String LEAVE_WATER = "retreat: leave water";

    /**
     * The most walks out of a piranha's reach the Policy makes on one floor: past that the Brain shows the Policies no piranha, and the hero has to pass the water (it is
     * the way to the rest of the floor), and a walk back out each time it is bitten only hands the piranhas more bites. An
     * assumption.
     */
    @Heuristic("piranha-leave-budget")
    static final int LEAVES = 1;

    /**
     * The cells beside the water {@code swum} reaches, and the water itself, that the Memory does not already avoid for
     * {@code lasting} waits, as regions of one cell each (issue #219, step 6): walkable, shown, and neither the hero's own cell
     * nor {@code crossed}, the cell a plan has just chosen to Step into through the shore (issue #288; -1 for none). A region
     * set again there would put the hero inside it at the next wait, and the explore Policy's way out would walk it back.
     */
    static List<Memory.Avoid> shore(Observation observation, Memory memory, boolean[] swum, int lasting, int crossed) {
        MapSection map = observation.map();
        int depth = observation.header().depth();
        int branch = observation.header().branch();
        long until = memory.waits() + lasting;
        java.util.Set<Integer> held = new java.util.HashSet<>();
        for (Memory.Avoid region : memory.avoided(depth, branch, memory.waits())) {
            if (region.radius() == 0 && region.until() - memory.waits() >= lasting / 2) {
                held.add(region.cell());
            }
        }
        List<Memory.Avoid> regions = new ArrayList<>();
        for (int cell = 0; cell < swum.length; cell++) {
            if (cell != observation.hero().cell() && cell != crossed && !held.contains(cell) && map.fog().get(cell) != Fog.UNKNOWN
                    && Explore.WALK.contains(map.tiles().get(cell)) && exposed(map, cell, swum)) {
                regions.add(new Memory.Avoid(depth, branch, cell, 0, until));
            }
        }
        return regions;
    }

    /**
     * Out of the reach of the water-bound enemies in view, when the hero stands where one could bite it: the offered Step
     * that starts the shortest walk to a cell that is neither water they swim to nor beside it. A piranha cannot follow onto
     * land and loses a hero it has no water beside (Piranha.java:171-200), so a walk away breaks contact where a fight
     * against three of them, at 20 to 25 hit points apiece, did not (issue #219, step 6). Null when the hero is out of
     * reach already or no such cell is known.
     */
    static RunLog.Choice leaveWater(Observation observation, Memory memory, List<Action> offered, Codex.Knowledge knowledge) {
        boolean[] swum = swum(observation, knowledge);
        MapSection map = observation.map();
        if (swum == null || !exposed(map, observation.hero().cell(), swum) || Memory.count(memory.flights(),
                observation.header().depth() + ":" + observation.header().branch(), Memory.WATER_LEAVES) >= LEAVES) {
            return null;
        }
        Path path = walk(map, Explore.walkable(observation, memory, false), observation.hero().cell(), offered,
                cell -> !exposed(map, cell, swum));
        return path == null ? null : new RunLog.Choice(path.step, Policies.CERTAIN, LEAVE_WATER + " " + path.distance);
    }

    /** The adjacent enemy the hero expects to kill soonest; ties to the lower cell. */
    private RunLog.Choice attack(Observation observation, List<ActorView> adjacent) {
        ActorView best = null;
        double soonest = Double.POSITIVE_INFINITY;
        for (ActorView enemy : adjacent) {
            double turns = turnsToKill(observation, knowledge, enemy);
            if (best == null || turns < soonest || (turns == soonest && enemy.cell() < best.cell())) {
                best = enemy;
                soonest = turns;
            }
        }
        return new RunLog.Choice(new Action.Attack(best.cell()), Policies.CERTAIN, "attack: " + best.name());
    }

    /**
     * How many enemies could engage {@code cell}: its eight neighbours an enemy can stand on (a tile
     * a character walks on, or a cell the screen has never shown, which the Policy cannot rule out).
     */
    static int engage(MapSection map, int cell) {
        int width = map.width();
        int x = cell % width;
        int y = cell / width;
        int open = 0;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                int nx = x + dx;
                int ny = y + dy;
                if ((dx == 0 && dy == 0) || nx < 0 || ny < 0 || nx >= width || ny >= map.height()) {
                    continue;
                }
                int next = nx + ny * width;
                if (map.fog().get(next) == Fog.UNKNOWN || Explore.WALK.contains(map.tiles().get(next))) {
                    open++;
                }
            }
        }
        return open;
    }

    /**
     * The offered Step to the neighbour fewest enemies can engage, when at most two can and fewer than
     * {@code here}; ties go farther from the enemies. Null when there is none.
     */
    private static RunLog.Choice chokepoint(Observation observation, List<Action> offered, List<ActorView> enemies,
                                            int here) {
        MapSection map = observation.map();
        Action.Step best = null;
        int fewest = Math.min(here, 3);
        int farthest = -1;
        for (Action action : offered) {
            if (action instanceof Action.Step step && !transition(map, step.cell())) {
                int engage = engage(map, step.cell());
                int distance = nearest(map, step.cell(), enemies);
                if (engage < fewest || (best != null && engage == fewest && distance > farthest)) {
                    best = step;
                    fewest = engage;
                    farthest = distance;
                }
            }
        }
        return best == null ? null : new RunLog.Choice(best, Policies.CERTAIN, "chokepoint " + fewest);
    }

    /** The offered Step that starts the shortest walk to a cell beside the nearest enemy. */
    static RunLog.Choice approach(Observation observation, Memory memory, List<Action> offered,
                                          List<ActorView> enemies) {
        return approach(observation, memory, offered, enemies, null);
    }

    /** {@link #approach(Observation, Memory, List, List)}, keeping the walk off a piranha's shore when {@code knowledge} is given. */
    static RunLog.Choice approach(Observation observation, Memory memory, List<Action> offered,
                                          List<ActorView> enemies, Codex.Knowledge knowledge) {
        MapSection map = observation.map();
        boolean[] walk = Explore.walkable(observation, memory, false);
        if (knowledge != null) {
            dryShore(observation, memory, walk, knowledge);
        }
        Path path = walk(map, walk, observation.hero().cell(), offered, cell -> nearest(map, cell, enemies) == 1);
        return path == null ? null : new RunLog.Choice(path.step, Policies.CERTAIN, "approach " + path.distance);
    }

    /**
     * Takes the water a piranha swims in, and the cells beside it, out of {@code walk} when the hero stands out of its reach
     * (issue #219, groups): an enemy on the far side of a pool is let come to the hero on land, not fetched through the
     * shore, where the piranhas the Policy no longer sees (the Brain shows none after a first walk out of their reach) bite
     * while the others fight (Piranha.java:171-200: a piranha bites only a hero beside the water it swims in). A hero already
     * in reach keeps its walk, which leads out or on. The water is the screen's and the Memory's sightings of water-bound
     * enemies on this floor, never a cell not shown.
     */
    static void dryShore(Observation observation, Memory memory, boolean[] walk, Codex.Knowledge knowledge) {
        boolean[] swum = swum(observation, memory, knowledge);
        MapSection map = observation.map();
        if (swum == null || exposed(map, observation.hero().cell(), swum)) {
            return;
        }
        for (int cell = 0; cell < walk.length; cell++) {
            if (walk[cell] && exposed(map, cell, swum)) {
                walk[cell] = false;
            }
        }
    }

    /**
     * Away from the enemies: by the regular stairs while the floor is not sealed and has not been fled
     * {@link #FLIGHTS} times, taking them when the hero stands on them and walking there along cells
     * no enemy stands beside, never by a first Step closer to an enemy; else the offered Step that
     * most increases the distance to the nearest enemy, fewer engaging first. Null when nothing gets
     * the hero farther away.
     *
     * <p>The stairs down count only when they do not lead onto a boss floor, where the boss seals the
     * floor behind the hero (Goo.java:134-136, Level.java:657-661), and not while the hero is hurt and
     * the descend Policy is taking it down (story 4.12): it would arrive on the harder floor hurt, the
     * very thing the descend Policy rests beside the exit to avoid. Elsewhere a hurt hero may still flee
     * down: the stairs down are often the only way out of a fight it is losing, and refusing them
     * whenever the hero is hurt measured worse on `smoke` (median turns survived 1,044 to 828, mean
     * deepest floor 2.52 to 2.12, story 4.12's review).
     */
    static RunLog.Choice retreat(Observation observation, Memory memory, List<Action> offered, List<ActorView> enemies,
                                 Codex.Knowledge knowledge) {
        return retreat(observation, memory, offered, enemies, knowledge, Tunables.Vector.REFERENCE);
    }

    /** {@link #retreat(Observation, Memory, List, List, Codex.Knowledge)} deciding by the vector's {@code fight.*} and {@code descend.*} numbers. */
    static RunLog.Choice retreat(Observation observation, Memory memory, List<Action> offered, List<ActorView> enemies,
                                 Codex.Knowledge knowledge, Tunables.Vector tunables) {
        MapSection map = observation.map();
        int hero = observation.hero().cell();
        int from = nearest(map, hero, enemies);
        String floor = observation.header().depth() + ":" + observation.header().branch();
        boolean outpaced = outpaced(observation, knowledge, enemies, tunables);
        if (!observation.header().sealed() && Memory.count(memory.flights(), floor, 0) < tunables.getInt(Tunables.FIGHT_FLIGHTS)) {
            boolean down = down(observation, memory, knowledge, tunables);
            java.util.function.Predicate<TransitionView> stairs = transition -> transition.kind()
                    == TransitionKind.REGULAR_ENTRANCE || (down && transition.kind() == TransitionKind.REGULAR_EXIT);
            for (TransitionView transition : map.transitions()) {
                if (transition.cell() != hero) {
                    continue;
                }
                Action leave = !stairs.test(transition) ? null
                        : transition.kind() == TransitionKind.REGULAR_EXIT ? new Action.Descend() : new Action.Ascend();
                if (leave != null && offered.contains(leave)) {
                    return new RunLog.Choice(leave, Policies.CERTAIN, "retreat: stairs");
                }
            }
            boolean[] walk = Explore.walkable(observation, memory, false);
            for (TransitionView transition : map.transitions()) {
                if (stairs.test(transition) && map.fog().get(transition.cell()) != Fog.UNKNOWN) {
                    walk[transition.cell()] = true;
                }
            }
            for (int cell = 0; cell < walk.length; cell++) {
                if (walk[cell] && nearest(map, cell, enemies) <= 1) {
                    walk[cell] = false;
                }
            }
            List<Action> away = offered.stream().filter(action -> !(action instanceof Action.Step step)
                    || nearest(map, step.cell(), enemies) >= from).toList();
            Path path = walk(map, walk, hero, away, cell -> map.transitions().stream()
                    .anyMatch(t -> t.cell() == cell && stairs.test(t)));
            if (path != null && (!outpaced || path.distance <= tunables.getInt(Tunables.FIGHT_OUTPACED_STAIRS))) {
                return new RunLog.Choice(path.step, Policies.CERTAIN, "retreat: stairs");
            }
        }
        // A walk away from a faster enemy only hands it attacks (docs/brain-rules.md#faster-enemy-no-outrunning):
        // past the stairs next door there is nowhere to go, and the hero fights where it stands.
        if (outpaced) {
            return null;
        }
        // Away, onto a cell the hero may walk on: not a chasm, which jumps, a well, which drinks, an
        // armed trap, or a cell a Step was refused onto.
        boolean[] open = Explore.walkable(observation, memory, false);
        // A sealed floor's retreat cannot break contact, so it is spent a few times, not without end (issue #180).
        if (observation.header().sealed()
                && Memory.count(memory.flights(), floor, Memory.SEALED_RETREATS) >= SEALED_RETREATS) {
            return null;
        }
        Action.Step best = null;
        int farthest = from;
        int fewest = Integer.MAX_VALUE;
        for (Action action : offered) {
            if (action instanceof Action.Step step && step.cell() < open.length && open[step.cell()]
                    && !transition(map, step.cell())) {
                int distance = nearest(map, step.cell(), enemies);
                int engage = engage(map, step.cell());
                if (distance > farthest || (best != null && distance == farthest && engage < fewest)) {
                    best = step;
                    farthest = distance;
                    fewest = engage;
                }
            }
        }
        return best == null ? null : new RunLog.Choice(best, Policies.CERTAIN, "retreat " + farthest);
    }

    /**
     * How near, in cells, an awake faster enemy has to be for the hero to count as outpaced: it closes two cells
     * for each the hero walks, so one this near is on the hero within a few steps. An assumption.
     */
    @Heuristic("outpaced-by-a-fast-enemy")
    static final int OUTPACED_RANGE = 6;

    /**
     * The longest walk to the stairs, in steps, a retreat may make with an awake faster enemy near: a
     * crab gets one attack for two steps of the hero's (docs/brain-rules.md#faster-enemy-no-outrunning), and
     * the stairs are a clean break from a hostile (docs/brain-rules.md#hostiles-stay-on-their-floor), so
     * the stairs next door pay and the stairs across the floor do not. An assumption.
     */
    @Heuristic("outpaced-by-a-fast-enemy")
    static final int OUTPACED_STAIRS = 2;

    /**
     * Whether an enemy in view that is awake (no sleep icon over it) and faster than the hero ({@link Bestiary#fast})
     * is within {@link #OUTPACED_RANGE} of the hero's cell, so that no walk away breaks contact.
     *
     * <p>Two proxies, both assumptions: "awake" is the absence of the drawn sleep icon, so a wanderer that has not
     * noticed the hero counts as a chaser (it can lose the hero by sight, Mob.java:1379-1387, which a walk away
     * would also use, but the Policy does not bet on it); and "faster" is the tag's base speed, so a crippled or
     * hasted enemy, or a hasted hero, is not told apart (the buffs change the speed, Char.java:770-783).
     */
    static boolean outpaced(Observation observation, Codex.Knowledge knowledge, List<ActorView> enemies) {
        return outpaced(observation, knowledge, enemies, Tunables.Vector.REFERENCE);
    }

    /** {@link #outpaced(Observation, Codex.Knowledge, List)} with the vector's {@code fight.outpaced_range}. */
    static boolean outpaced(Observation observation, Codex.Knowledge knowledge, List<ActorView> enemies, Tunables.Vector tunables) {
        MapSection map = observation.map();
        for (ActorView enemy : enemies) {
            if (enemy.emote() != org.shatterfish.api.Emote.SLEEP
                    && Bestiary.fast(knowledge, observation.header().depth(), observation.header().branch(), enemy.name())
                    && chebyshev(map, observation.hero().cell(), enemy.cell()) <= tunables.getInt(Tunables.FIGHT_OUTPACED_RANGE)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a retreat may take the stairs down: not onto a boss floor, and not while the hero is hurt
     * and the descend Policy is taking it down (see {@link #retreat}).
     */
    static boolean down(Observation observation, Memory memory, Codex.Knowledge knowledge) {
        return down(observation, memory, knowledge, Tunables.Vector.REFERENCE);
    }

    /** {@link #down(Observation, Memory, Codex.Knowledge)} with the vector's {@code descend.*} numbers deciding when the floor is left. */
    static boolean down(Observation observation, Memory memory, Codex.Knowledge knowledge, Tunables.Vector tunables) {
        if (Descend.bossNext(observation, knowledge)) {
            return false;
        }
        return observation.hero().hp() >= observation.hero().ht() || Descend.leaving(observation, memory, knowledge, tunables) == null;
    }

    private static boolean transition(MapSection map, int cell) {
        return map.transitions().stream().anyMatch(transition -> transition.cell() == cell);
    }

    /** The Chebyshev distance from {@code cell} to the nearest enemy, or -1 with none. */
    static int nearest(MapSection map, int cell, List<ActorView> enemies) {
        int width = map.width();
        int best = Integer.MAX_VALUE;
        for (ActorView enemy : enemies) {
            best = Math.min(best, Math.max(Math.abs(cell % width - enemy.cell() % width),
                    Math.abs(cell / width - enemy.cell() / width)));
        }
        return best == Integer.MAX_VALUE ? -1 : best;
    }

    private record Path(Action step, int distance) {
    }

    private interface Goal {
        boolean at(int cell);
    }

    /** Breadth-first from the offered Steps over walkable cells to the nearest goal, never through the hero's own cell. */
    private static Path walk(MapSection map, boolean[] walk, int hero, List<Action> offered, Goal goal) {
        int cells = walk.length;
        int[] first = new int[cells];
        int[] distance = new int[cells];
        java.util.Arrays.fill(distance, -1);
        distance[hero] = 0;
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (Action action : offered) {
            if (action instanceof Action.Step step && step.cell() < cells && walk[step.cell()]
                    && distance[step.cell()] < 0) {
                distance[step.cell()] = 1;
                first[step.cell()] = step.cell();
                queue.add(step.cell());
            }
        }
        int width = map.width();
        while (!queue.isEmpty()) {
            int cell = queue.poll();
            if (goal.at(cell)) {
                return new Path(new Action.Step(first[cell]), distance[cell]);
            }
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = cell % width + dx;
                    int ny = cell / width + dy;
                    if ((dx == 0 && dy == 0) || nx < 0 || ny < 0 || nx >= width || ny >= map.height()) {
                        continue;
                    }
                    int next = nx + ny * width;
                    if (walk[next] && distance[next] < 0) {
                        distance[next] = distance[cell] + 1;
                        first[next] = first[cell];
                        queue.add(next);
                    }
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------------ the threat estimate

    /**
     * The chance an attack lands: the attacker rolls uniformly below its accuracy and the defender
     * below its evasion, and the attack lands when the first is at least the second
     * (Char.java:646-678). For accuracy {@code a} and evasion {@code d}: {@code 1 - d/2a} when
     * {@code a >= d}, else {@code a/2d}.
     */
    static double hitChance(int accuracy, int evasion) {
        if (evasion <= 0) {
            return 1;
        }
        if (accuracy <= 0) {
            return 0;
        }
        return accuracy >= evasion ? 1 - evasion / (2.0 * accuracy) : accuracy / (2.0 * evasion);
    }

    /** The hero's accuracy: 10, and one more per level after the first (Hero.java:220, :2084). */
    static int heroAccuracy(HeroSection hero) {
        return 9 + Math.max(1, hero.level());
    }

    /** The hero's evasion: 5, and one more per level after the first (Hero.java:221, :2085). */
    static int heroEvasion(HeroSection hero) {
        return 4 + Math.max(1, hero.level());
    }

    /**
     * The chance of each value of {@code Random.NormalIntRange(min, max)}, which is
     * {@code min + (int)((Float() + Float()) * (max - min + 1) / 2)} (Random.java:138-140): the
     * floor of a triangular variable on [0, n) with n = max - min + 1. Index 0 is {@code min}.
     */
    static double[] normal(int min, int max) {
        int n = Math.max(0, max - min) + 1;
        double[] p = new double[n];
        for (int k = 0; k < n; k++) {
            p[k] = triangular(2.0 * (k + 1) / n) - triangular(2.0 * k / n);
        }
        return p;
    }

    /** The distribution function of the sum of two uniform variables on [0, 1). */
    private static double triangular(double s) {
        if (s <= 0) {
            return 0;
        }
        if (s >= 2) {
            return 1;
        }
        return s <= 1 ? s * s / 2 : 1 - (2 - s) * (2 - s) / 2;
    }

    /**
     * The expected damage of one landed hit: {@code E[max(0, X - Y)]} for X the damage roll,
     * {@code NormalIntRange(damageMin, damageMax)}, and Y the damage-reduction roll,
     * {@code NormalIntRange(drMin, drMax)} (Char.java:390, :486). Exact, not the difference of the
     * means, which understates it whenever the ranges overlap.
     */
    static double landed(int damageMin, int damageMax, int drMin, int drMax) {
        double[] x = normal(damageMin, damageMax);
        double[] y = normal(drMin, drMax);
        double expected = 0;
        for (int i = 0; i < x.length; i++) {
            for (int j = 0; j < y.length; j++) {
                expected += x[i] * y[j] * Math.max(0, (damageMin + i) - (drMin + j));
            }
        }
        return expected;
    }

    /**
     * The measured figures for the item worn in {@code slot}, at the highest measured level not above
     * its visible upgrade: the measured name the shown name contains, longest first, so an enchantment
     * or glyph in the name ("blazing worn shortsword", Weapon.java:411-418; "cloth armor of flow",
     * Armor.java:573-580) still finds its item. A mage's staff shows the name of the wand it holds
     * ("staff of magic missile", MagesStaff.java:338-345), which the Codex measures as the mage's
     * staff. An item worn that the Codex cannot name is taken at the weakest item measured, never as
     * nothing worn. Null with nothing in the slot.
     */
    static Codex.Gear worn(Observation observation, List<Codex.Gear> gear, EquipSlot slot) {
        ItemView item = null;
        for (ItemView candidate : observation.inventory().items()) {
            if (candidate.slot() == slot) {
                item = candidate;
            }
        }
        if (item == null) {
            return null;
        }
        String name = measured(item.name(), gear);
        int level = item.levelKnown() ? Math.max(0, item.visiblyUpgraded()) : 0;
        Codex.Gear best = null;
        Codex.Gear weakest = null;
        for (Codex.Gear entry : gear) {
            if (entry.level() == 0 && (weakest == null || entry.meanPerMille() < weakest.meanPerMille())) {
                weakest = entry;
            }
            if (entry.name().equals(name) && entry.level() <= level && (best == null || entry.level() > best.level())) {
                best = entry;
            }
        }
        return best != null ? best : weakest;
    }

    /**
     * The measured name a shown item name stands for, or null: the measured name it contains as
     * whole words, longest first, so an enchantment or glyph in the name ("blazing worn shortsword",
     * Weapon.java:411-418; "cloth armor of flow", Armor.java:573-580) still finds its item, and the
     * mage's staff for any "staff of <wand>" (MagesStaff.java:338-345). Shared by the fight and equip
     * Policies (story 4.8).
     */
    static String measured(String shown, List<Codex.Gear> gear) {
        // "staff of <wand>" as whole words anywhere in the name: an enchantment or the holy weapon
        // wraps it ("blazing staff of magic missile", MagesStaff.java:341-342; Weapon.java:411-414).
        if (contains(shown, "staff of")) {
            return MAGES_STAFF;
        }
        String name = null;
        for (Codex.Gear entry : gear) {
            if (contains(shown, entry.name()) && (name == null || entry.name().length() > name.length())) {
                name = entry.name();
            }
        }
        return name;
    }

    /** The mage's staff, as the Codex names it (items.properties, MagesStaff). */
    static final String MAGES_STAFF = "mage's staff";

    /** Whether {@code shown} contains {@code name} as whole words. */
    private static boolean contains(String shown, String name) {
        int at = shown.indexOf(name);
        while (at >= 0) {
            boolean start = at == 0 || shown.charAt(at - 1) == ' ';
            int end = at + name.length();
            if (start && (end == shown.length() || shown.charAt(end) == ' ')) {
                return true;
            }
            at = shown.indexOf(name, at + 1);
        }
        return false;
    }

    /** The hero's damage-roll range: the worn weapon's measured range, or bare hands, {@code 1..max(STR-8,1)}. */
    static int[] heroDamage(Observation observation, Codex.Knowledge knowledge) {
        Codex.Gear weapon = worn(observation, knowledge.weapons(), EquipSlot.WEAPON);
        if (weapon != null) {
            return new int[] {weapon.min(), weapon.max()};
        }
        // Bare hands, without a ring of force: Hero.heroDamageIntRange(1, max(STR - 8, 1))
        // (RingOfForce.java:103-106), which is NormalIntRange unless the thirteen-leaf clover
        // alters it (Hero.java:706-712).
        int strength = observation.hero().strength() + observation.hero().strengthBonus();
        return new int[] {1, Math.max(strength - 8, 1)};
    }

    /** The hero's damage-reduction range: the worn armour's measured range, or none. */
    static int[] heroArmour(Observation observation, Codex.Knowledge knowledge) {
        Codex.Gear armour = worn(observation, knowledge.armours(), EquipSlot.ARMOR);
        return armour == null ? new int[] {0, 0} : new int[] {armour.min(), armour.max()};
    }

    /**
     * The figures an enemy the Codex has none for is taken at: pessimistic, and scaled by depth. An
     * assumption, not a Codex fact: hit points 10 + 5 per floor, accuracy 10 + 2 per floor, evasion
     * 3 + 1 per floor, damage 1 to 4 + 2 per floor, damage reduction 0 to 1 + 1 per two floors --
     * above the sewers' own figures (a rat: 8, 8, 2, 1-4, 0-1) at every depth.
     */
    static Codex.Threat assumed(String name, int depth) {
        int d = Math.max(1, depth);
        return new Codex.Threat(name, 10 + 5 * d, 10 + 2 * d, 3 + d, 1, 4 + 2 * d, 0, 1 + d / 2);
    }

    /**
     * The enemy's figures: the Codex's where it read them, and the assumed ones for the rest. An
     * evasion that is the enemy's own rule takes the higher of the Codex's figure and the assumed
     * one. With no Codex entry at all, the assumed figures throughout.
     */
    static Codex.Threat threat(Observation observation, Codex.Knowledge knowledge, ActorView enemy) {
        Codex.Threat guess = assumed(enemy.name(), observation.header().depth());
        Codex.Threat threat = stance(knowledge.threat(enemy.name()), enemy);
        if (threat == null) {
            return guess;
        }
        if (threat.unknown().isEmpty()) {
            return threat;
        }
        boolean attack = threat.unknown().contains("attack");
        boolean damage = threat.unknown().contains("damage");
        boolean dr = threat.unknown().contains("dr");
        int defense = threat.unknown().contains("defense") ? Math.max(threat.defense(), guess.defense()) : threat.defense();
        return new Codex.Threat(threat.name(), threat.ht(), attack ? guess.attack() : threat.attack(), defense,
                damage ? guess.damageMin() : threat.damageMin(), damage ? guess.damageMax() : threat.damageMax(),
                dr ? guess.drMin() : threat.drMin(), dr ? guess.drMax() : threat.drMax());
    }

    /** The name of the Codex form of an enemy at half its health or less (Goo.java:69, 83). */
    static final String ENRAGED = "enraged";

    /**
     * The threat in the state the screen shows the enemy in: an enemy whose Codex entry has an
     * enraged form (Goo) is taken at that form's attack and damage when its health bar is at half
     * or less, rounded up to the bar's pip so that a bar that might be just over half is still
     * taken as enraged (the pessimistic side). The pumped forms are not used: the pump is
     * announced in the log and the hero steps out of its reach first (story 4.13, {@code Goo.dodge}),
     * so a fight is never weighed as taking one; this is a known optimism for a hero that cannot step
     * out. The pessimism above holds for an enemy in view: a remembered enemy out of view is held at
     * a full bar ({@code Memory}), so is weighed calm. Anything else is returned as it was.
     */
    static Codex.Threat stance(Codex.Threat threat, ActorView enemy) {
        if (threat == null) {
            return null;
        }
        Codex.Form enraged = threat.form(ENRAGED);
        if (enraged == null || 2 * enemy.healthPips() > ObservationCodec.MAX_HEALTH_PIPS + 1) {
            return threat;
        }
        return new Codex.Threat(threat.name(), threat.ht(), enraged.attack(), threat.defense(), enraged.damageMin(),
                enraged.damageMax(), threat.drMin(), threat.drMax(), threat.unknown(), threat.forms());
    }

    /** The enemy's hit points as its health bar shows them, rounded up. */
    static double health(Codex.Threat threat, ActorView enemy) {
        return Math.ceil((double) threat.ht() * enemy.healthPips() / ObservationCodec.MAX_HEALTH_PIPS);
    }

    /** Turns the hero expects to need to kill {@code enemy}; infinite when it cannot hurt it. */
    static double turnsToKill(Observation observation, Codex.Knowledge knowledge, ActorView enemy) {
        Codex.Threat threat = threat(observation, knowledge, enemy);
        int[] damage = heroDamage(observation, knowledge);
        double perTurn = hitChance(heroAccuracy(observation.hero()), threat.defense())
                * landed(damage[0], damage[1], threat.drMin(), threat.drMax());
        return perTurn <= 0 ? Double.POSITIVE_INFINITY : health(threat, enemy) / perTurn;
    }

    /**
     * Whether the hero's next blow kills {@code enemy} this turn (issue #408): even the weakest landed
     * hit, after the most the enemy's armour can take off it, is as much as the hit points its health
     * bar shows, and the blow lands at least as often as not.
     */
    static boolean dies(Observation observation, Codex.Knowledge knowledge, ActorView enemy) {
        Codex.Threat threat = threat(observation, knowledge, enemy);
        int[] damage = heroDamage(observation, knowledge);
        return hitChance(heroAccuracy(observation.hero()), threat.defense()) >= 0.5
                && damage[0] - threat.drMax() >= health(threat, enemy);
    }

    /** What {@code threat} is expected to take from the hero per turn. */
    static double enemyDamage(Observation observation, Codex.Knowledge knowledge, Codex.Threat threat) {
        int[] armour = heroArmour(observation, knowledge);
        return hitChance(threat.attack(), heroEvasion(observation.hero()))
                * landed(threat.damageMin(), threat.damageMax(), armour[0], armour[1]);
    }

    /**
     * Whether fighting is favourable: not while the hero's health is low (the status pane's warning,
     * {@link Safety}), and otherwise when the damage the hero expects to take while killing the enemy
     * it would kill soonest, from the enemies that could engage it at once, is under
     * {@link #MARGIN_PER_MILLE} of its hit points.
     *
     * <p>Assumptions, each a simplification rather than a Codex fact: every attack takes one turn on
     * both sides; the hero's accuracy and evasion are its level's, without the weapon's accuracy
     * factor, the armour's evasion factor, rings or talents; the weapon's measured range stands for
     * the hero's roll; special attacks, ranged attacks and speed are not modelled.
     */
    static boolean favourable(Observation observation, Codex.Knowledge knowledge, List<ActorView> enemies) {
        return favourable(observation, knowledge, enemies, Tunables.Vector.REFERENCE);
    }

    /** {@link #favourable(Observation, Codex.Knowledge, List)} with the margin the vector's {@code fight.margin_per_mille} says. */
    static boolean favourable(Observation observation, Codex.Knowledge knowledge, List<ActorView> enemies, Tunables.Vector tunables) {
        HeroSection hero = observation.hero();
        if (1000L * hero.hp() < 334L * hero.ht()) {
            return false;
        }
        MapSection map = observation.map();
        double soonest = Double.POSITIVE_INFINITY;
        List<Double> incoming = new ArrayList<>();
        for (ActorView enemy : enemies) {
            soonest = Math.min(soonest, turnsToKill(observation, knowledge, enemy));
            incoming.add(enemyDamage(observation, knowledge, threat(observation, knowledge, enemy)));
        }
        if (soonest == Double.POSITIVE_INFINITY) {
            return false;
        }
        incoming.sort((a, b) -> Double.compare(b, a));
        int engaging = Math.min(incoming.size(), Math.max(1, engage(map, hero.cell())));
        double perTurn = 0;
        for (int i = 0; i < engaging; i++) {
            perTurn += incoming.get(i);
        }
        return soonest * perTurn * 1000 < (double) hero.hp() * tunables.getInt(Tunables.FIGHT_MARGIN);
    }
}
