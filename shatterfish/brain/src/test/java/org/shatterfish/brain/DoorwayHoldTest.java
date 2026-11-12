package org.shatterfish.brain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.shatterfish.api.Action;
import org.shatterfish.api.Belief;
import org.shatterfish.api.Observation;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Fight a pack from a doorway (story 10.52, ADR-0019). The first two tests fail on main: with three brutes closing
 * on a hero a corridor away, main walks away from the nearest one and keeps walking (or, at the far end of the
 * corridor, is cornered), so it neither goes to the corridor cell that one at a time can reach to hold it, nor
 * stops in it. The rest are the controls: where no such cell exists, where the enemies are there first, one enemy,
 * a favourable pack, a faster enemy, the stairs, and the bound on the hold.
 */
class DoorwayHoldTest {

    private static Brain brain() {
        return new Brain(FightPolicyTest.KNOWLEDGE, Screens.WEIGHTS, 9L);
    }

    private static Brain.Decided after(Observation... screens) {
        Brain brain = brain();
        Belief belief = Screens.drive(brain, screens);
        Brain.Decided decided = brain.decide(screens[screens.length - 1], belief);
        assertTrue(screens[screens.length - 1].actions().actions().contains(decided.action()),
                "only an Action the screen offers: " + decided.action());
        return decided;
    }

    private static List<Brain.Decided> each(Observation... screens) {
        Brain brain = brain();
        Belief belief = null;
        List<Brain.Decided> all = new ArrayList<>();
        for (Observation screen : screens) {
            belief = brain.update(screen, belief);
            Brain.Decided decided = brain.decide(screen, belief);
            all.add(decided);
            belief = brain.handed(screen, belief, decided);
        }
        return all;
    }

    private static String why(Brain.Decided decided) {
        return decided.decision().chosen().why();
    }

    private static int cell(Observation screen, int x, int y) {
        return x + y * screen.map().width();
    }

    private static boolean unfavourable(Observation screen) {
        return !Fight.favourable(screen, FightPolicyTest.KNOWLEDGE, Fight.enemies(screen, FightPolicyTest.KNOWLEDGE));
    }

    @Test
    @DisplayName("three brutes closing across a room, a corridor five steps west: the hero walks toward the cell in the corridor that one at a time can reach")
    void walks_to_the_corridor() {
        // The cell at x = 3 of the corridor has two neighbours; the hero is five steps from it, the nearest brute two cells off.
        Observation room = FightPolicyTest.screen(20, false,
                "###################",
                "#####.............#",
                "........@.B.B.B...#",
                "#####.............#",
                "###################");
        assertTrue(unfavourable(room));
        assertEquals(3, Fight.enemies(room, FightPolicyTest.KNOWLEDGE).size());
        Brain.Decided decided = after(room);
        assertEquals(Fight.NAME, decided.decision().policy());
        // Straight west or the diagonal up to the row above are both five-step ways to the cell: either is toward the corridor.
        assertTrue(decided.action() instanceof Action.Step step && step.cell() % 19 == 7, decided.decision().toString());
        assertEquals("doorway 5", why(decided), decided.decision().toString());
    }

    @Test
    @DisplayName("standing in the corridor with the pack coming, the hero holds the cell, and attacks whatever steps beside it")
    void holds_then_attacks() {
        Observation corridor = FightPolicyTest.screen(20, false,
                "###################",
                "#####.............#",
                "...@...B.B.B......#",
                "#####.............#",
                "###################");
        assertTrue(unfavourable(corridor));
        Brain.Decided held = after(corridor);
        assertEquals(new Action.Wait(), held.action(), held.decision().toString());
        assertEquals("hold: doorway", why(held));

        Observation adjacent = FightPolicyTest.screen(20, false,
                "###################",
                "#####.............#",
                "...@B..B..B.......#",
                "#####.............#",
                "###################");
        Brain.Decided hit = after(adjacent);
        assertEquals(new Action.Attack(cell(adjacent, 4, 2)), hit.action(), hit.decision().toString());
        assertTrue(why(hit).startsWith("attack: "), why(hit));
    }

    @Test
    @DisplayName("control: a closed room with no corridor, the pack is retreated from as before")
    void no_doorway_no_change() {
        Observation closed = FightPolicyTest.screen(20, false,
                "###########",
                "#.........#",
                "#...@.B.B.#",
                "#.......B.#",
                "#.........#",
                "###########");
        assertTrue(unfavourable(closed));
        Brain.Decided decided = after(closed);
        assertTrue(why(decided).startsWith("retreat "), decided.decision().toString());
    }

    @Test
    @DisplayName("control: a corridor the pack reaches first is not walked to")
    void enemies_there_first() {
        Observation late = FightPolicyTest.screen(20, false,
                "###################",
                "#####.............#",
                "....BB..@.........#",
                "#####.B...........#",
                "###################");
        Brain.Decided decided = after(late);
        assertFalse(why(decided).startsWith("doorway "), decided.decision().toString());
        assertFalse(why(decided).startsWith("hold: doorway"), decided.decision().toString());
    }

    @Test
    @DisplayName("control: a corridor whose walls were never seen is not a doorway, the cells beside it may be open")
    void unseen_walls_are_open() {
        Observation unseen = FightPolicyTest.screen(20, false,
                "###################",
                "#####.............#",
                "...@...B.B.B......#",
                "     .............#",
                "###################");
        Brain.Decided decided = after(unseen);
        assertFalse(why(decided).startsWith("hold: doorway"), decided.decision().toString());
    }

    @Test
    @DisplayName("control: one enemy is not a pack, however good the corridor")
    void one_is_not_a_pack() {
        Observation lone = FightPolicyTest.screen(20, false,
                "###################",
                "#####.............#",
                "...@.......B......#",
                "#####.............#",
                "###################");
        Brain.Decided decided = after(lone);
        assertFalse(why(decided).startsWith("doorway "), decided.decision().toString());
        assertFalse(why(decided).startsWith("hold: doorway"), decided.decision().toString());
    }

    @Test
    @DisplayName("control: a favourable pack (two rats) is left to the old chokepoint, not this rule")
    void favourable_is_untouched() {
        Observation rats = FightPolicyTest.screen(20, false,
                "############",
                "#####......#",
                "....@..r...#",
                "#####...r..#",
                "############");
        assertEquals("chokepoint 2", why(after(rats)));
    }

    @Test
    @DisplayName("control: the stairs next door are still the retreat, and the pack is left behind")
    void stairs_still_win() {
        Observation stairs = FightPolicyTest.screen(20, false,
                "###################",
                "#####.............#",
                "...<@......B.B.B..#",
                "#####.............#",
                "###################");
        assertEquals("retreat: stairs", why(after(stairs)));
    }

    @Test
    @DisplayName("a faster enemy near: a corridor two steps off is walked to, one five steps off is not")
    void faster_enemy_short_walk_only() {
        Observation near = FightPolicyTest.screen(3, 20, false, "worn shortsword",
                "###################",
                "#####.............#",
                ".....@....C.C.C...#",
                "#####.............#",
                "###################");
        assertTrue(unfavourable(near));
        Brain.Decided close = after(near);
        assertEquals(new Action.Step(cell(near, 4, 2)), close.action(), close.decision().toString());
        assertEquals("doorway 2", why(close));

        Observation far = FightPolicyTest.screen(3, 20, false, "worn shortsword",
                "###################",
                "#####.............#",
                "........@.C.C.C...#",
                "#####.............#",
                "###################");
        Brain.Decided late = after(far);
        assertFalse(why(late).startsWith("doorway "), late.decision().toString());
    }

    @Test
    @DisplayName("a held doorway is held at most HOLDS waits in a row, then the old rules go on")
    void hold_is_bounded() {
        List<Observation> screens = new ArrayList<>();
        for (int step = 0; step < 6; step++) {
            char[] row = "...@..............#".toCharArray();
            row[Math.max(5, 9 - step)] = 'B';
            row[Math.max(6, 11 - step)] = 'B';
            row[Math.max(7, 13 - step)] = 'B';
            screens.add(FightPolicyTest.screen(20, false, "###################", "#####.............#", new String(row),
                    "#####.............#", "###################"));
        }
        List<Brain.Decided> all = each(screens.toArray(new Observation[0]));
        for (int i = 0; i < Fight.HOLDS; i++) {
            assertEquals("hold: doorway", why(all.get(i)), i + ": " + all.get(i).decision());
        }
        assertFalse(why(all.get(Fight.HOLDS)).startsWith("hold: doorway"), all.get(Fight.HOLDS).decision().toString());
    }
}
