package org.shatterfish.brain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The order in which the Brain's Policies are asked is a decision, and this test is the one place it is written down
 * (issue #489). The first Policy to offer an Action wins the wait, so moving a Policy changes what the Brain does,
 * and the order must not be derived from the Brain, which would check the Brain against itself.
 *
 * <p>The order used to be one typed list on one line of {@code PolicyArbitrationTest}, which every story that added a
 * Policy edited, so two such stories merged cleanly and then failed. It is now one line per Policy, sorted by name,
 * and a line states where its Policy ranks relative to others ({@code after}: ranks below that Policy; {@code before}:
 * ranks above that one). The test asks three things of every Brain model:
 * <ul>
 *   <li>every Policy the Brain has is on exactly one line, and no line names a Policy the Brain lacks;</li>
 *   <li>every pair a line states holds in the Brain's order, whether or not the two are neighbours;</li>
 *   <li>every pair of Policies that are neighbours in the Brain's order is stated by some line, so the lines together
 *       fix the whole order and not a part of it.</li>
 * </ul>
 * A story that adds a Policy adds one line that names the Policy it follows and, when it is not the last, the one it
 * precedes; that line covers both of its new neighbouring pairs, and no other line changes. Two stories that add
 * Policies in different places edit different lines and merge. Two that add Policies in the same place leave the
 * pair between their two Policies stated by nobody, so the test fails and names it: a real decision that neither
 * story made, and not a count to be corrected.
 */
class PolicyOrderTest {

    /**
     * One Policy's place. {@code after} and {@code before} are the names of other Policies, or null; {@code why}
     * is the reason the Policy ranks where it does, which a reader must be able to check against its class.
     */
    private record Place(String name, String after, String before, String why) {
    }

    /** Sorted by name, one line each, so that lines added by different stories do not meet. */
    private static final List<Place> PLACES = List.of(
            new Place("answer-prompt", null, "escape", "an open Prompt must be answered before any other Action is valid, so it is asked first"),
            new Place("descend", "tengu", null, "leaves a floor once leaving is worth it, and ranks above explore, which only says when the floor is spent"),
            new Place("douse", "heal", null, "puts out burning by water or bare ground, and declines when an enemy is beside the hero so the fight Policy still gets that wait"),
            new Place("drink", "escape", "heal", "the waterskin is a renewable heal, so it is spent before a potion and before a gamble on an unknown one"),
            new Place("eat", "fight", null, "eats on a calm screen, or while starving with the enemy not beside the hero, so it ranks below the fight Policy"),
            new Place("equip", "open-chest", null, "wears a better piece on a calm screen, after what was picked up and opened"),
            new Place("escape", "answer-prompt", null, "a harmful cloud costs every turn spent in it, so leaving it ranks above healing and fighting"),
            new Place("explore", "descend", null, "uncovers the floor and says when it is spent, which the plunge Policy waits on"),
            new Place("fallback", "plunge", null, "the last resort, which always offers a wait, so nothing ranks below it"),
            new Place("fight", "ranged", "eat", "melee, approach and retreat for what is beside the hero, once the Policies that act at range have declined"),
            new Place("fight-search", "ranged", "fight", "the determinized look-ahead ranks directly above the fight Policy and leaves the wait to it when it declines"),
            new Place("heal", "escape", null, "drinks a known healing potion, and the fight Policy has no drink among its moves, so it ranks above the fight"),
            new Place("lunge", "zap", "pack", "the Duelist's rapier strike on an enemy two cells off, before the fight Policy waits for it to close"),
            new Place("one-ply", "ranged", "fight", "the one-ply model replaces the fight Policy's choice in a fight, so it ranks directly above it"),
            new Place("open-chest", "pick-up", null, "opens a chest from a calm screen, and the pick-up Policy then takes the heap it spills"),
            new Place("pack", "zap", null, "spends known flame, frost or a wand on a strong enemy that is not yet beside the hero"),
            new Place("pick-up", "test-item", null, "fetches heaps from a calm screen, before chests are opened and before the floor is explored"),
            new Place("plunge", "explore", null, "jumps into a chasm only when the explore Policy has nothing left to uncover, above the fallback"),
            new Place("ranged", "shoot", null, "throws a plain missile at an approaching enemy, and the fight Policy takes what is beside the hero"),
            new Place("shoot", "pack", null, "shoots the bow at a distant enemy before any missile is thrown or any blow is struck"),
            new Place("talents", "answer-prompt", "escape", "spending a first-tier talent point takes no game time, so it is taken whenever the screen offers one, once a Prompt is answered"),
            new Place("tengu", "equip", null, "opens the cell of the boss floor with the key, and must come before descend, which would take the entrance stairs"),
            new Place("test-item", "eat", null, "tests unknown items from a calm screen and walks out of its own cloud after, so no walk of the calm Policies ranks above it"),
            new Place("zap", "douse", null, "puts on the Rogue's cloak and the like before the fight Policy strikes from the shadow"));

    private static Map<String, Place> byName() {
        Map<String, Place> byName = new TreeMap<>();
        String previous = "";
        for (Place place : PLACES) {
            assertTrue(previous.compareTo(place.name()) < 0, place.name() + " is out of order: the lines are sorted by name, so that new lines do not meet");
            previous = place.name();
            assertTrue(byName.put(place.name(), place) == null, place.name() + " is on two lines");
            assertTrue(place.why().length() >= 30, place.name() + " needs a reason of some length");
        }
        return byName;
    }

    /** The problems of {@code order} against {@code places}: empty when every statement holds and every neighbour pair is stated. */
    static List<String> problems(List<String> order, List<Place> places) {
        List<String> problems = new ArrayList<>();
        Map<String, Integer> rank = new TreeMap<>();
        for (int i = 0; i < order.size(); i++) {
            rank.put(order.get(i), i);
        }
        TreeSet<String> stated = new TreeSet<>();
        TreeSet<String> lined = new TreeSet<>();
        for (Place place : places) {
            lined.add(place.name());
            if (!rank.containsKey(place.name())) {
                continue;
            }
            if (place.after() != null && rank.containsKey(place.after())) {
                stated.add(place.after() + ">" + place.name());
                if (rank.get(place.after()) > rank.get(place.name())) {
                    problems.add(place.name() + " is stated to rank below " + place.after() + " and ranks above it");
                }
            }
            if (place.before() != null && rank.containsKey(place.before())) {
                stated.add(place.name() + ">" + place.before());
                if (rank.get(place.name()) > rank.get(place.before())) {
                    problems.add(place.name() + " is stated to rank above " + place.before() + " and ranks below it");
                }
            }
        }
        for (String name : order) {
            if (!lined.contains(name)) {
                problems.add(name + " is in the Brain's order and has no line");
            }
        }
        for (int i = 0; i + 1 < order.size(); i++) {
            if (!stated.contains(order.get(i) + ">" + order.get(i + 1))) {
                problems.add("no line states that " + order.get(i) + " ranks above " + order.get(i + 1) + ", which are neighbours");
            }
        }
        return problems;
    }

    @Test
    @DisplayName("every model's order is held by the lines: no Policy without a line, no stated pair broken, no neighbour pair unstated")
    void the_order_is_what_the_lines_say() {
        byName();
        for (Brain.Model model : Brain.Model.values()) {
            List<String> names = Brain.policyNames(model);
            if (model == Brain.Model.BASELINE) {
                // The one-ply and search models need the Codex's hit table, which the test Codex does not carry, so only
                // the baseline can be built here. The other two models' lists are held by the lines alone, not by a build.
                List<String> built = new Brain(Screens.CODEX, Screens.WEIGHTS, 11L, model).policies();
                assertEquals(names, built, "policyNames(" + model + ") is the order the Brain is built in");
            }
            assertEquals(List.of(), problems(names, PLACES), "model " + model);
        }
        TreeSet<String> every = new TreeSet<>();
        for (Brain.Model model : Brain.Model.values()) {
            every.addAll(Brain.policyNames(model));
        }
        assertEquals(every, new TreeSet<>(byName().keySet()), "the lines name exactly the Policies some model has");
    }

    @Test
    @DisplayName("the check bites: a Policy with no line, a stated pair that is false, and two Policies added in one place all fail")
    void the_check_bites() {
        List<String> order = Brain.policyNames(Brain.Model.BASELINE);

        List<Place> without = new ArrayList<>(PLACES);
        without.removeIf(place -> place.name().equals("tengu"));
        assertTrue(problems(order, without).stream().anyMatch(p -> p.startsWith("tengu is in the Brain's order and has no line")),
                "a Policy added to the Brain with no line fails");

        List<String> swapped = new ArrayList<>(order);
        swapped.set(swapped.indexOf("eat"), "test-item");
        swapped.set(swapped.lastIndexOf("test-item"), "eat");
        assertTrue(problems(swapped, PLACES).stream().anyMatch(p -> p.contains("stated to rank")), "a moved Policy fails");

        // Two stories each add a Policy between ranged and fight, each with its own complete line: the lines are
        // consistent one by one, and the pair between the two new Policies is stated by neither.
        List<String> both = new ArrayList<>(order);
        both.add(both.indexOf("fight"), "alpha");
        both.add(both.indexOf("fight"), "beta");
        List<Place> places = new ArrayList<>(PLACES);
        places.add(new Place("alpha", "ranged", "fight", "added by one story between ranged and fight, as a test of the check"));
        places.add(new Place("beta", "ranged", "fight", "added by another story between ranged and fight, as a test of the check"));
        List<String> problems = problems(both, places);
        assertEquals(List.of("no line states that alpha ranks above beta, which are neighbours"), problems);

        // The same two stories in different places pass: the lines do not meet.
        List<String> apart = new ArrayList<>(order);
        apart.add(apart.indexOf("fight"), "alpha");
        apart.add(apart.indexOf("plunge"), "beta");
        List<Place> apartPlaces = new ArrayList<>(PLACES);
        apartPlaces.add(new Place("alpha", "ranged", "fight", "added by one story between ranged and fight, as a test of the check"));
        apartPlaces.add(new Place("beta", "explore", "plunge", "added by another story between explore and plunge, as a test of the check"));
        assertEquals(List.of(), problems(apart, apartPlaces));
    }
}
