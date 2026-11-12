package org.shatterfish.brain;

import org.shatterfish.api.Heuristic;
import org.shatterfish.api.Playbook;

import org.shatterfish.api.Action;
import org.shatterfish.api.Belief;
import org.shatterfish.api.Codex;
import org.shatterfish.api.Observation;
import org.shatterfish.api.RunLog;
import org.shatterfish.api.Weights;

import java.util.ArrayList;
import java.util.List;

/**
 * The Brain (story 4.1, FR-27, FR-28): a pure function of what it has seen.
 *
 * <p>At every Input wait the caller hands it the Observation and the Belief it returned last time.
 * {@link #update} folds the Observation into the Belief; {@link #decide} arbitrates the Policies,
 * in priority order, from scratch. Nothing about the Brain's own previous Decision survives the wait
 * except through the Belief, and the Belief holds what was seen, not what was intended -- so when a
 * human takes a turn, or the executor refuses an Action, the next Decision is computed from the
 * Observation the game actually produced.
 *
 * <p>It reads nothing but its arguments and what it was built with: the Codex's knowledge and the
 * Evaluation's weights, which its caller read from disk (the Brain cannot open a file), and a seed,
 * from which its randomness is arithmetic ({@link Stream}).
 */
public final class Brain {

    /**
     * What a wait produced: the Action, the Decision behind it, the map cells it points at (story
     * 4.4), and, when there is no Action, why.
     */
    public record Decided(Action action, RunLog.Decision decision, List<Integer> highlights, String why) {

        public Decided {
            highlights = List.copyOf(highlights);
        }
    }

    /**
     * How the Brain fights (story 6.1): the 4.x fight Policy alone, or the one-ply expectimax over the
     * Codex's tables above it, which takes the wait when an enemy is engaged and leaves the rest
     * (approach, chase, the Goo fight) to the fight Policy beneath it.
     */
    public enum Model {
        /** The 4.x Policies, as every Brain has been until story 6.1. */
        BASELINE,
        /** The one-ply expectimax (ADR-0010 option 2) ahead of the fight Policy. */
        ONE_PLY,
        /**
         * The 4.x Policies with a determinized look-ahead ahead of the fight Policy (story 10.24, ADR-0025): in an engaged
         * fight it rolls its candidates out through the {@link org.shatterfish.api.Lookahead} it is lent, and leaves the
         * wait to the fight Policy when it is lent none.
         */
        SEARCH
    }

    private final Codex.Knowledge knowledge;
    private final Evaluation evaluation;
    private final long seed;
    private final Model model;
    private final List<Policy> policies;
    private final Pickup pickup;
    private final TestItem testItem;
    private final Playbook playbook;
    private final org.shatterfish.api.SearchPlan plan;
    /** The look-ahead lent for the wait being decided, or null (story 10.24); the search Policy reads it, nothing else does. */
    private final org.shatterfish.api.Lookahead[] lent = new org.shatterfish.api.Lookahead[1];

    /** The Policies, highest priority first, fighting by {@code knowledge} and scoring by {@code evaluation}. */
    private static List<Policy> policies(Codex.Knowledge knowledge, Evaluation evaluation, Model model, Playbook playbook,
                                         org.shatterfish.api.SearchPlan plan, long seed, java.util.function.Supplier<org.shatterfish.api.Lookahead> lent) {
        List<Policy> policies = new ArrayList<>(List.of(Policies.answerPrompt(knowledge, playbook.tunables()), new Escape(knowledge, playbook), new Heal(knowledge, playbook.bosses().goo(), playbook.bosses().tengu(), playbook.tunables()), new Douse(knowledge), new Zap(knowledge, playbook), new Pack(knowledge, playbook.tunables()),
                new Shoot(knowledge, playbook.tunables()), new Ranged(knowledge, playbook.tunables())));
        if (model == Model.ONE_PLY) {
            policies.add(new OnePly(knowledge, playbook.bosses().goo(), playbook.tunables()));
        }
        if (model == Model.SEARCH) {
            policies.add(new FightSearch(knowledge, evaluation.weights(), playbook, plan, seed, lent));
        }
        policies.addAll(List.of(new Fight(knowledge, playbook.bosses().goo(), playbook.bosses().tengu(), playbook.tunables()), new Eat(knowledge),
                new TestItem(knowledge, playbook), new Pickup(evaluation, knowledge, playbook.tunables()),
                new Chests(evaluation, knowledge, playbook.tunables()), new Buy(knowledge, playbook.tunables()),
                new Equip(evaluation, knowledge), new Tengu(knowledge, playbook.bosses().tengu()),
                new Descend(knowledge, playbook.bosses(), playbook.tunables()),
                new Explore(knowledge, playbook.tunables()), new Plunge(knowledge, playbook.tunables()),
                Policies.fallback(evaluation, playbook.tunables())));
        return List.copyOf(policies);
    }

    /**
     * What decides this Brain's behaviour besides its code and its seed: the Policies in priority
     * order, the version of the memory it carries, and the weights it scores by (story 4.5). The
     * rig hashes it into the log header, so two weight sets are two configurations.
     */
    public static String configuration(Weights weights) {
        return configuration(weights, Model.BASELINE);
    }

    /** {@link #configuration(Weights)} of the Brain that fights by {@code model} (story 6.1). */
    public static String configuration(Weights weights, Model model) {
        return configuration(weights, Playbook.reference(PLAYBOOK_NAME), model);
    }

    /**
     * {@link #configuration(Weights, Model)} of the Brain that plays by {@code playbook} (story 7.2):
     * the Playbook's canonical text, name and version included, joins the weights in what the rig
     * hashes, so two Playbooks are two configurations and a log header says which one was played.
     */
    public static String configuration(Weights weights, Playbook playbook, Model model) {
        return configuration(weights, playbook, model, org.shatterfish.api.SearchPlan.REFERENCE);
    }

    /**
     * {@link #configuration(Weights, Playbook, Model)} of a Brain that searches by {@code plan} (story 10.24): the plan's
     * canonical text joins what is hashed for the Model that searches, and for no other, so every other configuration is
     * the string it was.
     */
    public static String configuration(Weights weights, Playbook playbook, Model model, org.shatterfish.api.SearchPlan plan) {
        // A weight set the Evaluation would refuse is no configuration at all.
        new Evaluation(weights);
        return "policies=" + String.join(",", policyNames(model))
                + ";memory=" + Memory.VERSION + ";weights=" + weights.canonical() + ";playbook=" + playbook.canonical()
                + (model == Model.SEARCH ? ";search=" + plan.canonical() : "");
    }

    /** The name the reference Playbook carries when its caller gave none: the 4.x Brain's. */
    private static final String PLAYBOOK_NAME = "shatterfish";

    /** The 4.x Brain: {@link #Brain(Codex.Knowledge, Weights, long, Model)} with {@link Model#BASELINE}. */
    public Brain(Codex.Knowledge knowledge, Weights weights, long seed) {
        this(knowledge, weights, seed, Model.BASELINE);
    }

    /**
     * @param knowledge the Codex's general game knowledge, read by the caller (story 4.2); for
     *                  {@link Model#ONE_PLY} it must carry the hit table
     * @param weights   the Evaluation's weights, read by the caller (story 4.5)
     * @param seed      the seed of the Brain's stream, from the caller
     * @param model     how the Brain fights (story 6.1)
     */
    public Brain(Codex.Knowledge knowledge, Weights weights, long seed, Model model) {
        this(knowledge, weights, Playbook.reference(PLAYBOOK_NAME), seed, model);
    }

    /**
     * @param playbook  the strategy thresholds and choices, read by the caller (story 7.2)
     */
    public Brain(Codex.Knowledge knowledge, Weights weights, Playbook playbook, long seed, Model model) {
        this(knowledge, weights, playbook, seed, model, org.shatterfish.api.SearchPlan.REFERENCE);
    }

    /**
     * @param plan      the numbers a {@link Model#SEARCH} Brain searches by (story 10.24); no other Model reads it
     */
    public Brain(Codex.Knowledge knowledge, Weights weights, Playbook playbook, long seed, Model model,
                 org.shatterfish.api.SearchPlan plan) {
        if (knowledge == null) {
            throw new IllegalArgumentException("a Brain is built on a Codex its caller read");
        }
        this.knowledge = knowledge;
        this.evaluation = new Evaluation(weights);
        this.seed = seed;
        this.model = model;
        this.playbook = java.util.Objects.requireNonNull(playbook, "a Brain is built on a Playbook its caller read");
        this.plan = java.util.Objects.requireNonNull(plan, "a Brain is built on a search plan (the reference one if it does not search)");
        this.policies = policies(knowledge, evaluation, model, playbook, plan, seed, () -> lent[0]);
        this.pickup = new Pickup(evaluation, knowledge, playbook.tunables());
        this.testItem = new TestItem(knowledge, playbook);
    }

    /** The Playbook this Brain plays by. */
    public Playbook playbook() {
        return playbook;
    }

    /** The weights this Brain scores by. */
    public Weights weights() {
        return evaluation.weights();
    }

    /** The seed of this Brain's stream, as its caller gave it. */
    public long seed() {
        return seed;
    }

    /** The Codex this Brain was built on. */
    public Codex.Manifest codex() {
        return knowledge.manifest();
    }

    /** The general game knowledge this Brain was built on, as its caller read it (an immutable {@code api} value). */
    public Codex.Knowledge knowledge() {
        return knowledge;
    }

    /**
     * The screen the Policies are shown (issue #219, step 6): the one handed in, less the water-bound enemies when the hero
     * has already walked out of a piranha's reach {@link Fight#LEAVES} times on this floor and stands where one could bite it.
     * The way on leads past the water, so the hero goes on past it as a hero does who has seen there is no other way: it
     * neither fights nor flees what it cannot outfight or avoid, and a walk back out at each bite only hands the piranhas
     * more of them. Only ever fewer things are shown, never more.
     */
    Observation seen(Observation observation, Belief belief) {
        if (belief == null) {
            return observation;
        }
        Memory memory = Memory.of(belief);
        if (Memory.count(memory.flights(), observation.header().depth() + ":" + observation.header().branch(),
                Memory.WATER_LEAVES) < Fight.LEAVES) {
            return observation;
        }
        boolean[] swum = Fight.swum(observation, knowledge);
        if (swum == null || !Fight.exposed(observation.map(), observation.hero().cell(), swum)) {
            return observation;
        }
        int depth = observation.header().depth();
        int branch = observation.header().branch();
        List<org.shatterfish.api.ActorView> kept = observation.actors().actors().stream()
                .filter(actor -> actor.alignment() != org.shatterfish.api.Alignment.ENEMY
                        || !Bestiary.waterBound(knowledge, depth, branch, actor.name())).toList();
        return new Observation(observation.header(), observation.map(), new org.shatterfish.api.ActorsSection(kept),
                observation.hero(), observation.inventory(), observation.journal(), observation.log(),
                observation.actions(), observation.prompt());
    }

    /** What this Brain believes at {@code observation}, holding {@code belief} (the one {@link #update} returned for it). */
    public Beliefs beliefs(Observation raw, Belief belief) {
        Observation observation = seen(raw, belief);
        return Beliefs.view(Memory.of(belief), observation, knowledge, playbook.tunables());
    }

    /**
     * Every Safety flag a Decision can carry, by label (story 4.4): what the Brain's Rules index has
     * to account for, alongside the Policies.
     */
    public static List<String> safetyFlags() {
        return Safety.ALL;
    }

    /**
     * The enemies the fight Policy treats as scenery, by the name the screen shows (story 4.7), as
     * {@code knowledge}'s bestiary tags them. Each entry is asked on its own first depth, so for a name
     * shared by several classes the answer is not what {@code Knowledge.tactics} picks in play; use
     * {@link #bestiaryAnswers} for that. Only tests call this.
     */
    public static java.util.Set<String> passiveEnemies(Codex.Knowledge knowledge) {
        java.util.Set<String> names = new java.util.TreeSet<>();
        for (Codex.Tactics tactics : knowledge.bestiary()) {
            int depth = tactics.depths().isEmpty() ? 0 : tactics.depths().get(0);
            if (Bestiary.passive(knowledge, depth, 0, tactics.name())) {
                names.add(tactics.name());
            }
        }
        return names;
    }

    /**
     * What the Brain asks the bestiary of an enemy named {@code name} on {@code depth} of {@code branch}
     * ({@code Bestiary}): whether it is passive until provoked, whether it threatens from where it
     * stands or flies, and whether it never walks, as {@code passive/atRange/immobile}. For the rig's
     * test that the classes sharing a name answer alike.
     */
    public static String bestiaryAnswers(Codex.Knowledge knowledge, int depth, int branch, String name) {
        return Bestiary.passive(knowledge, depth, branch, name) + "/" + Bestiary.atRange(knowledge, depth, branch, name)
                + "/" + Bestiary.immobile(knowledge, depth, branch, name);
    }

    /** The name under which the Codex measures the mage's staff, whatever wand it holds (story 4.7). */
    public static String magesStaff() {
        return Fight.MAGES_STAFF;
    }

    /** The foods the eat Policy knows, by the name the inventory shows, and their energy (story 4.9). */
    public static java.util.Map<String, Integer> foods() {
        return Eat.ENERGY;
    }

    /** The foods the Codex names that the eat Policy never eats (story 4.9). */
    public static java.util.Set<String> uneaten() {
        return Eat.UNEATEN;
    }

    /** The names of the Policies every Brain arbitrates, highest priority first. */
    public static List<String> policyNames() {
        return policyNames(Model.BASELINE);
    }

    /** The names of the Policies a Brain that fights by {@code model} arbitrates, highest priority first. */
    public static List<String> policyNames(Model model) {
        List<String> names = new ArrayList<>(List.of(Policies.ANSWER_PROMPT, Escape.NAME, Heal.NAME, Douse.NAME, Zap.NAME, Pack.NAME, Shoot.NAME, Ranged.NAME));
        if (model == Model.ONE_PLY) {
            names.add(OnePly.NAME);
        }
        if (model == Model.SEARCH) {
            names.add(FightSearch.NAME);
        }
        names.addAll(List.of(Fight.NAME, Eat.NAME, TestItem.NAME, Pickup.NAME,
                Chests.NAME, Buy.NAME, Equip.NAME, Tengu.NAME, Descend.NAME, Explore.NAME, Plunge.NAME, Policies.FALLBACK));
        return List.copyOf(names);
    }

    /** How this Brain fights. */
    public Model model() {
        return model;
    }

    /** The numbers this Brain searches by; read by a {@link Model#SEARCH} Brain only. */
    public org.shatterfish.api.SearchPlan searchPlan() {
        return plan;
    }

    /**
     * Lends this Brain a look-ahead for the wait it decides next, or takes it back with null (story 10.24). A Brain that is
     * lent none decides by its rules, so what a search Brain does is a function of the Observation, its Belief, its seed and
     * what the look-ahead returns, which is Observations.
     */
    public void lend(org.shatterfish.api.Lookahead lookahead) {
        this.lent[0] = lookahead;
    }

    /** Whether {@code decision} is a fight Policy's: the 4.x one or the one-ply model's. */
    private static boolean fighting(RunLog.Decision decision) {
        return decision != null && (Fight.NAME.equals(decision.policy()) || OnePly.NAME.equals(decision.policy())
                || FightSearch.NAME.equals(decision.policy()));
    }

    /** The Policies, highest priority first, by name. */
    public List<String> policies() {
        return policies.stream().map(Policy::name).toList();
    }

    /** How many waits a region the fight Policy retreated from stays avoided. */
    @Heuristic(Heuristic.UNLINKED)
    static final int AVOID_WAITS = 40;

    /** The widest a region the fight Policy retreated from reaches, in cells from where the enemy stood. */
    @Heuristic(Heuristic.UNLINKED)
    static final int AVOID_RADIUS = 5;

    /** The kinds of Action whose window, once left, is shunned on the floor (story 4.11). */
    static final java.util.Set<String> OPENERS = java.util.Set.of("Interact", "Buy", "UseItem", "UseItemOn",
            "UseItemAt");

    /**
     * The Belief after this Brain hands over {@code decided} on {@code observation} (stories 4.7, 4.9): the
     * kind of the Action, which the next {@link #update} reads to know what a still hero means, and,
     * when the fight Policy retreated, the region around the nearest enemy, which the explore Policy
     * keeps out of for {@link #AVOID_WAITS} waits so it does not walk straight back into view. The
     * region reaches one past where the enemy was seen from; and, when the heal Policy handed over a
     * drink, the wait it did; and, when the descend Policy handed over a rest, one more rest on this
     * floor. Nothing here assumes the Action is applied.
     *
     * <p>Story 4.11 adds the windows: the Action itself and the item it was used on, which the next
     * screen reads to tell the window a read opened from one the game chained after it; and, when the
     * prompt Policy leaves a shop, a guess or a spell list, the Action that opened it, shunned on this
     * floor so the Brain does not reopen it (a window left takes no time, so reopening it forever
     * would pass none either). Only an Action that can open such a window is shunned
     * ({@link #OPENERS}): a talk with the shopkeeper, a purchase, an item's use. A Step onto an item
     * for sale opens the trade window too, but the hero has moved by then and shunning a Step could
     * wall off a floor; and the opener is the Brain's own last Action, so a window a person opened
     * over the Brain's turn would otherwise shun whatever the Brain did before it.
     *
     * <p>Issue #174 adds three: a retreat by the stairs sets a region too; a Step the explore or the
     * descend Policy hands over into a region lifts it, since they plan through one only when there is
     * no way around; and an approach records where its enemy stands, the fight Policy's chase.
     */
    public Belief handed(Observation raw, Belief belief, Decided decided) {
        Observation observation = seen(raw, belief);
        Memory before = Memory.of(belief);
        // A search is judged by the screen it is issued on (issue #229), not by the one after it.
        String kind = decided.action() instanceof Action.Search && !Explore.searchReaches(observation)
                ? Beliefs.SEARCH_SHORT : Beliefs.kind(decided.action());
        Memory memory = before.handed(kind,
                decided.action() instanceof Action.Step step ? step.cell() : -1);
        RunLog.Decision decision = decided.decision();
        Memory.Windows windows = memory.windows();
        java.util.List<Memory.Shun> shunned = windows.shunned();
        if (decided.action() instanceof Action.DismissPrompt && decision != null
                && decision.chosen().why().startsWith(Answers.LEAVE) && !windows.opener().isEmpty()
                && OPENERS.contains(windows.opener().substring(0, Math.max(0, windows.opener().indexOf('['))))) {
            Memory.Shun shun = new Memory.Shun(observation.header().depth(), observation.header().branch(),
                    windows.opener());
            if (!shunned.contains(shun)) {
                shunned = new ArrayList<>(shunned);
                shunned.add(shun);
                while (shunned.size() > Memory.Windows.SHUNNED) {
                    shunned.remove(0);
                }
            }
        }
        // A purchase the prompt Policy pressed (story 10.53): the heap's cell is shunned for the floor under a name
        // no Action carries, so a purchase the game refuses silently is not tried again from the same cell.
        if (decision != null && Policies.ANSWER_PROMPT.equals(decision.policy()) && decided.action() instanceof Action.AnswerPrompt
                && decision.chosen().why().startsWith(Buy.BUY)) {
            Memory.Shun bought = new Memory.Shun(observation.header().depth(), observation.header().branch(),
                    Buy.BOUGHT + "[" + observation.hero().cell() + "]");
            if (!shunned.contains(bought)) {
                shunned = new ArrayList<>(shunned);
                shunned.add(bought);
                while (shunned.size() > Memory.Windows.SHUNNED) {
                    shunned.remove(0);
                }
            }
        }
        // The item a read went onto is kept while the Brain answers the windows it opened, so the
        // upgrade window chained after it can still name the item.
        String target = decided.action() instanceof Action.UseItemOn on ? on.target().name()
                : decided.action() instanceof Action.AnswerPrompt || decided.action() instanceof Action.DismissPrompt
                ? windows.target() : "";
        // So is whether it was the worn armour, by its slot on this screen (story 4.13).
        boolean worn = decided.action() instanceof Action.UseItemOn on ? TestItem.worn(observation, on.target(), playbook.upgrade(observation.header().heroClass()))
                : (decided.action() instanceof Action.AnswerPrompt || decided.action() instanceof Action.DismissPrompt)
                && windows.worn();
        memory = memory.windowing(new Memory.Windows(decided.action() == null ? "" : decided.action().toString(),
                target, worn, windows.opener(), shunned));
        // A drink the heal Policy handed over (story 4.9): the heal lands over the next turns with no
        // buff icon, and the floating heal text the game shows is not in the Observation, so the heal
        // Policy counts the waits since.
        if (decision != null && Heal.NAME.equals(decision.policy())) {
            memory = memory.drinking();
        }
        // A test handed over (story 4.10): which appearance, how many were held, and the Step's cell
        // when it walks to a testing cell, so the next screen can tell a test the game refused.
        if (decision != null && TestItem.NAME.equals(decision.policy())) {
            Memory.Trial trial = testItem.trial(observation, before, decided.action());
            memory = memory.trying(trial, trial.step() < 0 && !trial.label().isEmpty()
                    ? SafeTest.refuge(observation, observation.hero().cell()) : -1);
        }
        // A rest the descend Policy handed over before going down (story 4.12), counted toward its bound.
        if (decision != null && (Descend.NAME.equals(decision.policy()) || Tengu.NAME.equals(decision.policy()))
                && decided.action() instanceof Action.Rest) {
            memory = memory.resting();
        }
        int depth = observation.header().depth();
        int branch = observation.header().branch();
        // A throw the ranged Policy handed over (issue #412): the cell it was aimed at is where the missile
        // lands, hit or miss (MissileWeapon.java:424, :428-431), so the next screen can tell it from other heaps.
        if (decision != null && Ranged.NAME.equals(decision.policy()) && decided.action() instanceof Action.UseItemAt at
                && Ranged.THROW.equals(at.action())) {
            memory = memory.thrown(new Memory.Spot(depth, branch, at.cell()));
        }
        // An Unlock the descend Policy handed over at a locked exit (issue #163's fairness review),
        // recorded whether or not it succeeds: once it does the exit is no longer LOCKED_EXIT and
        // Descend never consults this again for it, so recording every try costs nothing and a
        // refusal is never walked back into on its own.
        if (decision != null && Descend.NAME.equals(decision.policy()) && decided.action() instanceof Action.Unlock unlock) {
            memory = memory.unlockRefused(new Memory.Spot(depth, branch, unlock.cell()));
        }
        // The chase (issue #174): an approach records the enemy it goes for, where the screen shows it; a
        // chase keeps it; anything else the fight Policy hands over -- an attack, a retreat, a hold -- ends it.
        if (fighting(decision)) {
            String why = decision.chosen().why();
            if (why.startsWith("approach ") && Fight.quarry(observation, knowledge) >= 0) {
                memory = memory.chasing(new Memory.Spot(depth, branch, Fight.quarry(observation, knowledge)), memory.waits());
            } else if (!why.startsWith("chase ")) {
                memory = memory.chasing(Memory.Spot.NOWHERE, -1);
            }
        }
        // A Step into a region the fight Policy retreated from, handed over by the explore, the descend or
        // (issue #182) the pick-up Policy, which plan around the regions and through one only when no way
        // around is left (issue #174): the region is crossed, and lifted. Explore's own way out of a region
        // ("away") is no crossing.
        // The cell such a Step enters (issue #288), whether or not a region covered it: the shore set below does not cover it again
        // this wait, or the hero would stand inside a region it just chose to cross and "away" would walk it back out.
        int crossed = -1;
        if (decision != null && (Explore.NAME.equals(decision.policy()) || Descend.NAME.equals(decision.policy())
                || Pickup.NAME.equals(decision.policy()))
                && decided.action() instanceof Action.Step step && !decision.chosen().why().startsWith("away ")) {
            memory = memory.lifting(depth, branch, step.cell(), observation.map().width());
            crossed = step.cell();
        }
        // Water a piranha swims in (issue #219, step 6): the cells beside it, and the water itself, are avoided as a
        // region of one cell each, which the plans walk around and through only when no way around is left; a walk
        // away from the water is counted, so that it is made twice on a floor and no more.
        if (fighting(decision) && decision.chosen().why().startsWith(Fight.LEAVE_WATER)) {
            memory = memory.leftWater(depth + ":" + branch);
        }
        boolean[] swum = Fight.swum(observation, memory, knowledge);
        if (swum != null) {
            memory = memory.avoidingAll(Fight.shore(observation, memory, swum, playbook.tunables().getInt(org.shatterfish.api.Tunables.BRAIN_AVOID_WAITS), crossed));
        }
        // A retreat, by the stairs or away (issue #174 added the stairs: an enemy that drops out of view
        // one Step toward them let the explore Policy walk straight back, with no region to keep it out).
        if (fighting(decision) && decision.chosen().why().startsWith("retreat")) {
            java.util.List<org.shatterfish.api.ActorView> enemies = Fight.enemies(observation, knowledge);
            int hero = observation.hero().cell();
            int width = observation.map().width();
            org.shatterfish.api.ActorView nearest = null;
            int best = Integer.MAX_VALUE;
            for (org.shatterfish.api.ActorView enemy : enemies) {
                int distance = Math.max(Math.abs(hero % width - enemy.cell() % width),
                        Math.abs(hero / width - enemy.cell() / width));
                if (distance < best) {
                    best = distance;
                    nearest = enemy;
                }
            }
            if (observation.header().sealed()) {
                memory = memory.retreatedSealed(depth + ":" + branch);
            }
            if (nearest != null) {
                memory = memory.avoiding(new Memory.Avoid(observation.header().depth(), observation.header().branch(),
                        nearest.cell(), Math.min(playbook.tunables().getInt(org.shatterfish.api.Tunables.BRAIN_AVOID_RADIUS), best + 1),
                        memory.waits() + playbook.tunables().getInt(org.shatterfish.api.Tunables.BRAIN_AVOID_WAITS)));
            }
        }
        return memory.belief();
    }

    /** The Belief after seeing {@code observation}, given the Belief before it (null at the start). */
    public Belief update(Observation raw, Belief belief) {
        Observation observation = seen(raw, belief);
        // Where the pick-up Policy's plan goes on this screen (story 4.8): computed from the screen
        // and the memory, so the next screen can tell a refused pick-up or Step from a wait spent
        // otherwise.
        Memory memory = Beliefs.fold(Memory.of(belief), observation, knowledge, playbook);
        // The test-item Policy ranks above pick-up (story 4.10): when it plans on this screen, pick-up
        // does not take the wait, and its plan is no plan.
        Memory.Aim aim = testItem.plan(observation, memory, observation.actions().actions()) != null
                ? Memory.Aim.NONE : pickup.aim(observation, memory);
        return memory.aiming(aim).belief();
    }

    /**
     * The Actions the screen offers less those whose window the Brain left on this floor (story 4.11),
     * unless that would leave none; under a Prompt, all of them, since its answers are all there is.
     */
    static List<Action> unshunned(Observation observation, Memory memory) {
        List<Action> offered = observation.actions().actions();
        if (observation.header().prompt() != org.shatterfish.api.PromptKind.NONE
                || memory.windows().shunned().isEmpty()) {
            return offered;
        }
        int depth = observation.header().depth();
        int branch = observation.header().branch();
        List<Action> kept = offered.stream()
                .filter(action -> !memory.windows().shuns(depth, branch, action.toString())).toList();
        return kept.isEmpty() ? offered : kept;
    }

    /**
     * The Decision for {@code observation} under {@code belief}: the first Policy, in priority order,
     * that enters and ranks a Choice takes the wait with its best one. Up to three alternatives are
     * recorded, distinct Actions all: the taking Policy's own next ranks first, then what later
     * Policies would have done (story 4.4). The Decision carries the screen's Safety flags, and
     * the Decided the cells the chosen Action points at.
     */
    public Decided decide(Observation raw, Belief belief) {
        Observation observation = seen(raw, belief);
        Memory memory = Memory.of(belief);
        List<Action> offered = unshunned(observation, memory);
        // A rooted hero's Steps and stairs are refused with no time spent, so they are no choice at all
        // until the roots wear off (story 4.12, Explore.rooted); nor, on a calm screen, a dizzy hero's,
        // which go where the vertigo sends them (story 4.13, Explore.dizzy) -- unless the hero stands in
        // fire or gas, where a Step anywhere beats staying put.
        if (Explore.rooted(observation) || Explore.dizzy(observation, knowledge) && !TestItem.inHarm(observation)) {
            offered = offered.stream().filter(action -> !(action instanceof Action.Step
                    || action instanceof Action.Descend || action instanceof Action.Ascend)).toList();
        }
        // The stairs up from the prison boss floor lead back to depth 9, not to a way down, and nothing lives
        // on the floor to flee from before the seal: no Policy is offered them (story 10.18, Tengu.holds).
        if (Tengu.holds(observation, knowledge)) {
            offered = offered.stream().filter(action -> !(action instanceof Action.Ascend)).toList();
        }
        // A Step onto a chasm asks whether to jump, and a jump is a fall with its damage and the floor
        // left unfinished; no Policy means one, so none is offered one (issue #170, Explore.chasm). The
        // fight Policy's chokepoint and retreat pick among the offered Steps without a plan's walkable
        // cells, and a chasm, which no enemy stands on, looked like the best chokepoint there was.
        List<Action> chasmSteps = offered.stream().filter(action -> action instanceof Action.Step step
                && Explore.chasm(observation, step.cell())).toList();
        offered = offered.stream().filter(action -> !(action instanceof Action.Step step
                && Explore.chasm(observation, step.cell()))).toList();
        // Shop stock and the shopkeeper (story 10.53): a Step onto a heap for sale, a click on one or on the
        // shopkeeper opens the trade window or, for a stack, takes it (stealing: the shopkeeper flees with the
        // stock, Shopkeeper.java:93-193). Only the buy Policy is offered them, so the fallback's draw cannot
        // walk onto stock again and again, and nothing talks to or strikes the shopkeeper.
        List<Action> stock = observation.header().prompt() != org.shatterfish.api.PromptKind.NONE ? List.of()
                : offered.stream().filter(action -> Buy.stock(observation, action) || Buy.shopkeeper(observation, action)).toList();
        if (!stock.isEmpty()) {
            offered = offered.stream().filter(action -> !stock.contains(action)).toList();
        }
        // Back and forth between two cells for Memory.BOUNCES waits: the Step back is withheld from
        // every Policy for this wait, so two Policies that undo each other's Step stop (story 4.13); the fold
        // has blocked its cell for Memory.BOUNCE_WAITS waits too, so they do not start again (issue #174).
        if (memory.bounces() >= Memory.BOUNCES && memory.prior() >= 0) {
            Action back = new Action.Step(memory.prior());
            offered = offered.stream().filter(action -> !action.equals(back)).toList();
        }
        // Ground near a trap the screen shows may hold one it does not (issue #184, Traps): with an enemy in
        // view no Step onto ground no search has covered is offered to any Policy; a calm hero is made to
        // search before it steps (below).
        boolean trapped = observation.header().prompt() == org.shatterfish.api.PromptKind.NONE
                && !observation.map().traps().isEmpty() && !TestItem.inHarm(observation);
        // An enemy far off is no fight yet: withholding the Step toward it made the fight Policy's approach
        // alternate between two cells (issue #184), so the hero searches ahead as it would on a calm screen.
        boolean unengaged = Calm.unengaged(observation, knowledge);
        if (trapped && !unengaged) {
            offered = Traps.withheld(observation, memory, offered);
        }
        if (offered.isEmpty() && stock.isEmpty()) {
            return new Decided(null, null, List.of(), "the screen offers no Action");
        }
        Policy taken = null;
        RunLog.Choice chosen = null;
        List<RunLog.Choice> alternatives = new ArrayList<>();
        for (Policy policy : policies) {
            if (!policy.enters(observation, memory)) {
                continue;
            }
            // Each Policy draws from a stream of its own, keyed on its name and the wait, so
            // whether an earlier Policy drew changes nothing a later one chooses, two Policies that
            // both draw do not draw the same numbers, and a Policy added to the list later leaves
            // every other Policy's draws as they were (story 4.6; the key was the list position
            // before, which a new Policy would have shifted).
            // The plunge Policy alone is offered the Steps onto a chasm: its jump is meant (issue #219).
            List<Action> pool = policy.name().equals(Plunge.NAME)
                    ? java.util.stream.Stream.concat(offered.stream(), chasmSteps.stream()).toList()
                    : policy.name().equals(Buy.NAME) ? java.util.stream.Stream.concat(offered.stream(), stock.stream()).toList()
                    : offered;
            List<RunLog.Choice> ranked = policy.ranked(observation, memory, pool,
                    Stream.at(Stream.mix(seed ^ Stream.mix(policy.name().hashCode())), memory.waits()));
            for (RunLog.Choice choice : ranked) {
                if (!pool.contains(choice.action())) {
                    throw new IllegalStateException("the Policy " + policy.name() + " chose " + choice.action()
                            + ", which the screen does not offer");
                }
                if (taken == null) {
                    taken = policy;
                    chosen = choice;
                } else if (alternatives.size() < RunLog.Decision.ALTERNATIVES
                        && !choice.action().equals(chosen.action())
                        && alternatives.stream().noneMatch(other -> other.action().equals(choice.action()))) {
                    // An alternative is another Action a Policy would have taken; the same Action
                    // again is not one.
                    alternatives.add(choice);
                }
            }
        }
        if (taken == null) {
            return new Decided(null, null, List.of(),
                    "no Policy offered a Choice among " + offered.size() + " Actions");
        }
        if (trapped && unengaged && chosen.action() instanceof Action.Step step
                && Traps.unsearched(observation, memory, step.cell()) && offered.contains(new Action.Search()) && Explore.searchReaches(observation)) {
            // The Step the Policy chose is kept as the first alternative, and taken after the search.
            alternatives.removeIf(other -> other.action().equals(new Action.Search()));
            alternatives.add(0, chosen);
            while (alternatives.size() > RunLog.Decision.ALTERNATIVES) {
                alternatives.remove(alternatives.size() - 1);
            }
            chosen = new RunLog.Choice(new Action.Search(), Policies.CERTAIN, Traps.AHEAD + " " + step.cell());
            // A search is the explore Policy's work, whichever Policy chose the Step.
            taken = policies.stream().filter(policy -> Explore.NAME.equals(policy.name())).findFirst().orElse(taken);
        }
        return new Decided(chosen.action(),
                new RunLog.Decision(taken.goal(), chosen, alternatives, Safety.flags(observation), taken.name()),
                Highlights.of(chosen.action()), "");
    }
}
