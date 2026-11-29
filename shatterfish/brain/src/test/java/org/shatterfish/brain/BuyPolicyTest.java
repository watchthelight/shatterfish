package org.shatterfish.brain;

import org.junit.jupiter.api.DisplayName;
import org.shatterfish.api.RunLog;
import org.junit.jupiter.api.Test;
import org.shatterfish.api.Action;
import org.shatterfish.api.ActionsSection;
import org.shatterfish.api.ActorView;
import org.shatterfish.api.ActorsSection;
import org.shatterfish.api.Alignment;
import org.shatterfish.api.Belief;
import org.shatterfish.api.EquipSlot;
import org.shatterfish.api.HeaderSection;
import org.shatterfish.api.HeapKind;
import org.shatterfish.api.HeapView;
import org.shatterfish.api.HeroSection;
import org.shatterfish.api.Hunger;
import org.shatterfish.api.ItemKind;
import org.shatterfish.api.ItemView;
import org.shatterfish.api.MapSection;
import org.shatterfish.api.Observation;
import org.shatterfish.api.PromptKind;
import org.shatterfish.api.PromptSection;
import org.shatterfish.api.ValidActions;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The shop Policy (story 10.53, issue #475): food first, then a potion of healing named as such, then armour,
 * walked to and bought at a price the gold covers, with nothing else in the shop touched.
 */
class BuyPolicyTest {

    private static final String RATION = "small food ration";

    /** A depth 6 shop row: the hero ("@"), stock for sale at "S" priced {@code price}, and a shopkeeper ("K"). */
    private static Observation shop(int gold, String title, int price, String row, ItemView... items) {
        Observation screen = EatPolicyTest.holding(FightPolicyTest.screen(6, 20, false, "worn shortsword", Hunger.NONE,
                "#".repeat(row.length()), row.replace('S', '.').replace('K', '.'), "#".repeat(row.length())), items);
        int width = row.length();
        List<HeapView> heaps = new ArrayList<>();
        List<ActorView> actors = new ArrayList<>();
        for (int x = 0; x < width; x++) {
            char c = row.charAt(x);
            int cell = x + width;
            if (c == 'S') {
                heaps.add(new HeapView(cell, HeapKind.FOR_SALE, false, title, price, ""));
            } else if (c == 'K') {
                actors.add(new ActorView(cell, "shopkeeper", Alignment.NEUTRAL, 10, false, org.shatterfish.api.Emote.NONE, List.of()));
            }
        }
        MapSection was = screen.map();
        MapSection map = new MapSection(was.width(), was.height(), was.tiles(), was.fog(), was.traps(), heaps,
                was.blobs(), was.feeling(), was.transitions());
        HeroSection hero = screen.hero();
        HeroSection rich = new HeroSection(hero.cell(), hero.name(), hero.subclass(), hero.ability(), hero.level(),
                hero.exp(), hero.expToLevel(), hero.hp(), hero.ht(), hero.shield(), hero.strength(),
                hero.strengthBonus(), gold, hero.energy(), hero.hunger(), hero.buffs(), hero.talents(),
                hero.talentPointsAvailable(), hero.quickslots());
        Observation bare = new Observation(screen.header(), map, new ActorsSection(actors), rich, screen.inventory(),
                screen.journal(), screen.log(), ActionsSection.NONE, screen.prompt());
        return bare.withActions(ValidActions.of(bare));
    }

    private static Brain brain() {
        return new Brain(FightPolicyTest.KNOWLEDGE, Screens.WEIGHTS, 9L);
    }

    @Test
    @DisplayName("a ration it can afford, nothing in the pack: the hero walks to it, where it used to wander off")
    void a_ration_it_can_afford_is_walked_to_and_bought() {
        Observation screen = shop(450, RATION, 100, "#@...S.#");
        Brain brain = brain();
        Belief belief = brain.update(screen, null);
        Brain.Decided decided = brain.decide(screen, belief);
        assertEquals("shop", decided.decision().policy(), decided.decision().toString());
        assertEquals("items: buy", decided.decision().goal());
        assertInstanceOf(Action.Step.class, decided.action());
        assertEquals(screen.hero().cell() + 1, ((Action.Step) decided.action()).cell());
        assertTrue(decided.decision().chosen().why().startsWith("buy: " + RATION + " 100"), decided.decision().chosen().why());
    }

    @Test
    @DisplayName("bounced BOUNCES times: the Step back is withheld from the shop Policy too, even when it is the way to the stock")
    void the_bounce_filter_reaches_the_shop_policy() {
        Observation here = shop(450, RATION, 100, "#@...S.#");
        Observation there = shop(450, RATION, 100, "#.@..S.#");
        int back = there.hero().cell();
        Memory bouncing = Memory.START;
        for (int i = 0; i < Memory.BOUNCES + 2; i++) {
            bouncing = Beliefs.fold(bouncing, i % 2 == 0 ? there : here, FightPolicyTest.KNOWLEDGE);
        }
        assertTrue(bouncing.bounces() >= Memory.BOUNCES, "bounces " + bouncing.bounces());
        assertEquals(back, bouncing.prior(), "the Step back is toward the stock");
        Brain.Decided decided = brain().decide(here, bouncing.belief());
        assertNotEquals(new Action.Step(back), decided.action(), decided.decision().toString());
        for (RunLog.Choice choice : decided.decision().alternatives()) {
            assertNotEquals(new Action.Step(back), choice.action(), "not even as an alternative");
        }
        Brain.Decided fresh = brain().decide(here, brain().update(here, null));
        assertEquals(new Action.Step(back), fresh.action(), "without the bounces it walks that Step");
    }

    /** The Brain's Step onto the stock beside the hero, handed back, and the belief after it. */
    private static Belief walked(Brain brain, Observation beside) {
        Belief seen = brain.update(beside, null);
        Brain.Decided decided = brain.decide(beside, seen);
        assertEquals("shop", decided.decision().policy(), decided.decision().toString());
        return brain.handed(beside, seen, decided);
    }

    @Test
    @DisplayName("the trade window the shop Policy's Step opened is answered with the buy button")
    void bought_at_the_window() {
        Observation beside = shop(450, RATION, 100, "#.@S..#");
        Brain brain = brain();
        Belief walked = walked(brain, beside);
        Observation window = asked(beside, RATION, List.of("Buy for 100g"));
        Brain.Decided answered = brain.decide(window, brain.update(window, walked));
        assertEquals(new Action.AnswerPrompt(0), answered.action(), answered.decision().toString());
        assertEquals("buy: " + RATION + " 100", answered.decision().chosen().why());
    }

    @Test
    @DisplayName("a trade window the Brain did not open is left")
    void a_trade_window_the_brain_did_not_open_is_left() {
        Observation beside = shop(450, RATION, 100, "#.@S..#");
        Observation window = asked(beside, RATION, List.of("Buy for 100g"));
        Brain brain = brain();
        assertEquals(new Action.DismissPrompt(), brain.decide(window, brain.update(window, null)).action(),
                "the last Action was not a Step or a Buy");
    }

    @Test
    @DisplayName("a window opened by a Step onto stock the Policy does not want is left")
    void stock_not_wanted_is_left() {
        Observation beside = shop(450, "longsword", 300, "#.@S..#");
        Brain brain = brain();
        Belief seen = brain.update(beside, null);
        Belief stepped = brain.handed(beside, seen, new Brain.Decided(new Action.Step(beside.hero().cell() + 1),
                brain.decide(beside, seen).decision(), List.of(), ""));
        Observation window = asked(beside, "longsword", List.of("Buy for 300g"));
        assertEquals(new Action.DismissPrompt(), brain.decide(window, brain.update(window, stepped)).action());
    }

    @Test
    @DisplayName("nothing is bought above the gold held")
    void nothing_is_bought_above_the_gold_held() {
        Observation screen = shop(99, RATION, 100, "#@...S.#");
        Brain brain = brain();
        Brain.Decided decided = brain.decide(screen, brain.update(screen, null));
        assertNotEquals("shop", decided.decision().policy());
    }

    @Test
    @DisplayName("food is not bought by a hero who carries enough")
    void enough_food_is_carried() {
        ItemView food = new ItemView(ItemKind.FOOD, "ration of food", 3, false, 0, false, false, "", EquipSlot.NONE,
                List.of("DROP", "THROW", "EAT"), "EAT");
        Observation screen = shop(450, RATION, 100, "#@...S.#", food);
        Brain brain = brain();
        assertNotEquals("shop", brain.decide(screen, brain.update(screen, null)).decision().policy());
    }

    @Test
    @DisplayName("an unnamed potion is not bought as healing")
    void an_unnamed_potion_is_not_bought_as_healing() {
        Observation unnamed = shop(450, "amber potion", 300, "#@...S.#");
        Brain brain = brain();
        assertNotEquals("shop", brain.decide(unnamed, brain.update(unnamed, null)).decision().policy());
        Observation named = shop(450, "potion of healing", 300, "#@...S.#");
        assertEquals("shop", brain.decide(named, brain.update(named, null)).decision().policy());
    }

    @Test
    @DisplayName("no Policy but the shop is handed a Step onto the stock or a talk with the shopkeeper")
    void a_fallback_step_onto_stock_is_not_repeated() {
        Observation screen = shop(0, RATION, 100, "#@SK...#");
        for (long seed = 1; seed <= 80; seed++) {
            Brain brain = new Brain(FightPolicyTest.KNOWLEDGE, Screens.WEIGHTS, seed);
            Brain.Decided decided = brain.decide(screen, brain.update(screen, null));
            assertNotEquals("shop", decided.decision().policy());
            if (decided.action() instanceof Action.Step step) {
                assertNotEquals(screen.hero().cell() + 1, step.cell(), "not onto the stock, seed " + seed);
            }
            assertTrue(!(decided.action() instanceof Action.Interact), "not a talk, seed " + seed + ": " + decided.action());
        }
    }

    /** {@code screen} with the trade window up, titled {@code title} with {@code labels}. */
    private static Observation asked(Observation screen, String title, List<String> labels) {
        HeaderSection was = screen.header();
        HeaderSection header = new HeaderSection(was.version(), was.upstreamTag(), was.codexVersion(), was.heroClass(),
                was.challenges(), was.depth(), was.branch(), was.sealed(), was.oracle(), PromptKind.SHOP);
        HeapView heap = screen.map().heaps().isEmpty() ? null : screen.map().heaps().get(0);
        List<HeapView> heaps = new ArrayList<>();
        if (heap != null) {
            heaps.add(new HeapView(screen.hero().cell(), heap.kind(), heap.hidden(), heap.item(), heap.price(), heap.category()));
        }
        MapSection was2 = screen.map();
        MapSection map = new MapSection(was2.width(), was2.height(), was2.tiles(), was2.fog(), was2.traps(), heaps,
                was2.blobs(), was2.feeling(), was2.transitions());
        Observation bare = new Observation(header, map, screen.actors(), screen.hero(), screen.inventory(), screen.journal(),
                screen.log(), ActionsSection.NONE, new PromptSection(PromptKind.SHOP, title, "", labels));
        return bare.withActions(ValidActions.of(bare));
    }
}
