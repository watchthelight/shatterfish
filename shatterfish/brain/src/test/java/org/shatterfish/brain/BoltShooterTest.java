package org.shatterfish.brain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.shatterfish.api.Action;
import org.shatterfish.api.Belief;
import org.shatterfish.api.Codex;
import org.shatterfish.api.Observation;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Story 10.54: against an enemy that zaps a bolt along a line (the DM-100), an unfavourable fight is never walked away
 * from along that line. The hero closes to melee, or steps out of the line when that costs fewer bolts. Screens are drawn
 * as in {@link FightPolicyTest}; {@code r} is renamed to the shooter under test with {@link HealPolicyTest#named}.
 */
class BoltShooterTest {

    private static final String DM = "DM-100";

    /** The DM-100 as the Codex has it (DM100.java: 20 hit points, accuracy 11, evasion 8, damage 2 to 8, armour 0 to 4). */
    private static final Codex.Knowledge DM_KNOWLEDGE = withThreat(new Codex.Threat(DM, 20, 11, 8, 2, 8, 0, 4));

    /** A DM-100 a level-one hero beats easily: only for the control that the rule leaves a favourable fight alone. */
    private static final Codex.Knowledge WEAK_KNOWLEDGE = withThreat(new Codex.Threat(DM, 3, 5, 0, 1, 2, 0, 0));

    private static Codex.Knowledge withThreat(Codex.Threat threat) {
        Codex.Knowledge base = FightPolicyTest.KNOWLEDGE;
        List<Codex.Threat> threats = new ArrayList<>(base.threats());
        threats.add(threat);
        return new Codex.Knowledge(base.manifest(), base.families(), base.rooms(), base.guarantees(), threats, base.weapons(),
                base.armours(), base.immovable(), base.bestiary());
    }

    /** A depth-7 screen from rows of text, the hero at {@code hp} of 20, every {@code r} a DM-100. */
    private static Observation screen(int hp, String... rows) {
        return HealPolicyTest.named(FightPolicyTest.screen(7, hp, false, "worn shortsword", rows), DM);
    }

    private static Brain.Decided decide(Codex.Knowledge knowledge, Observation screen) {
        Brain brain = new Brain(knowledge, Screens.WEIGHTS, 9L);
        Belief belief = Screens.drive(brain, screen);
        Brain.Decided decided = brain.decide(screen, belief);
        assertTrue(screen.actions().actions().contains(decided.action()), "only an Action the screen offers: " + decided.action());
        return decided;
    }

    private static String why(Brain.Decided decided) {
        return decided.decision().chosen().why();
    }

    private static int cell(Observation screen, int x, int y) {
        return x + y * screen.map().width();
    }

    private static int distance(Observation screen, int cell) {
        return Fight.nearest(screen.map(), cell, Fight.enemies(screen, DM_KNOWLEDGE));
    }

    private static final String[] OPEN_ROOM = {
            "###########",
            "#.........#",
            "#..@....r.#",
            "#.........#",
            "###########"};

    @Test
    @DisplayName("hurt in the open with a DM-100 across the room, the hero closes on it; it does not walk away along the bolt line")
    void closes_in_the_open() {
        Observation open = screen(5, OPEN_ROOM);
        assertFalse(Fight.favourable(open, DM_KNOWLEDGE, Fight.enemies(open, DM_KNOWLEDGE)), "the fight is not favourable");
        Brain.Decided decided = decide(DM_KNOWLEDGE, open);
        assertEquals(Fight.NAME, decided.decision().policy());
        assertTrue(why(decided).startsWith(Fight.CLOSE), decided.decision().toString());
        Action.Step step = (Action.Step) decided.action();
        assertTrue(distance(open, step.cell()) < distance(open, open.hero().cell()), "the step closes on it");
    }

    @Test
    @DisplayName("the Brain knows the shooter by the bestiary's tags, not by its name")
    void by_tag_not_by_name() {
        Codex.Knowledge knowledge = DM_KNOWLEDGE;
        assertTrue(Bestiary.boltShooter(knowledge, 7, 0, DM));
        assertFalse(Bestiary.boltShooter(knowledge, 1, 0, "marsupial rat"));
        assertFalse(Bestiary.boltShooter(knowledge, 3, 0, "sewer crab"));
        assertFalse(Bestiary.boltShooter(knowledge, 7, 0, "evil eye"), "an eye flies");
    }

    @Test
    @DisplayName("a cell out of its line one step away is taken, and costs no bolt")
    void steps_out_of_the_line() {
        Observation corner = screen(5,
                "###########",
                "#..@.....r#",
                "###.#######",
                "###.#######",
                "###########");
        Brain.Decided decided = decide(DM_KNOWLEDGE, corner);
        assertEquals(Fight.NAME, decided.decision().policy());
        assertEquals(new Action.Step(cell(corner, 3, 2)), decided.action(), decided.decision().toString());
        assertEquals("cover 1", why(decided));
    }

    @Test
    @DisplayName("a cell out of the line that is as far as the shooter is not worth the bolts: the hero closes")
    void cover_no_nearer_than_the_shooter_is_not_taken() {
        Observation far = screen(5,
                "###########",
                "#.........#",
                "#...@.r...#",
                "#.#########",
                "###########");
        Brain.Decided decided = decide(DM_KNOWLEDGE, far);
        assertTrue(why(decided).startsWith(Fight.CLOSE), decided.decision().toString());
    }

    @Test
    @DisplayName("hurt and beside a DM-100 the hero strikes back instead of walking away along its line")
    void strikes_back_when_adjacent() {
        Observation beside = screen(5,
                "###########",
                "#.........#",
                "#..@r.....#",
                "#.........#",
                "###########");
        Brain.Decided decided = decide(DM_KNOWLEDGE, beside);
        assertEquals(new Action.Attack(cell(beside, 4, 2)), decided.action(), decided.decision().toString());
    }

    @Test
    @DisplayName("control: the same open room with a brute, which does not shoot, is still retreated from")
    void control_a_brute_is_still_retreated_from() {
        Observation brute = FightPolicyTest.screen(7, 5, false, "worn shortsword",
                "###########",
                "#.........#",
                "#..@....B.#",
                "#.........#",
                "###########");
        Brain.Decided decided = decide(DM_KNOWLEDGE, brute);
        assertTrue(why(decided).startsWith("retreat "), decided.decision().toString());
    }

    @Test
    @DisplayName("control: a healthy hero against a DM-100 it beats is not told to cover or to close, it approaches as before")
    void control_a_favourable_fight_is_unchanged() {
        Observation open = screen(20, OPEN_ROOM);
        assertTrue(Fight.favourable(open, WEAK_KNOWLEDGE, Fight.enemies(open, WEAK_KNOWLEDGE)));
        Brain.Decided decided = decide(WEAK_KNOWLEDGE, open);
        assertTrue(why(decided).startsWith("approach "), decided.decision().toString());
    }

    @Test
    @DisplayName("control: a DM-100 asleep across the room is no shooter in view, so nothing is closed on or hidden from")
    void control_asleep_fires_nothing() {
        Observation open = HealPolicyTest.asleep(screen(5, OPEN_ROOM));
        Brain.Decided decided = decide(DM_KNOWLEDGE, open);
        assertFalse(why(decided).startsWith(Fight.CLOSE) || why(decided).startsWith(Fight.COVER), decided.decision().toString());
    }

    @Test
    @DisplayName("control: with no line to the hero (a wall between them) the rule does not apply")
    void control_no_line_no_rule() {
        Observation walled = screen(5,
                "###########",
                "#...#.....#",
                "#.@.#...r.#",
                "#...#.....#",
                "###########");
        Brain.Decided decided = decide(DM_KNOWLEDGE, walled);
        assertFalse(why(decided).startsWith(Fight.CLOSE) || why(decided).startsWith(Fight.COVER), decided.decision().toString());
    }

    @Test
    @DisplayName("on the stairs the hero leaves by them, as before: the stairs break contact")
    void stairs_still_taken() {
        Observation stairs = screen(5,
                "###########",
                "#.........#",
                "#..U....r.#",
                "#.........#",
                "###########");
        Brain.Decided decided = decide(DM_KNOWLEDGE, stairs);
        assertEquals(new Action.Ascend(), decided.action(), decided.decision().toString());
    }

    @Test
    @DisplayName("a line is cut by a wall between them and by a character in the way, not by a cell never shown")
    void exposure_is_by_what_is_shown() {
        Observation clear = screen(5, OPEN_ROOM);
        assertTrue(Fight.exposed(clear, cell(clear, 8, 2), cell(clear, 3, 2)));
        Observation walled = screen(5,
                "###########",
                "#...#.....#",
                "#.@.#...r.#",
                "#...#.....#",
                "###########");
        assertFalse(Fight.exposed(walled, cell(walled, 8, 2), cell(walled, 2, 2)));
        Observation unseen = screen(5,
                "###########",
                "#.........#",
                "#.@  ...r.#",
                "#.........#",
                "###########");
        assertTrue(Fight.exposed(unseen, cell(unseen, 8, 2), cell(unseen, 2, 2)), "a cell never shown may be open");
        Observation crowded = screen(5,
                "###########",
                "#.........#",
                "#.@..r.r..#",
                "#.........#",
                "###########");
        assertFalse(Fight.exposed(crowded, cell(crowded, 7, 2), cell(crowded, 2, 2)), "a character in the way cuts the line");
        assertTrue(Fight.exposed(crowded, cell(crowded, 5, 2), cell(crowded, 2, 2)), "the nearer one has the line");
    }
}
