package org.shatterfish.brain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.shatterfish.api.Action;
import org.shatterfish.api.Belief;
import org.shatterfish.api.Observation;

/**
 * Story 10.11: a thief steals with the hit that lands and then runs (Thief.java:128-133, :146-160), and what it carries
 * is gone once it is out of view and six cells away (Thief.java:197-223), so it is the first target when it stands
 * beside the hero with another enemy that would die sooner.
 */
class ThiefPriorityTest {

    private static int cell(Observation screen, int x, int y) {
        return x + y * screen.map().width();
    }

    private static Brain.Decided after(Observation screen) {
        Brain brain = new Brain(FightPolicyTest.KNOWLEDGE, Screens.WEIGHTS, 9L);
        Belief belief = Screens.drive(brain, screen);
        return brain.decide(screen, belief);
    }

    @Test
    @DisplayName("a rat that would die sooner and a thief beside the hero: the thief is hit first")
    void thief_before_the_rat() {
        Observation screen = FightPolicyTest.screen(6, 20, false, "worn shortsword",
                "#######",
                "#.rV..#",
                "#..@..#",
                "#.....#",
                "#######");
        Brain.Decided decided = after(screen);
        assertEquals(new Action.Attack(cell(screen, 3, 1)), decided.action(), decided.decision().toString());
        assertEquals("attack: crazy thief", decided.decision().chosen().why());
    }

    @Test
    @DisplayName("with no thief beside the hero the soonest kill is hit as before")
    void no_thief_no_change() {
        Observation screen = FightPolicyTest.screen(6, 20, false, "worn shortsword",
                "#######",
                "#.rB..#",
                "#..@..#",
                "#.....#",
                "#######");
        Brain.Decided decided = after(screen);
        assertTrue(decided.decision().chosen().why().startsWith("attack: marsupial rat")
                || decided.decision().chosen().why().startsWith("cornered") || decided.decision().chosen().why().startsWith("retreat"),
                decided.decision().toString());
    }

    @Test
    @DisplayName("a thief that is not beside the hero is no reason to step toward it first")
    void thief_far_off() {
        Observation screen = FightPolicyTest.screen(6, 20, false, "worn shortsword",
                "#########",
                "#.r.....#",
                "#..@..V.#",
                "#.......#",
                "#########");
        Brain.Decided decided = after(screen);
        assertEquals(new Action.Attack(cell(screen, 2, 1)), decided.action(), decided.decision().toString());
    }
}
