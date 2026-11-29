package org.shatterfish.brain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.shatterfish.api.Action;
import org.shatterfish.api.ActionsSection;
import org.shatterfish.api.Belief;
import org.shatterfish.api.HeroSection;
import org.shatterfish.api.Hunger;
import org.shatterfish.api.Observation;
import org.shatterfish.api.TalentView;
import org.shatterfish.api.ValidActions;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The talents Policy (story 10.50): a first-tier point to spend is spent, on the hero's own class's talents in
 * their order, and a hero with no point, a second-tier point or no talent of the lists is left to the other
 * Policies.
 */
class TalentsPolicyTest {

    private static final String[] ROOM = {"#####", "#.@.#", "#####"};

    private static List<TalentView> tierOne(int ironWill, int provokedAnger, int heartyMeal, int veterans) {
        return List.of(new TalentView(1, "Iron Will", ironWill), new TalentView(1, "Provoked Anger", provokedAnger),
                new TalentView(1, "Hearty Meal", heartyMeal), new TalentView(1, "Veteran's Intuition", veterans));
    }

    /** {@code screen} with the hero holding {@code talents} and {@code points} to spend per tier. */
    private static Observation with(Observation screen, List<TalentView> talents, List<Integer> points) {
        HeroSection hero = screen.hero();
        HeroSection changed = new HeroSection(hero.cell(), hero.name(), hero.subclass(), hero.ability(), hero.level(),
                hero.exp(), hero.expToLevel(), hero.hp(), hero.ht(), hero.shield(), hero.strength(), hero.strengthBonus(),
                hero.gold(), hero.energy(), hero.hunger(), hero.buffs(), talents, points, hero.quickslots());
        Observation bare = new Observation(screen.header(), screen.map(), screen.actors(), changed, screen.inventory(),
                screen.journal(), screen.log(), ActionsSection.NONE, screen.prompt());
        return bare.withActions(ValidActions.of(bare));
    }

    private static Observation room(List<TalentView> talents, List<Integer> points) {
        return with(FightPolicyTest.screen(1, 20, false, "worn shortsword", Hunger.NONE, ROOM), talents, points);
    }

    private static Brain.Decided decide(Observation screen) {
        Brain brain = new Brain(FightPolicyTest.KNOWLEDGE, Screens.WEIGHTS, 9L);
        Belief belief = brain.update(screen, null);
        Brain.Decided decided = brain.decide(screen, belief);
        assertTrue(screen.actions().actions().contains(decided.action()), "offered: " + decided.action());
        return decided;
    }

    private static List<TalentView> named(String... names) {
        return java.util.Arrays.stream(names).map(name -> new TalentView(1, name, 0)).toList();
    }

    @Test
    @DisplayName("a hero with a first-tier point puts it in Iron Will")
    void spends_a_point() {
        Brain.Decided decided = decide(room(tierOne(0, 0, 0, 0), List.of(1, 0, 0, 0)));
        assertEquals("talents", decided.decision().policy());
        assertEquals(new Action.Talent("Iron Will"), decided.action());
        assertEquals("talents: spend", decided.decision().goal());
        assertEquals("talent: Iron Will", decided.decision().chosen().why());
    }

    @Test
    @DisplayName("a talent holding its two points passes the next point down the order")
    void follows_the_order() {
        assertEquals(new Action.Talent("Iron Will"),
                decide(room(tierOne(1, 0, 0, 0), List.of(1, 0, 0, 0))).action());
        assertEquals(new Action.Talent("Provoked Anger"),
                decide(room(tierOne(2, 0, 0, 0), List.of(3, 0, 0, 0))).action());
        assertEquals(new Action.Talent("Hearty Meal"),
                decide(room(tierOne(2, 2, 0, 0), List.of(1, 0, 0, 0))).action());
    }

    @Test
    @DisplayName("each class's first point goes to the head of its own order")
    void every_class_has_an_order() {
        assertEquals(new Action.Talent("Backup Barrier"), decide(room(named("Empowering Meal", "Scholar's Intuition",
                "Lingering Magic", "Backup Barrier"), List.of(1, 0, 0, 0))).action());
        assertEquals(new Action.Talent("Cached Rations"), decide(room(named("Cached Rations", "Thief's Intuition",
                "Sucker Punch", "Protective Shadows"), List.of(1, 0, 0, 0))).action());
        assertEquals(new Action.Talent("Nature's Bounty"), decide(room(named("Nature's Bounty",
                "Survivalist's Intuition", "Followup Strike", "Nature's Aid"), List.of(1, 0, 0, 0))).action());
        assertEquals(new Action.Talent("Aggressive Barrier"), decide(room(named("Strengthening Meal",
                "Adventurer's Intuition", "Patient Strike", "Aggressive Barrier"), List.of(1, 0, 0, 0))).action());
        assertEquals(new Action.Talent("Searing Light"), decide(room(named("Satiated Spells", "Holy Intuition",
                "Searing Light", "Shield of Light"), List.of(1, 0, 0, 0))).action());
    }

    @Test
    @DisplayName("the Rogue's second point goes to Protective Shadows, not to a second Cached Rations")
    void a_name_written_once_takes_one_point() {
        List<TalentView> rogue = List.of(new TalentView(1, "Cached Rations", 1), new TalentView(1, "Thief's Intuition", 0),
                new TalentView(1, "Sucker Punch", 0), new TalentView(1, "Protective Shadows", 0));
        assertEquals(new Action.Talent("Protective Shadows"), decide(room(rogue, List.of(1, 0, 0, 0))).action());
    }

    @Test
    @DisplayName("the Cleric never takes Shield of Light, which would stop the tome's cast")
    void the_cleric_keeps_its_cast() {
        List<TalentView> cleric = List.of(new TalentView(1, "Satiated Spells", 2), new TalentView(1, "Holy Intuition", 1),
                new TalentView(1, "Searing Light", 2), new TalentView(1, "Shield of Light", 0));
        Observation screen = room(cleric, List.of(1, 0, 0, 0));
        assertTrue(screen.actions().actions().contains(new Action.Talent("Shield of Light")));
        assertFalse(new Talents().enters(screen, Memory.START));
        // Nor does the fallback draw it: no Policy's Decision is a talent the order does not hold.
        assertFalse(decide(screen).decision().chosen().action() instanceof Action.Talent, decide(screen).decision().toString());
        for (List<String> order : Talents.ORDERS) {
            assertFalse(order.contains("shield of light"));
        }
    }

    @Test
    @DisplayName("with no point to spend the Policy does not enter")
    void no_point_no_talent() {
        Observation screen = room(tierOne(0, 0, 0, 0), List.of(0, 0, 0, 0));
        assertFalse(new Talents().enters(screen, Memory.START));
        assertNotEquals("talents", decide(screen).decision().policy());
    }

    @Test
    @DisplayName("a second-tier point is left alone")
    void the_second_tier_is_not_spent() {
        List<TalentView> warrior = List.of(new TalentView(1, "Iron Will", 2), new TalentView(1, "Provoked Anger", 2),
                new TalentView(1, "Hearty Meal", 1), new TalentView(2, "Lethal Momentum", 0));
        Observation screen = room(warrior, List.of(0, 1, 0, 0));
        assertFalse(new Talents().enters(screen, Memory.START));
    }

    @Test
    @DisplayName("a point is spent with an enemy in view: it costs no turn")
    void spent_in_a_fight() {
        Observation screen = with(FightPolicyTest.screen(1, 20, true, "worn shortsword", Hunger.NONE,
                "#######", "#.@.r.#", "#######"), tierOne(0, 0, 0, 0), List.of(1, 0, 0, 0));
        assertEquals("talents", decide(screen).decision().policy());
    }

    @Test
    @DisplayName("a point is not spent while a Prompt is up, even if a Talent Action were offered with it")
    void not_while_a_prompt_is_up() {
        Observation asked = Screens.asked(org.shatterfish.api.HeroClass.WARRIOR,
                org.shatterfish.api.PromptKind.OTHER, "Are you sure?", List.of("Yes"), List.of());
        HeroSection hero = asked.hero();
        HeroSection changed = new HeroSection(hero.cell(), hero.name(), hero.subclass(), hero.ability(), hero.level(),
                hero.exp(), hero.expToLevel(), hero.hp(), hero.ht(), hero.shield(), hero.strength(), hero.strengthBonus(),
                hero.gold(), hero.energy(), hero.hunger(), hero.buffs(), tierOne(0, 0, 0, 0), List.of(1, 0, 0, 0),
                hero.quickslots());
        // The valid set never offers a Talent beside a Prompt, so the set is written by hand: the guard in
        // Talents.enters is what keeps a Prompt's turn out of the Policy, and this holds it on its own.
        Observation screen = new Observation(asked.header(), asked.map(), asked.actors(), changed, asked.inventory(),
                asked.journal(), asked.log(), new ActionsSection(List.of(new Action.Talent("Iron Will"))), asked.prompt());
        assertFalse(new Talents().enters(screen, Memory.START));
        assertTrue(new Talents().enters(new Observation(room(tierOne(0, 0, 0, 0), List.of(1, 0, 0, 0)).header(),
                screen.map(), screen.actors(), changed, screen.inventory(), screen.journal(), screen.log(),
                screen.actions(), org.shatterfish.api.PromptSection.NONE), Memory.START),
                "the same set with no Prompt up is entered");
    }

    @Test
    @DisplayName("a second-tier talent of a first-tier name is not taken from a first-tier point")
    void a_tier_two_talent_with_a_tier_one_name_is_left_alone() {
        List<TalentView> talents = List.of(new TalentView(2, "Iron Will", 0), new TalentView(1, "Provoked Anger", 2),
                new TalentView(1, "Hearty Meal", 2), new TalentView(1, "Veteran's Intuition", 0));
        Observation made = room(talents, List.of(1, 0, 0, 0));
        // The set is written by hand, so that the Talent Action for the tier-2 title is offered whatever the set builder does.
        Observation screen = new Observation(made.header(), made.map(), made.actors(), made.hero(), made.inventory(),
                made.journal(), made.log(), new ActionsSection(List.of(new Action.Talent("Iron Will"))), made.prompt());
        assertFalse(new Talents().enters(screen, Memory.START),
                "Iron Will at tier 2 is not the first-tier talent the order names");
    }
}
