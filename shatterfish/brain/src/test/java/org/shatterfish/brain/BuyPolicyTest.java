package org.shatterfish.brain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.shatterfish.api.Action;
import org.shatterfish.api.ActorView;
import org.shatterfish.api.ActorsSection;
import org.shatterfish.api.Alignment;
import org.shatterfish.api.Emote;
import org.shatterfish.api.Fog;
import org.shatterfish.api.HeapKind;
import org.shatterfish.api.HeapView;
import org.shatterfish.api.HeroClass;
import org.shatterfish.api.HeroSection;
import org.shatterfish.api.HeroSubclass;
import org.shatterfish.api.Hunger;
import org.shatterfish.api.JournalSection;
import org.shatterfish.api.MapSection;
import org.shatterfish.api.Observation;
import org.shatterfish.api.PromptKind;
import org.shatterfish.api.PromptSection;
import org.shatterfish.api.QuickslotView;
import org.shatterfish.api.Tile;
import org.shatterfish.api.ValidActions;
import org.shatterfish.api.HeaderSection;
import org.shatterfish.api.InventorySection;
import org.shatterfish.api.LogSection;
import org.shatterfish.api.ObservationCodec;
import org.shatterfish.api.Feeling;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The buy Policy (story 10.53): a ration or a named potion of healing the hero can pay for is walked to and bought
 * from a calm screen; anything dearer than the gold held, or a potion that shows only its colour, is left on the shelf.
 * Everything goes through {@link Brain#decide}.
 */
class BuyPolicyTest {

    static final int WIDTH = 9;

    /** The shop heap's cell and the hero's, on a 9 by 5 room walled round. */
    static final int STOCK = 13;
    static final int HERO = 11;

    /** A room with the hero on {@code hero} holding {@code gold}, one heap for sale, and the shopkeeper on {@code keeper} (or -1). */
    static Observation room(int hero, int gold, HeapView heap, int keeper, PromptKind prompt, List<String> labels) {
        List<Tile> tiles = new ArrayList<>(Collections.nCopies(WIDTH * 5, Tile.EMPTY));
        for (int x = 0; x < WIDTH; x++) {
            tiles.set(x, Tile.WALL);
            tiles.set(x + 4 * WIDTH, Tile.WALL);
        }
        for (int y = 0; y < 5; y++) {
            tiles.set(y * WIDTH, Tile.WALL);
            tiles.set(y * WIDTH + WIDTH - 1, Tile.WALL);
        }
        HeroSection who = new HeroSection(hero, "", HeroSubclass.NONE, "", 1, 0, 1, 20, 20, 0, 10, 0, gold, 0,
                Hunger.NONE, List.of(), List.of(), List.of(0, 0, 0, 0),
                Collections.nCopies(HeroSection.QUICKSLOTS, new QuickslotView("", false)));
        HeaderSection header = new HeaderSection(ObservationCodec.SCHEMA_VERSION, "v4.0.0", "", HeroClass.WARRIOR,
                List.of(), 6, 0, false, false, prompt);
        MapSection map = new MapSection(WIDTH, 5, tiles, Collections.nCopies(tiles.size(), Fog.VISIBLE), List.of(),
                List.of(heap), List.of(), Feeling.NONE, List.of());
        List<ActorView> actors = keeper < 0 ? List.of()
                : List.of(new ActorView(keeper, "shopkeeper", Alignment.NEUTRAL, 5, false, Emote.NONE, List.of()));
        PromptSection window = prompt == PromptKind.NONE ? PromptSection.NONE
                : new PromptSection(prompt, "Ration", "", labels);
        Observation bare = new Observation(header, map, new ActorsSection(actors), who, new InventorySection(List.of()),
                new JournalSection(List.of(), List.of()), new LogSection(List.of()),
                org.shatterfish.api.ActionsSection.NONE, window);
        return bare.withActions(ValidActions.of(bare));
    }

    static HeapView stock(String item, int price) {
        return new HeapView(STOCK, HeapKind.FOR_SALE, false, item, price, "");
    }

    static Observation calm(int gold, HeapView heap) {
        return room(HERO, gold, heap, 16, PromptKind.NONE, List.of());
    }

    private static Brain.Decided decide(Observation observation) {
        Brain brain = new Brain(Screens.CODEX, Screens.WEIGHTS, 3L);
        return brain.decide(observation, brain.update(observation, null));
    }

    @Test
    @DisplayName("a ration it can afford is walked to and bought")
    void a_ration_it_can_afford_is_walked_to_and_bought() {
        Brain brain = new Brain(Screens.CODEX, Screens.WEIGHTS, 3L);
        Observation walk = room(10, 150, stock("small food ration", 100), 16, PromptKind.NONE, List.of());
        Brain.Decided decided = brain.decide(walk, brain.update(walk, null));
        assertEquals("buy", decided.decision().policy(), decided.decision().toString());
        assertEquals(new Action.Step(11), decided.action(), "toward the stock");

        Observation near = calm(150, stock("small food ration", 100));
        Brain.Decided onto = decide(near);
        assertEquals("buy", onto.decision().policy(), onto.decision().toString());
        assertEquals(new Action.Step(12), onto.action(), "two cells off, one Step nearer");

        Observation beside = room(12, 150, stock("small food ration", 100), 16, PromptKind.NONE, List.of());
        Brain.Decided step = decide(beside);
        assertEquals(new Action.Step(STOCK), step.action(), "the Step onto the stock opens the window");
        assertTrue(step.decision().chosen().why().startsWith("buy: "), step.decision().toString());

        Observation on = room(STOCK, 150, stock("small food ration", 100), 16, PromptKind.NONE, List.of());
        assertEquals(new Action.Buy(STOCK), decide(on).action(), "standing on it, the click that opens the window");

        Observation window = room(STOCK, 150, stock("small food ration", 100), 16, PromptKind.SHOP,
                List.of("Buy for 100g"));
        Brain brain2 = new Brain(Screens.CODEX, Screens.WEIGHTS, 3L);
        org.shatterfish.api.Belief belief = brain2.update(beside, null);
        belief = brain2.handed(beside, belief, new Brain.Decided(new Action.Step(STOCK), null, List.of(), ""));
        belief = brain2.update(window, belief);
        Brain.Decided answer = brain2.decide(window, belief);
        assertEquals(new Action.AnswerPrompt(0), answer.action(), "and the button it opened the window for is pressed");
        assertEquals("answer-prompt", answer.decision().policy());
    }

    @Test
    @DisplayName("nothing is bought above the gold held")
    void nothing_is_bought_above_the_gold_held() {
        Observation poor = room(12, 99, stock("small food ration", 100), 16, PromptKind.NONE, List.of());
        Brain.Decided decided = decide(poor);
        assertNotEquals(new Action.Step(STOCK), decided.action(), "99 gold buys no ration at 100");
        assertNotEquals("buy", decided.decision() == null ? "" : decided.decision().policy());

        Observation exact = room(12, 100, stock("small food ration", 100), 16, PromptKind.NONE, List.of());
        assertEquals(new Action.Step(STOCK), decide(exact).action(), "100 gold buys it");
    }

    @Test
    @DisplayName("an unnamed potion is not bought as healing")
    void an_unnamed_potion_is_not_bought_as_healing() {
        Observation colour = room(12, 900, stock("turquoise potion", 300), 16, PromptKind.NONE, List.of());
        Brain.Decided decided = decide(colour);
        assertNotEquals(new Action.Step(STOCK), decided.action(), "a potion shown by its colour is not read as healing");
        assertNotEquals("buy", decided.decision() == null ? "" : decided.decision().policy());

        Observation named = room(12, 900, stock("potion of healing", 300), 16, PromptKind.NONE, List.of());
        assertEquals(new Action.Step(STOCK), decide(named).action(), "the same potion by name is bought");
    }

    @Test
    @DisplayName("the stock is never stepped onto by any other Policy, and the shopkeeper is never clicked")
    void stock_and_shopkeeper_are_withheld_from_the_rest() {
        Observation bare = room(12, 0, stock("small food ration", 100), 21, PromptKind.NONE, List.of());
        Brain brain = new Brain(Screens.CODEX, Screens.WEIGHTS, 5L);
        org.shatterfish.api.Belief belief = null;
        for (int wait = 0; wait < 80; wait++) {
            belief = brain.update(bare, belief);
            Brain.Decided decided = brain.decide(bare, belief);
            assertNotEquals(new Action.Step(STOCK), decided.action(), "wait " + wait);
            assertNotEquals(new Action.Interact(21), decided.action(), "wait " + wait);
            assertNotEquals(new Action.Attack(21), decided.action(), "wait " + wait);
            belief = brain.handed(bare, belief, decided);
        }
    }
}
