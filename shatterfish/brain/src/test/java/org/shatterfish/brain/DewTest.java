package org.shatterfish.brain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.shatterfish.api.Action;
import org.shatterfish.api.Belief;
import org.shatterfish.api.EquipSlot;
import org.shatterfish.api.HeapKind;
import org.shatterfish.api.HeapView;
import org.shatterfish.api.Hunger;
import org.shatterfish.api.ItemKind;
import org.shatterfish.api.ItemView;
import org.shatterfish.api.Observation;
import org.shatterfish.api.Tile;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The waterskin as a rest of one turn (issue #219, the food plan): a drink from a skin that holds a drop
 * stands in for the rest that would cost a turn a hit point's tenth, at the descent, after a test, before a
 * chasm and in a fight; a dewdrop is taken at full health while the skin has room.
 */
class DewTest {

    /** The Warrior's waterskin as the pack draws it holding {@code drops} of 20 (Waterskin.java:47, :74-78, :193). */
    static ItemView skin(int drops) {
        List<String> actions = drops > 0 ? List.of("DRINK", "DROP", "THROW") : List.of("DROP", "THROW");
        return new ItemView(ItemKind.OTHER, "waterskin", 1, false, 0, false, false, drops + "/20", EquipSlot.NONE,
                actions, "DRINK");
    }

    private static Brain brain() {
        return new Brain(Screens.CODEX, Screens.WEIGHTS, 5L);
    }

    /** The hero beside the exit of a spent floor at {@code hp} of 20, holding {@code items}. */
    private static Observation beside(int hp, ItemView... items) {
        return DescendPolicyTest.hero(ExplorePolicyTest.screen(2, "#########", "#.....@>#", "#########"), hp, 20,
                Hunger.NONE, items);
    }

    @Test
    @DisplayName("hurt beside the exit with drops in the waterskin, the hero drinks them instead of resting ten turns a hit point")
    void drinks_at_the_descent() {
        Observation screen = beside(8, skin(6));
        Brain.Decided decided = brain().decide(screen, DescendPolicyTest.spent(2, 10, 1, 0).belief());
        assertEquals(Descend.NAME, decided.decision().policy());
        assertTrue(drinksSkin(decided.action()), decided.action().toString());
        assertEquals("dew: descent", decided.decision().chosen().why());
    }

    @Test
    @DisplayName("an empty skin offers no drink, and a hero at full health has nothing to drink for: the rest and the Step are as before")
    void empty_or_healthy() {
        Brain.Decided empty = brain().decide(beside(8, skin(0)), DescendPolicyTest.spent(2, 10, 1, 0).belief());
        assertEquals(new Action.Rest(true), empty.action());
        assertEquals("rest: descent", empty.decision().chosen().why());
        Brain.Decided healthy = brain().decide(beside(20, skin(6)), DescendPolicyTest.spent(2, 10, 1, 0).belief());
        assertTrue(healthy.action() instanceof Action.Step, healthy.action().toString());
    }

    @Test
    @DisplayName("a starving hero cannot regenerate, so a rest is not offered it, but a drink heals all the same")
    void drinks_starving() {
        Observation starving = DescendPolicyTest.hero(ExplorePolicyTest.screen(2, "#########", "#.....@>#", "#########"),
                8, 20, Hunger.STARVING, skin(6));
        Brain.Decided decided = brain().decide(starving, DescendPolicyTest.spent(2, 10, 1, 0).belief());
        assertEquals("dew: descent", decided.decision().chosen().why());
    }

    /** One dewdrop on cell 3 of a six-cell room, the hero on cell 1 at {@code hp} of 20, holding {@code items}. */
    private static Observation dew(int hp, ItemView... items) {
        return Screens.floor(1, Screens.heroAt(1, 10, hp, 20), Collections.nCopies(6, Tile.EMPTY),
                List.of(new HeapView(3, HeapKind.HEAP, false, "dewdrop", 0, "")), List.of(items),
                new Action.Step(0), new Action.Step(2));
    }

    /** A drink from the waterskin, spelled out here so that the test stands on the screen alone. */
    private static boolean drinksSkin(Action action) {
        return action instanceof Action.UseItem use && use.item().name().equals("waterskin") && use.action().equals("DRINK");
    }

    @Test
    @DisplayName("a dewdrop at full health is gone for while the skin has room, and not once it is full or the hero has none")
    void dewdrop_at_full_health() {
        Pickup pickup = new Pickup(new Evaluation(Screens.WEIGHTS), Screens.CODEX);
        Observation roomy = dew(20, skin(5));
        assertEquals(new Action.Step(2), pickup.choose(roomy, Memory.START, roomy.actions().actions(), Stream.at(1, 1)).action());
        Observation full = dew(20, skin(20));
        assertNull(pickup.choose(full, Memory.START, full.actions().actions(), Stream.at(1, 1)));
        Observation bare = dew(20);
        assertNull(pickup.choose(bare, Memory.START, bare.actions().actions(), Stream.at(1, 1)));
    }

    @Test
    @DisplayName("hurt in a fight with no potion, the hero drinks the skin, and the drink starts no wait for a heal to land")
    void drinks_in_a_fight() {
        Observation screen = HealPolicyTest.fight(3, "#@r...#", skin(10));
        Brain brain = new Brain(FightPolicyTest.KNOWLEDGE, Screens.WEIGHTS, 9L);
        Belief belief = brain.update(screen, null);
        Brain.Decided decided = brain.decide(screen, belief);
        assertEquals(Heal.NAME, decided.decision().policy());
        assertTrue(drinksSkin(decided.action()), decided.action().toString());
        Belief after = brain.handed(screen, belief, decided);
        assertEquals(-1, Memory.of(after).drank(), "a drink from the skin heals at once");
        assertFalse(drinksSkin(new Action.Rest(true)));
    }
}
