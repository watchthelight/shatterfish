package org.shatterfish.brain;

import org.shatterfish.api.Heuristic;

import org.shatterfish.api.Action;
import org.shatterfish.api.ActorView;
import org.shatterfish.api.Codex;
import org.shatterfish.api.BuffView;
import org.shatterfish.api.Emote;
import org.shatterfish.api.HeroSection;
import org.shatterfish.api.ItemRef;
import org.shatterfish.api.ItemView;
import org.shatterfish.api.MapSection;
import org.shatterfish.api.Observation;
import org.shatterfish.api.PromptKind;
import org.shatterfish.api.RunLog;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Drink a potion of healing before the enemies in view take the hero's last hit points (story 4.9,
 * FR-31).
 *
 * <p><b>The threshold is the visible threat, not a constant.</b> From story 4.7's threat estimate
 * ({@link Fight}), over the enemies that <em>threaten</em> the hero: awake (no sleep icon over them,
 * docs/rules/combat.md) and able to reach it, by the cells the hero may walk on, within {@code 1 + H}
 * steps -- or, whatever the steps, one that shoots or flies ({@link Bestiary#atRange}, from the bestiary's
 * tags), which needs no path on foot. {@code H} is the turns the hero expects to need to kill the enemy it kills soonest, between 1
 * and {@link #HORIZON}. Of those, the {@code k} that can engage the hero's cell at once
 * ({@link Fight#engage}); {@code perTurn}, the damage they are expected to deal a turn; {@code worst},
 * their largest rolls less the smallest roll of the hero's armour. The danger is
 * {@code max(worst, ceil(perTurn * H))}: what the hero is expected to lose before the fight is over,
 * and never less than one bad turn. The Policy drinks when the hit points are at or under it. With no
 * enemy threatening, the danger is 0.
 *
 * <p><b>Only when drinking is better than the fight's own move.</b> When the fight is not favourable,
 * the fight Policy has a retreat, and the hero is above the low-health warning, the retreat takes the
 * wait: a drink would buy a few turns of the same unwinnable fight, and the potion is gone. The
 * Policy drinks when the hero is cornered (no retreat), when the fight is favourable and the hit
 * points are still at the danger, or when the hero is at the low-health warning, where a retreat
 * without a drink is how heroes died holding the potion (story 4.13).
 *
 * <p>The potion heals {@code (int)(0.8 * HT + 14)} over several turns, a quarter of what is left each
 * turn and at least 1, after the hero acts (PotionOfHealing.java:58-69, Healing.java:51-84), and
 * drinking takes a turn (Potion.java:89, :288-292). So the Policy drinks only when the hero is missing
 * at least the first turn's quarter. A second heal replaces what is left of the first with the larger of
 * the two rather than adding to it (Healing.java:97-98), so while a drink the Brain handed over is still
 * landing the Policy drinks again only when what is left of it ({@link #remaining}) has fallen under
 * {@link #REDRINK_SHARE_PER_MILLE} of a whole potion: the new drink then adds at least three quarters of
 * a potion, and the hit points are at the danger. The heal draws no buff icon (Buff.java:94-96; Healing.java does not override
 * it); the game does show a floating heal number each turn and the sprite's healing state
 * (Healing.java:61, :107-111), but neither is in the Observation, so the Memory counts the waits since
 * the drink the Brain handed over.
 *
 * <p>Not modelled: the Vial of Blood trinket spreads a heal over more turns and caps what each turn heals
 * (Healing.java:80-82, :91-93), so with it the remaining heal is larger than {@link #remaining} says and
 * the first turn's smaller. The trinket shows in the inventory; docs/ideas/ has the gap.
 *
 * <p>A potion counts only when the screen shows it identified by name. An unidentified potion is
 * story 4.10's to test.
 *
 * <p>The Policy stands above {@link Fight}: the fight Policy has no drink among its moves.
 */
final class Heal implements Policy {

    /** The Policy's name, as the Decision records it and {@link Brain#policyNames()} lists it. */
    static final String NAME = "heal";

    /**
     * What is left of a heal, in thousandths of a whole potion, under which a second drink is worth
     * it: a quarter. An assumption, not a Codex fact.
     */
    @Heuristic(Heuristic.UNLINKED)
    static final int REDRINK_SHARE_PER_MILLE = 250;

    /** The potion's name once identified (items.properties:759). */
    static final String POTION = "potion of healing";

    /** The most turns of fighting the danger counts: the estimate is a mean, and it drifts beyond. */
    @Heuristic(Heuristic.UNLINKED)
    static final int HORIZON = 10;

    private final Codex.Knowledge knowledge;
    private final org.shatterfish.api.Playbook.Goo goo;
    private final org.shatterfish.api.Playbook.Tengu tengu;
    private final org.shatterfish.api.Tunables.Vector tunables;

    Heal(Codex.Knowledge knowledge) {
        this(knowledge, org.shatterfish.api.Playbook.Goo.REFERENCE);
    }

    Heal(Codex.Knowledge knowledge, org.shatterfish.api.Playbook.Goo goo) {
        this(knowledge, goo, org.shatterfish.api.Tunables.Vector.REFERENCE);
    }

    /** {@link #Heal(Codex.Knowledge, org.shatterfish.api.Playbook.Goo)} drinking by the vector's {@code heal.*} and {@code fight.*} numbers (story 10.35). */
    Heal(Codex.Knowledge knowledge, org.shatterfish.api.Playbook.Goo goo, org.shatterfish.api.Tunables.Vector tunables) {
        this(knowledge, goo, org.shatterfish.api.Playbook.Tengu.REFERENCE, tunables);
    }

    /** {@link #Heal(Codex.Knowledge, org.shatterfish.api.Playbook.Goo, org.shatterfish.api.Tunables.Vector)} drinking against Tengu alone by the Playbook's {@code drink_per_mille} (story 10.21). */
    Heal(Codex.Knowledge knowledge, org.shatterfish.api.Playbook.Goo goo, org.shatterfish.api.Playbook.Tengu tengu,
         org.shatterfish.api.Tunables.Vector tunables) {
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
        return "heal: threat";
    }

    @Override
    public boolean enters(Observation observation, Memory memory) {
        HeroSection hero = observation.hero();
        return observation.header().prompt() == PromptKind.NONE && hero.hp() < hero.ht()
                && !Fight.enemies(observation, knowledge).isEmpty();
    }

    @Override
    public RunLog.Choice choose(Observation observation, Memory memory, List<Action> offered, Stream stream) {
        HeroSection hero = observation.hero();
        int danger = danger(observation, knowledge, memory, goo, tengu, tunables);
        // A hero at the low-health warning that has held Fight.HOLDS waits for an enemy that never came (an idle skeleton
        // across a gap, a sleeper out of reach) drinks a known potion all the same: the wait is not healing it, and the
        // enemy is still in view (story 10.56).
        boolean waitedOut = 1000L * hero.hp() < 334L * hero.ht() && memory.holds() >= Fight.HOLDS;
        if ((hero.hp() > danger && !waitedOut) || hero.ht() - hero.hp() < firstTurn(hero.ht())) {
            return null;
        }
        if (memory.drank() >= 0 && !spent(hero.ht(), memory.waits() - memory.drank(), tunables)) {
            return null;
        }
        List<ActorView> enemies = Fight.enemies(observation, knowledge);
        // Above the low-health warning a retreat is worth more than a drink; at it, the retreat is
        // what gets the hero killed (story 4.13: of 40 Warriors, heroes at 1 to 4 hit points with a
        // known potion held stepped away and died), so the drink comes first and buys the escape.
        boolean low = 1000L * hero.hp() < 334L * hero.ht();
        // Against Goo alone the fight Policy never retreats (Goo.engage), so a retreat is not worth more than a
        // drink; but an announced pump the hero can still dodge is worth more than both (issue #219).
        boolean gooAlone = Goo.alone(enemies) != null;
        // Nor against Tengu on the sealed floor: he never moves, the floor has no way out (Level.java:657-662), and
        // the fight Policy never retreats from him (Tengu.engage).
        boolean tenguAlone = Tengu.alone(observation, enemies) != null;
        if (gooAlone && Goo.dodge(observation, memory, offered) != null) {
            return null;
        }
        if (!gooAlone && !tenguAlone && !low && !Fight.favourable(observation, knowledge, enemies, tunables)
                && Fight.retreat(observation, memory, offered, enemies, knowledge, tunables) != null) {
            return null;
        }
        List<ItemView> items = observation.inventory().items();
        for (int index = 0; index < items.size(); index++) {
            ItemView item = items.get(index);
            if (!item.name().equals(POTION)) {
                continue;
            }
            Action drink = new Action.UseItem(new ItemRef(index, item.name(), item.quantity()), "DRINK");
            if (offered.contains(drink)) {
                return new RunLog.Choice(drink, Policies.CERTAIN, "heal " + hero.hp() + "/" + danger);
            }
        }
        RunLog.Choice scroll = Fight.favourable(observation, knowledge, enemies, tunables) ? null
                : emergency(observation, offered, danger);
        return scroll != null ? scroll : gamble(observation, memory, offered, enemies);
    }

    /** The potion of healing, by the Codex's class name. */
    private static final String HEALING_CLASS = "items.potions.PotionOfHealing";

    /**
     * What drinking a potion with these {@code candidates} is worth in hit points on the screen in {@code observation},
     * with {@code turn} the damage the close enemies deal in one turn (the cost of a drink that does nothing); see
     * {@link #gamble}.
     */
    static double gambleValue(List<SafeTest.Candidate> candidates, Observation observation, double turn) {
        HeroSection hero = observation.hero();
        double value = 0;
        for (SafeTest.Candidate candidate : candidates) {
            if (candidate.className().equals(HEALING_CLASS)) {
                value += candidate.probability() * Math.min(heals(hero.ht()), hero.ht());
                continue;
            }
            SafeTest.Harm harm = SafeTest.harm(candidate, observation);
            if (harm.damage() >= hero.hp() || harm.disables()) {
                value -= candidate.probability() * hero.ht();
            } else {
                value -= candidate.probability() * (harm.damage() > 0 ? harm.damage() : turn);
            }
        }
        return value;
    }

    /**
     * The drink of an unidentified potion when the hero is dying with no known healing on hand (issue #435): of the
     * appearances held, the one with the highest odds of being healing, if drinking it is worth more than the turn.
     * Heroes died holding unknown potions in 45 of 76 Sewers deaths and in 42 of 50 lost Goo fights, none of them
     * drinking; the odds are the Beliefs' (the finds counted against the decks' weights), never the true identity.
     *
     * <p>The price is in hit points, over the identities the appearance may still have, each at its probability: a
     * healing potion gains what it heals ({@link #heals}); an identity whose worst case on the hero's cell
     * ({@link SafeTest#harm}, every figure cited there and in docs/rules/identification.md) takes the hit points the
     * hero has left, or disables it beside an enemy, costs the hero's whole maximum; any other harmful identity
     * costs its damage; and an identity that does nothing costs the turn, which is what the enemies close enough to
     * strike deal in one. The hero drinks when that is above zero. An enemy must be within two cells: a drink
     * with none close is a calm test, which {@link TestItem} decides.
     */
    private RunLog.Choice gamble(Observation observation, Memory memory, List<Action> offered, List<ActorView> enemies) {
        HeroSection hero = observation.hero();
        MapSection map = observation.map();
        double turn = 0;
        boolean close = false;
        for (ActorView enemy : enemies) {
            if (enemy.emote() != Emote.SLEEP && Fight.chebyshev(map, hero.cell(), enemy.cell()) <= 2) {
                close = true;
                turn += Fight.enemyDamage(observation, knowledge, Fight.threat(observation, knowledge, enemy));
            }
        }
        if (!close) {
            return null;
        }
        List<ItemView> items = observation.inventory().items();
        java.util.Map<String, Beliefs.Guess> guesses = new java.util.HashMap<>();
        for (Beliefs.Guess guess : Beliefs.identities(observation, knowledge, memory, tunables)) {
            guesses.put(guess.label(), guess);
        }
        Action best = null;
        String bestName = "";
        double bestOdds = 0;
        double bestValue = 0;
        for (int index = 0; index < items.size(); index++) {
            ItemView item = items.get(index);
            Beliefs.Guess guess = guesses.get(item.name());
            if (item.kind() != org.shatterfish.api.ItemKind.POTION || guess == null
                    || guess.kind() != org.shatterfish.api.ItemKind.POTION) {
                continue;
            }
            Action drink = new Action.UseItem(new ItemRef(index, item.name(), item.quantity()), "DRINK");
            if (!offered.contains(drink)) {
                continue;
            }
            List<SafeTest.Candidate> candidates = SafeTest.candidates(guess, knowledge);
            double healing = 0;
            for (SafeTest.Candidate candidate : candidates) {
                if (candidate.className().equals(HEALING_CLASS)) {
                    healing += candidate.probability();
                }
            }
            double value = gambleValue(candidates, observation, turn);
            if (value > 0 && (healing > bestOdds || (healing == bestOdds && value > bestValue))) {
                best = drink;
                bestName = item.name();
                bestOdds = healing;
                bestValue = value;
            }
        }
        return best == null ? null : new RunLog.Choice(best, Policies.CERTAIN,
                "gamble " + bestName + " " + Math.round(1000 * bestOdds) + "/1000");
    }

    /**
     * The scrolls a hero reads when the fight is lost and no healing is on hand, best first (issue #411): the
     * teleport leaves the fight (ScrollOfTeleportation.java:65, it works on a locked level too, :101, :145);
     * terror sends every enemy in view fleeing for 20 turns (ScrollOfTerror.java:51-53, Terror.java:33);
     * mirror image puts two allies beside the hero (ScrollOfMirrorImage.java:45, :71-76); lullaby sleeps
     * every enemy in view but the reader as well (ScrollOfLullaby.java:48-55), so it comes last.
     */
    @Heuristic("emergency-scrolls")
    static final List<String> EMERGENCY = List.of("scroll of teleportation", "scroll of terror",
            "scroll of mirror image", "scroll of lullaby");

    /**
     * The read of the best of {@link #EMERGENCY} the pack holds, or null. Not on a sealed floor for terror
     * and lullaby, whose boss immunities are not all read (Tengu is immune to terror, Tengu.java:353); not
     * while blinded or immune to magic, which the game refuses (Scroll.java:179-182).
     */
    static RunLog.Choice emergency(Observation observation, List<Action> offered, int danger) {
        for (BuffView buff : observation.hero().buffs()) {
            if (buff.name().equals(TestItem.BLINDED) || buff.name().equals(TestItem.MAGIC_IMMUNE)) {
                return null;
            }
        }
        List<ItemView> items = observation.inventory().items();
        for (String scroll : EMERGENCY) {
            boolean boss = scroll.endsWith("terror") || scroll.endsWith("lullaby");
            if (boss && observation.header().sealed()) {
                continue;
            }
            for (int index = 0; index < items.size(); index++) {
                ItemView item = items.get(index);
                if (!item.name().equals(scroll)) {
                    continue;
                }
                Action read = new Action.UseItem(new ItemRef(index, item.name(), item.quantity()), TestItem.READ);
                if (offered.contains(read)) {
                    return new RunLog.Choice(read, Policies.CERTAIN, "heal " + observation.hero().hp() + "/"
                            + danger + " (" + scroll + ")");
                }
            }
        }
        return null;
    }

    /** What the potion heals in all: {@code (int)(0.8 * HT + 14)} (PotionOfHealing.java:64). */
    static int heals(int ht) {
        return (int) (0.8f * ht + 14);
    }

    /** What it heals on its first turn: a quarter of it, rounded, at least 1 (Healing.java:76-79). */
    static int firstTurn(int ht) {
        return Math.max(1, Math.round(heals(ht) * 0.25f));
    }

    /**
     * What is left of a potion's heal {@code turns} turns after it was drunk: each turn heals a quarter
     * of what is left, rounded, at least 1 (Healing.java:62, :76-79). A wait is at least a turn, so
     * counting waits as turns overstates what is left, never understates it.
     */
    static int remaining(int ht, long turns) {
        int left = heals(ht);
        for (long turn = 0; turn < turns && left > 0; turn++) {
            left -= Math.max(1, Math.min(left, Math.round(left * 0.25f)));
        }
        return left;
    }

    /** Whether a drink {@code since} waits ago has little enough left that another is worth it. */
    static boolean spent(int ht, long since) {
        return spent(ht, since, org.shatterfish.api.Tunables.Vector.REFERENCE);
    }

    /** {@link #spent(int, long)} by the vector's {@code heal.redrink_share_per_mille}. */
    static boolean spent(int ht, long since, org.shatterfish.api.Tunables.Vector tunables) {
        return 1000L * remaining(ht, since) < (long) tunables.getInt(org.shatterfish.api.Tunables.HEAL_REDRINK_SHARE) * heals(ht);
    }

    /**
     * The turns the potion's heal takes to be spent: each turn heals a quarter of what is left,
     * rounded, at least 1 (Healing.java:62, :76-79). Eleven for a hero of 20 hit points.
     */
    static int healingTurns(int ht) {
        int left = heals(ht);
        int turns = 0;
        while (left > 0) {
            left -= Math.max(1, Math.min(left, Math.round(left * 0.25f)));
            turns++;
        }
        return turns;
    }

    /**
     * The hit points the enemies threatening the hero are expected to take before the fight is over,
     * and never less than their worst single turn; 0 with none. See the class comment.
     */
    static int danger(Observation observation, Codex.Knowledge knowledge, Memory memory) {
        return danger(observation, knowledge, memory, org.shatterfish.api.Playbook.Goo.REFERENCE);
    }

    /** {@link #danger(Observation, Codex.Knowledge, Memory)} with the Playbook's Goo entry deciding the drink against Goo alone. */
    static int danger(Observation observation, Codex.Knowledge knowledge, Memory memory, org.shatterfish.api.Playbook.Goo goo) {
        return danger(observation, knowledge, memory, goo, org.shatterfish.api.Tunables.Vector.REFERENCE);
    }

    /** {@link #danger(Observation, Codex.Knowledge, Memory, org.shatterfish.api.Playbook.Goo)} adding up over the vector's {@code heal.horizon} turns. */
    static int danger(Observation observation, Codex.Knowledge knowledge, Memory memory, org.shatterfish.api.Playbook.Goo goo,
                      org.shatterfish.api.Tunables.Vector tunables) {
        return danger(observation, knowledge, memory, goo, org.shatterfish.api.Playbook.Tengu.REFERENCE, tunables);
    }

    /** {@link #danger(Observation, Codex.Knowledge, Memory, org.shatterfish.api.Playbook.Goo, org.shatterfish.api.Tunables.Vector)} with the Playbook's Tengu entry deciding the drink against Tengu alone. */
    static int danger(Observation observation, Codex.Knowledge knowledge, Memory memory, org.shatterfish.api.Playbook.Goo goo,
                      org.shatterfish.api.Playbook.Tengu tengu, org.shatterfish.api.Tunables.Vector tunables) {
        if (Goo.alone(Fight.enemies(observation, knowledge)) != null) {
            return Goo.danger(observation.hero(), goo);
        }
        if (Tengu.alone(observation, Fight.enemies(observation, knowledge)) != null) {
            return tengu.danger(observation.hero().ht());
        }
        List<ActorView> awake = new ArrayList<>();
        for (ActorView enemy : Fight.enemies(observation, knowledge)) {
            if (enemy.emote() != Emote.SLEEP) {
                awake.add(enemy);
            }
        }
        if (awake.isEmpty()) {
            return 0;
        }
        double soonest = Double.POSITIVE_INFINITY;
        for (ActorView enemy : awake) {
            soonest = Math.min(soonest, Fight.turnsToKill(observation, knowledge, enemy));
        }
        int horizon = tunables.getInt(org.shatterfish.api.Tunables.HEAL_HORIZON);
        int turns = Double.isInfinite(soonest) ? horizon : (int) Math.max(1, Math.min(horizon, Math.ceil(soonest)));
        int[] steps = steps(observation, memory);
        int[] armour = Fight.heroArmour(observation, knowledge);
        List<Double> expected = new ArrayList<>();
        List<Integer> worst = new ArrayList<>();
        for (ActorView enemy : awake) {
            int reach = steps[enemy.cell()];
            if (!Bestiary.atRange(knowledge, observation.header().depth(), observation.header().branch(), enemy.name()) && (reach < 0 || reach > turns + 1)) {
                continue;
            }
            Codex.Threat threat = Fight.threat(observation, knowledge, enemy);
            expected.add(Fight.enemyDamage(observation, knowledge, threat));
            worst.add(Math.max(0, threat.damageMax() - armour[0]));
        }
        if (expected.isEmpty()) {
            return 0;
        }
        expected.sort((a, b) -> Double.compare(b, a));
        worst.sort((a, b) -> Integer.compare(b, a));
        int engaging = Math.min(expected.size(), Math.max(1, Fight.engage(observation.map(), observation.hero().cell())));
        double perTurn = 0;
        int worstTurn = 0;
        for (int i = 0; i < engaging; i++) {
            perTurn += expected.get(i);
            worstTurn += worst.get(i);
        }
        return Math.max(worstTurn, (int) Math.ceil(perTurn * turns));
    }

    /**
     * Steps from the hero to every cell, over the cells the hero may walk on and the cells enemies
     * stand on, eight ways; -1 where no such path reaches. An enemy {@code d} steps away reaches the
     * hero's side in {@code d - 1}.
     */
    static int[] steps(Observation observation, Memory memory) {
        MapSection map = observation.map();
        boolean[] walk = Explore.walkable(observation, memory, false);
        for (ActorView actor : observation.actors().actors()) {
            walk[actor.cell()] = true;
        }
        int[] distance = new int[walk.length];
        Arrays.fill(distance, -1);
        int hero = observation.hero().cell();
        distance[hero] = 0;
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        queue.add(hero);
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
                    if (walk[next] && distance[next] < 0) {
                        distance[next] = distance[cell] + 1;
                        queue.add(next);
                    }
                }
            }
        }
        return distance;
    }
}
