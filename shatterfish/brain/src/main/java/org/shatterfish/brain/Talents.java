package org.shatterfish.brain;

import org.shatterfish.api.Action;
import org.shatterfish.api.Observation;
import org.shatterfish.api.PromptKind;
import org.shatterfish.api.RunLog;
import org.shatterfish.api.TalentView;

import java.util.List;

/**
 * Spend the first-tier talent points the hero has earned (story 10.50).
 *
 * <p>A hero gets a point in the first tier at each of levels 2 to 6, five in all, and a first-tier talent
 * holds two ({@code Talent.java:435-440}, {@code Hero.java:398-408}). A point unspent is not lost but is
 * not working either, and spending one takes no game time ({@code Hero.java:377-388} and {@code Talent.java:497-575} neither spend
 * nor end a turn), so there is nothing to weigh it against: the Policy takes a point whenever the screen
 * offers one, fight or no fight. Until this Policy only the fallback ever spent one, at random;
 * it now spends none.
 *
 * <p><b>Which talent.</b> A fixed order per class, each written as the five points in the order they go,
 * from what each talent does at the pinned tag and what the Brain already plays:
 * <ul>
 *   <li><b>Warrior</b>: Iron Will twice (the Broken Seal's shield holds {@code 3 + 2 * armour tier + points},
 *       {@code BrokenSeal.java:95-98}), Provoked Anger twice ({@code 1 + 2 * points} on the hit after a
 *       shield breaks, {@code Talent.java:870-874}), Hearty Meal (a meal under a third of full health
 *       heals 4, {@code Talent.java:588-595}).</li>
 *   <li><b>Mage</b>: Backup Barrier twice (a shield of 3 then 5 on the zap that spends the staff's last
 *       charge, {@code Wand.java:725-734}), Lingering Magic twice (the next blow after a zap adds 1 to 2,
 *       then 2, {@code Talent.java:876-880}), Empowering Meal (three wand rolls after a meal add 2,
 *       {@code Talent.java:602-606}).</li>
 *   <li><b>Rogue</b>: Cached Rations first (two supply rations, on depths 2 and 4, placed when the level
 *       is made, so the point must be in before the stairs, {@code RegularLevel.java:528-557}), Protective
 *       Shadows twice (a shield that grows to 3 then 5 while the cloak hides the hero,
 *       {@code Talent.java:217-239}), Sucker Punch twice (a surprise blow adds 1 to 2, then 2, once an
 *       enemy, {@code Talent.java:882-887}).</li>
 *   <li><b>Huntress</b>: Nature's Bounty first (four berries from trampled grass over depths 2 to 5,
 *       {@code HighGrass.java:93-117}), Followup Strike twice (the blow after an arrow hits adds 2 then 3,
 *       {@code Talent.java:889-897}), Nature's Aid twice (barkskin when a plant goes off in view,
 *       {@code Plant.java:71-74}).</li>
 *   <li><b>Duelist</b>: Aggressive Barrier twice (a shield of 3 then 5 on a weapon ability at half health
 *       or less, {@code MeleeWeapon.java:180-186}), Patient Strike twice (the blow after a rest in place,
 *       {@code Hero.java:1530}, adds 1 to 2, then 2, {@code Talent.java:906-912}), Strengthening Meal (two blows after a meal add 3,
 *       {@code Talent.java:621-624}).</li>
 *   <li><b>Cleric</b>: Searing Light twice (a blow at an enemy lit by Guiding Light adds 3 then 5,
 *       {@code Char.java:423-427}), Satiated Spells twice (a shield of 3 then 5 on the first spell after a
 *       meal, {@code ClericSpell.java:76-86}), Holy Intuition (a spell aimed at an item,
 *       {@code HolyIntuition.java:47-84}). Shield of Light is never taken: it is a second spell aimed at
 *       a cell, and with it the zap Policy and the executor both refuse the tome's cast
 *       ({@link Zap#onlyGuidingLight}).</li>
 * </ul>
 *
 * <p>Only the first tier is spent. A second-tier point adds spells to the Cleric's tome
 * ({@code ClericSpell.java:121-206}), which would stop its casts, and no second-tier order has been
 * measured; those points are left as they are, by this Policy and by the fallback, which draws no talent
 * ({@code Policies.fallback}). A talent not in a list is not this Policy's. The talents,
 * their points and the points available are on the talents pane, so the Policy reads the screen and the
 * game's published rules and nothing else.
 */
final class Talents implements Policy {

    /** The Policy's name, as the Decision records it and {@link Brain#policyNames()} lists it. */
    static final String NAME = "talents";

    /**
     * Each class's five first-tier points in the order they go, by the title the pane shows (lower case). A
     * name written twice takes two points. The titles are unique across classes, so the hero's class is read
     * off which of them the pane shows.
     */
    static final List<List<String>> ORDERS = List.of(
            List.of("iron will", "iron will", "provoked anger", "provoked anger", "hearty meal"),
            List.of("backup barrier", "backup barrier", "lingering magic", "lingering magic", "empowering meal"),
            List.of("cached rations", "protective shadows", "protective shadows", "sucker punch", "sucker punch"),
            List.of("nature's bounty", "followup strike", "followup strike", "nature's aid", "nature's aid"),
            List.of("aggressive barrier", "aggressive barrier", "patient strike", "patient strike", "strengthening meal"),
            List.of("searing light", "searing light", "satiated spells", "satiated spells", "holy intuition"));

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String goal() {
        return "talents: spend";
    }

    @Override
    public boolean enters(Observation observation, Memory memory) {
        return observation.header().prompt() == PromptKind.NONE && pick(observation) != null;
    }

    @Override
    public RunLog.Choice choose(Observation observation, Memory memory, List<Action> offered, Stream stream) {
        TalentView talent = pick(observation);
        if (talent == null) {
            return null;
        }
        Action take = new Action.Talent(talent.name());
        return offered.contains(take) ? new RunLog.Choice(take, Policies.CERTAIN, "talent: " + talent.name()) : null;
    }

    /**
     * The talent that takes the next point, or null: the first place in the hero's order whose talent holds
     * fewer points than the order has given it by then and that the screen offers a point to. A tier without
     * a point to spend, or a talent holding its most, is not offered ({@link org.shatterfish.api.ValidActions}).
     */
    static TalentView pick(Observation observation) {
        List<Action> offered = observation.actions().actions();
        for (List<String> order : ORDERS) {
            for (int place = 0; place < order.size(); place++) {
                String name = order.get(place);
                int wanted = 1 + (int) order.subList(0, place).stream().filter(name::equals).count();
                for (TalentView talent : observation.hero().talents()) {
                    if (talent.tier() == 1 && talent.name().equalsIgnoreCase(name) && talent.points() < wanted
                            && offered.contains(new Action.Talent(talent.name()))) {
                        return talent;
                    }
                }
            }
        }
        return null;
    }
}
