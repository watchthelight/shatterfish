package org.shatterfish.rig;

import org.shatterfish.harness.knowledge.CodexKnowledge;
import org.shatterfish.harness.knowledge.CodexManifest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.shatterfish.api.RunLog;
import org.shatterfish.harness.log.RunLogReader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The first Brain, in real Runs through the Rig (story 4.1): built in the child on the Codex its
 * caller read, and every wait it served is recorded with the Decision behind it and the Belief it
 * held.
 */
class ShatterfishRunTest {

    /**
     * The model that {@link Brains#SHATTERFISH} plays by: the 4.x Brain (Brains.java, {@code model(String)}). It is typed
     * here, not read from {@code Brains}, so that a Run of this Brain which logs a Policy of another model fails.
     */
    private static final org.shatterfish.brain.Brain.Model PLAYED = org.shatterfish.brain.Brain.Model.BASELINE;

    /** Whether {@code policy} is one that a Brain of {@code model} arbitrates: the names of that model alone (issue #489). */
    static boolean isPolicyOf(org.shatterfish.brain.Brain.Model model, String policy) {
        return org.shatterfish.brain.Brain.policyNames(model).contains(policy);
    }

    /**
     * One shape of reason the fight Policy gives, with what it says. The list is typed on purpose: a check that reads the
     * allowed reasons from the code under test passes for anything that code does. It is one line per shape, sorted by
     * pattern, so a story that adds a reason adds a line and edits no other. The bounds are those that the check had
     * before (issue #489): a distance is a positive number, a chokepoint count is 0 to 2. The sources are in
     * {@code Fight.java}, found with the pattern's first word. Nothing here checks the other direction, that every reason
     * the source can give has a line: a reason without a line fails in the first Run that gives it.
     */
    private record Shape(String pattern, String note) {
    }

    private static final List<Shape> FIGHT_REASONS = List.of(
            new Shape("approach [1-9][0-9]*", "a Step toward an enemy that is seen, with the path's length"),
            new Shape("attack: .+", "a blow at the named enemy"),
            new Shape("chase [1-9][0-9]*", "a Step after an enemy that dropped out of view (issue #174), with the path's length"),
            new Shape("chokepoint [0-2]", "a Step to a cell where at most two enemies can reach the hero, with that number"),
            new Shape("close [1-9][0-9]*", "a Step toward an enemy that shoots, to close the gap (story 10.54, Fight.bolts), with the path's length"),
            new Shape("cornered: .+", "the blow struck when no retreat is left, with the enemy it names"),
            new Shape("cover [1-9][0-9]*", "a Step out of the line of an enemy that shoots (story 10.54, Fight.bolts), with the path's length"),
            new Shape("doorway [0-9]+", "a Step to a doorway (story 10.52), with its distance"),
            new Shape("hold: chokepoint", "a wait in a chokepoint for the enemy to come"),
            new Shape("hold: doorway", "a wait in a doorway for the enemy to come (story 10.52)"),
            new Shape("hold: no-way", "a wait when every move would be worse"),
            new Shape("retreat [0-9]+", "a Step away from an enemy, with the distance it gains"),
            new Shape("retreat: leave water [0-9]+", "a Step out of water that a seen piranha can reach (issue #219), with the path's length"),
            new Shape("retreat: stairs", "a Step toward the stairs, or taking them"));

    /** Whether {@code why} is a reason the fight Policy gives: it matches a whole line of {@link #FIGHT_REASONS}. */
    static boolean isFightReason(String why) {
        return FIGHT_REASONS.stream().anyMatch(shape -> why.matches(shape.pattern()));
    }

    @Test
    @DisplayName("the lines of fight reasons are sorted, and the check refuses a reason out of bounds or of no line")
    void fight_reasons_are_the_typed_lines() {
        String previous = "";
        for (Shape shape : FIGHT_REASONS) {
            assertTrue(previous.compareTo(shape.pattern()) < 0, shape.pattern() + " is out of order: the lines are sorted, so new lines do not meet");
            previous = shape.pattern();
            assertTrue(shape.note().length() >= 10, shape.pattern() + " needs a note");
        }
        for (String reason : List.of("attack: Rat", "approach 3", "chase 4", "chokepoint 1", "hold: chokepoint", "hold: doorway",
                "doorway 2", "close 3", "cover 2", "hold: no-way", "retreat: stairs", "retreat 5", "retreat: leave water 3", "cornered: sealed")) {
            assertTrue(isFightReason(reason), reason + " is a reason of a line");
        }
        for (String reason : List.of("chokepoint 9", "approach 0", "chase 0", "attack", "damage", "dr", "enraged", "doorway-hold",
                "fight 3", "dance: wildly", "approach many", "Attack the rat")) {
            assertFalse(isFightReason(reason), reason + " is a reason of no line");
        }
    }

    @Test
    @DisplayName("a Run of the 4.x Brain may log only the Policies of its own model, and the check refuses another model's")
    void policies_are_the_played_models() {
        assertTrue(isPolicyOf(PLAYED, "fight"));
        assertFalse(isPolicyOf(PLAYED, "one-ply"), "the one-ply Policy is not the 4.x Brain's");
        assertFalse(isPolicyOf(PLAYED, "fight-search"), "the search Policy is not the 4.x Brain's");
        assertFalse(isPolicyOf(PLAYED, "invented"));
    }

    @Test
    @DisplayName("every wait the Brain serves is logged with its Decision and Belief, and the log replays")
    @Timeout(value = 20, unit = TimeUnit.MINUTES)
    void the_log_says_why(@TempDir Path out) throws IOException {
        Map<String, String> arguments = new LinkedHashMap<>();
        arguments.put(Runner.BRAIN, Brains.SHATTERFISH);
        arguments.put(Runner.SEEDS, SeedSets.SMOKE);
        arguments.put(Runner.OUT, out.toString());
        arguments.put(Runner.ROOT, SeedSetsTest.ROOT.toString());
        arguments.put(Runner.PARALLEL, "4");
        arguments.put(Runner.CAP, "60");

        Runner.run(arguments);

        List<Path> logs = Verify.logs(out);
        assertEquals(SeedSets.load(SeedSetsTest.ROOT, SeedSets.SMOKE).set().entries().size(), logs.size());
        int waits = 0;
        int highlighted = 0;
        int withAlternatives = 0;
        int fought = 0;
        int explored = 0;
        for (Path log : logs) {
            RunLogReader.Log read = RunLogReader.of(log);
            assertTrue(read.readable(), log + ": " + read.unreadable());
            assertEquals(Brains.SHATTERFISH, read.header().brain().name());
            // Story 4.11: every Prompt has a rule, so every Run ends the way a Run is meant to: no
            // unknown window, no Brain error, no stall.
            String cause = read.end().outcome().cause();
            assertTrue(List.of("DEATH", "WIN", "TURN_CAP").contains(cause),
                    log.getFileName() + " ended " + cause + ": " + read.end().detail());
            for (RunLog.Wait wait : read.waits()) {
                assertNotNull(wait.decision(), "a Brain's wait says why: " + log.getFileName() + " at " + wait.k());
                // A Policy of the model this Brain plays by; the order and the membership are PolicyOrderTest's (issue #489).
                assertTrue(isPolicyOf(PLAYED, wait.decision().policy()), wait.decision().policy());
                // Story 4.10: a test-item wait drinks or reads the appearance its reason names,
                // plainly, or Steps toward the cell it tests on, or out of its own fire or gas, or
                // rests after a test.
                if ("test-item".equals(wait.decision().policy())) {
                    String why = wait.decision().chosen().why();
                    if (wait.action() instanceof org.shatterfish.api.Action.UseItem use) {
                        assertTrue(List.of("DRINK", "READ").contains(use.action()), why);
                        // A known potion of strength or experience is drunk for its gain ("drink: ..", known_gains).
                        assertTrue(why.matches(java.util.regex.Pattern.quote("test: " + use.item().name()) + " \\([a-z_]+\\)")
                                || why.equals("drink: " + use.item().name() + " (known_gains)"), why);
                    } else if (wait.action() instanceof org.shatterfish.api.Action.UseItemOn onto) {
                        // Story 4.13: a scroll read onto the worn armour, a test or a known upgrade.
                        assertEquals("READ", onto.action(), why);
                        assertTrue(why.matches(java.util.regex.Pattern.quote("test: " + onto.item().name()) + " \\([a-z_]+\\)") || why.equals("upgrade: " + onto.target().name()),
                                why);
                    } else if (wait.action() instanceof org.shatterfish.api.Action.Step) {
                        assertTrue(why.matches("cell: .+ \\(reach\\)|escape: .+ \\(escape_waits\\)"), why);
                    } else {
                        // After a test, short of full health: a rest.
                        assertEquals("rest: after-test (rest_waits)", why);
                    }
                }
                // Story 4.8: a pick-up wait Steps toward an item, naming it and its distance, or
                // takes the one underfoot; an equip wait puts on the piece its reason names.
                if ("pick-up".equals(wait.decision().policy())) {
                    String why = wait.decision().chosen().why();
                    if (wait.action() instanceof org.shatterfish.api.Action.Step) {
                        assertTrue(why.matches("item: .+ [1-9][0-9]*"), why);
                    } else {
                        assertEquals(new org.shatterfish.api.Action.PickUp(), wait.action(), why);
                        assertTrue(why.startsWith("take: "), why);
                    }
                }
                // Issue #181: an open-chest wait Steps toward a chest ("chest: N"), clicks onto it from beside it
                // or opens the one underfoot ("open: chest N").
                if ("open-chest".equals(wait.decision().policy())) {
                    assertTrue(wait.decision().chosen().why().matches("chest: [0-9]+|open: chest [0-9]+"),
                            wait.decision().chosen().why());
                }
                if ("equip".equals(wait.decision().policy())) {
                    org.shatterfish.api.Action.UseItem use = (org.shatterfish.api.Action.UseItem) wait.action();
                    assertEquals("EQUIP", use.action());
                    assertEquals("wear: " + use.item().name(), wait.decision().chosen().why());
                }
                if ("answer-prompt".equals(wait.decision().policy())) {
                    // Story 4.11: the prompt Policy's reason names its rule.
                    String why = wait.decision().chosen().why();
                    assertTrue(why.matches("(affirm|decline|answer|subclass|upgrade|guess|leave): .+|dismiss"), why);
                }
                // Story 4.9: the eat Policy eats a named food, and the heal Policy drinks with its hit
                // points and the danger it measured in the reason.
                if ("eat".equals(wait.decision().policy())) {
                    assertTrue(wait.decision().chosen().why().matches("eat: .+"), wait.decision().chosen().why());
                    assertTrue(wait.action() instanceof org.shatterfish.api.Action.UseItem use && use.action().equals("EAT"),
                            wait.action().toString());
                }
                if ("heal".equals(wait.decision().policy())) {
                    assertTrue(wait.decision().chosen().why().matches("heal [0-9]+/[0-9]+"), wait.decision().chosen().why());
                    assertTrue(wait.action() instanceof org.shatterfish.api.Action.UseItem use && use.action().equals("DRINK"),
                            wait.action().toString());
                }
                if ("fight".equals(wait.decision().policy())) {
                    fought++;
                    // Story 4.7: the fight Policy attacks, steps, holds, or takes the stairs, and
                    // its reason names which; issue #174 adds the chase of an enemy that dropped out of view,
                    // and #219 the step out of water a seen piranha can reach.
                    String why = wait.decision().chosen().why();
                    assertTrue(isFightReason(why), why);
                }
                if ("explore".equals(wait.decision().policy())) {
                    explored++;
                    // Story 4.6: one Step or one Search per wait, and the reason names which of its
                    // plans the Action serves: a Step goes to a frontier or a search spot, n Steps
                    // away; a Search is counted against the floor's bound. The way down is the
                    // descend Policy's (story 4.12); or, near a shown trap, a search ahead of a Step (issue #184).
                    org.shatterfish.api.Action action = wait.action();
                    String why = wait.decision().chosen().why();
                    if (action instanceof org.shatterfish.api.Action.Step) {
                        assertTrue(why.matches("(frontier|search-spot|away) [1-9][0-9]*"), why);
                    } else if (action instanceof org.shatterfish.api.Action.Search) {
                        assertTrue(why.matches("search ([1-9]|1[0-2])/12|rest: before-descent|search ahead [0-9]+"), why);
                    } else {
                        // Story 4.7: healing on the floor above one it fled by the stairs.
                        assertTrue(action instanceof org.shatterfish.api.Action.Rest, action.toString());
                        assertEquals("rest: before-descent", why);
                    }
                }
                if ("descend".equals(wait.decision().policy())) {
                    // Story 4.12: a Step toward the exit, a rest beside or on it, or the Descend, and
                    // the reason names why the hero leaves: the floor spent, hungry with no food, or
                    // overstayed; or, no exit seen yet, explore's search or frontier plan past its budget.
                    org.shatterfish.api.Action action = wait.action();
                    String why = wait.decision().chosen().why();
                    if (why.startsWith("no exit: ")) {
                        assertTrue(why.matches("no exit: (frontier|search-spot) [1-9][0-9]*|no exit: search [0-9]+/36"), why);
                    } else if (action instanceof org.shatterfish.api.Action.Step) {
                        assertTrue(why.matches("exit: (spent|hungry|overstayed) [1-9][0-9]*"), why);
                    } else if (action instanceof org.shatterfish.api.Action.Descend) {
                        assertTrue(why.matches("descend: (spent|hungry|overstayed)"), why);
                    } else {
                        assertTrue(action instanceof org.shatterfish.api.Action.Rest
                                || action instanceof org.shatterfish.api.Action.Search, action.toString());
                        assertEquals("rest: descent", why);
                    }
                }
                assertEquals(wait.action(), wait.decision().chosen().action(), "the Action logged is the one decided");
                assertTrue(wait.belief().matches("[0-9a-f]{64}"), wait.belief());
                // Story 4.4: the Decision's shape in real Runs, and the cells on the wait record.
                RunLog.Decision decision = wait.decision();
                String at = log.getFileName() + " at " + wait.k() + ": " + decision;
                assertFalse(decision.goal().isBlank(), at);
                java.util.Set<org.shatterfish.api.Action> distinct = new java.util.HashSet<>();
                distinct.add(decision.chosen().action());
                for (RunLog.Choice alternative : decision.alternatives()) {
                    assertTrue(distinct.add(alternative.action()), "alternatives are distinct from each other and the choice: " + at);
                }
                if ("fallback".equals(decision.policy())) {
                    // The fallback's reason says how many Actions were offered: "uniform 1/n".
                    int offered = Integer.parseInt(decision.chosen().why().substring("uniform 1/".length()));
                    assertEquals(Math.min(offered - 1, RunLog.Decision.ALTERNATIVES), decision.alternatives().size(), at);
                }
                // Story 4.7: the fight and explore Policies take nearly every wait now, and the
                // fallback's picks are their alternatives; any wait that recorded one counts.
                if (!decision.alternatives().isEmpty()) {
                    withAlternatives++;
                }
                assertEquals(cells(wait.action()), wait.highlights(), at);
                if (!wait.highlights().isEmpty()) {
                    highlighted++;
                }
                waits++;
            }
        }
        assertTrue(waits > 0, "the Runs served waits");
        assertTrue(highlighted > 0, "some wait pointed at a cell, and it was highlighted");
        assertTrue(withAlternatives > 0, "some wait had a choice, and recorded alternatives");
        assertTrue(explored > 0, "the explore Policy took some waits");
        assertTrue(fought > 0, "the fight Policy took some waits: enemies came into view");
        // A Brain's log replays: the follower states the Decision and Belief hash each wait
        // recorded, so the replayed records, and the chain over them, are the original's.
        // A Run the harness stopped following (an unknown window) says it is not verifiable, which
        // is the harness's limit rather than the Brain's, so the replay takes one that is.
        Path verifiable = logs.stream().filter(log -> RunLogReader.of(log).end().verifiable())
                .findFirst().orElseThrow();
        org.shatterfish.harness.log.Replay.Result replayed = org.shatterfish.harness.log.Replay.of(
                verifiable, out.resolve("replay"), "test");
        assertTrue(replayed.ok(), replayed.why());
        assertEquals(replayed.originalChain(), replayed.chain());
        // And it renders as a strategy log, a line per wait between the two header lines and the end.
        RunLogReader.Log verified = RunLogReader.of(verifiable);
        String strategy = StrategyLog.render(verified);
        assertEquals(verified.waits().size() + 3, strategy.lines().count(), strategy);
        String summary = Files.readString(out.resolve(RunIndex.SUMMARY), StandardCharsets.UTF_8).strip();
        assertEquals("0", LogHeader.value(summary, "runsIncomplete"), summary);
    }

    /**
     * The cells an Action points at, written out here rather than asked of the Brain, so a Brain that
     * highlights the wrong cell for some kind of Action disagrees with something it did not write.
     */
    private static List<Integer> cells(org.shatterfish.api.Action action) {
        return switch (action) {
            case org.shatterfish.api.Action.Step a -> List.of(a.cell());
            case org.shatterfish.api.Action.MoveTo a -> List.of(a.cell());
            case org.shatterfish.api.Action.Attack a -> List.of(a.cell());
            case org.shatterfish.api.Action.Interact a -> List.of(a.cell());
            case org.shatterfish.api.Action.OpenChest a -> List.of(a.cell());
            case org.shatterfish.api.Action.Buy a -> List.of(a.cell());
            case org.shatterfish.api.Action.Unlock a -> List.of(a.cell());
            case org.shatterfish.api.Action.UseItemAt a -> List.of(a.cell());
            case org.shatterfish.api.Action.AbilityAt a -> List.of(a.cell());
            default -> List.of();
        };
    }

    @Test
    @DisplayName("the random agent says nothing and highlights nothing")
    @Timeout(value = 20, unit = TimeUnit.MINUTES)
    void the_random_agent_highlights_nothing(@TempDir Path out) {
        Map<String, String> arguments = new LinkedHashMap<>();
        arguments.put(Runner.BRAIN, Brains.RANDOM);
        arguments.put(Runner.SEEDS, SeedSets.SMOKE);
        arguments.put(Runner.OUT, out.toString());
        arguments.put(Runner.ROOT, SeedSetsTest.ROOT.toString());
        arguments.put(Runner.PARALLEL, "4");
        arguments.put(Runner.CAP, "20");

        Runner.run(arguments);

        int waits = 0;
        for (Path log : Verify.logs(out)) {
            for (RunLog.Wait wait : RunLogReader.of(log).waits()) {
                assertEquals(null, wait.decision(), log.getFileName() + " at " + wait.k());
                assertEquals(List.of(), wait.highlights(), log.getFileName() + " at " + wait.k());
                waits++;
            }
        }
        assertTrue(waits > 0, "the Runs served waits");
    }

    @Test
    @DisplayName("a Run of the Brain states the Codex it is built on, and one that does not is refused")
    void built_on_the_codex() {
        org.shatterfish.api.SeedSet.Entry triple = SeedSets.load(SeedSetsTest.ROOT, SeedSets.SMOKE).set().entries().get(0);
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> Brains.of(Brains.SHATTERFISH, triple));
        assertTrue(refused.getMessage().contains(RunOne.CODEX), refused.getMessage());

        String tag = org.shatterfish.harness.boot.HeadlessBoot.pinnedTag();
        org.shatterfish.api.Codex.Knowledge codex = CodexKnowledge.read(
                SeedSetsTest.ROOT.resolve(CodexManifest.FOLDER).resolve(tag), tag);
        assertEquals(org.shatterfish.api.Codex.VERSION, codex.manifest().version());
        org.shatterfish.api.Weights weights = WeightsFile.read(
                WeightsFile.of(SeedSetsTest.ROOT, Brains.SHATTERFISH), Brains.SHATTERFISH);
        assertTrue(Brains.of(Brains.SHATTERFISH, triple, codex, weights) instanceof org.shatterfish.brain.BrainDecider);
        IllegalArgumentException unweighted = assertThrows(IllegalArgumentException.class,
                () -> Brains.of(Brains.SHATTERFISH, triple, codex, null));
        assertTrue(unweighted.getMessage().contains(RunOne.WEIGHTS), unweighted.getMessage());
        assertThrows(IllegalArgumentException.class, () -> CodexManifest.read(
                SeedSetsTest.ROOT.resolve(CodexManifest.FOLDER).resolve(tag), "v0.0.1"),
                "a Codex for another tag is not this build's");
        org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.file.Files.isDirectory(SeedSetsTest.ROOT.resolve(".git")),
                "a source export has no history to date the Brain by");
        assertFalse(Brains.version(SeedSetsTest.ROOT, Brains.SHATTERFISH).isEmpty(),
                "the Brain's version is the commit that last changed brain/");
    }

    @Test
    @DisplayName("the Brain's stream owes nothing to the dungeon seed: two triples, the same screens, the same Actions")
    void blind_to_the_seed() {
        // Non-negotiable #1: the random agents' seed is a bijection of the dungeon seed and what
        // the header shows, so a Brain seeded from it could recover the seed. Two triples that
        // differ only in the seed must give Brains that are the same function of the screen.
        java.util.List<org.shatterfish.api.SeedSet.Entry> entries =
                SeedSets.load(SeedSetsTest.ROOT, SeedSets.SMOKE).set().entries();
        org.shatterfish.api.SeedSet.Entry one = entries.get(0);
        org.shatterfish.api.SeedSet.Entry other = entries.stream()
                .filter(entry -> entry.seed() != one.seed()).findFirst().orElseThrow();
        assertTrue(Brains.agentSeed(one) != Brains.agentSeed(other), "the two triples seed the random agents apart");
        assertTrue(Brains.brainSeed(Brains.SHATTERFISH) != Brains.agentSeed(one));
        // The Overlay seeds its random agent through the same function (story 5.1), and the stream is
        // the one the random agent has always had.
        assertEquals(org.shatterfish.harness.rng.DeciderSeeds.agent(one.seed(), one.heroClass(), one.challengeFlags()),
                Brains.agentSeed(one));
        assertEquals(org.shatterfish.harness.rng.Mix.mix(org.shatterfish.harness.rng.Mix.mix(one.seed(),
                one.heroClass().ordinal()), one.challengeFlags()), Brains.agentSeed(one), "the seed did not move");
        // The Overlay seeds its Brain through the same DeciderSeeds (story 5.1), and the stream is the one
        // this Brain has always had.
        assertEquals(org.shatterfish.harness.rng.DeciderSeeds.brain(Brains.SHATTERFISH), Brains.brainSeed(Brains.SHATTERFISH));
        assertEquals(org.shatterfish.harness.rng.Mix.mix(0x5F15_B4A1L, Brains.SHATTERFISH.hashCode()),
                Brains.brainSeed(Brains.SHATTERFISH), "the seed did not move when the constant moved");
        assertTrue(Brains.configHash(SeedSetsTest.ROOT, Brains.SHATTERFISH).matches("[0-9a-f]{64}"));
        assertTrue(!Brains.configHash(SeedSetsTest.ROOT, Brains.SHATTERFISH).equals("0".repeat(64)),
                "the Brain states its configuration");
        assertFalse(Brains.readsCodex(Brains.RANDOM), "the random agent is built on no Codex");
        String tag = org.shatterfish.harness.boot.HeadlessBoot.pinnedTag();
        org.shatterfish.api.Codex.Knowledge codex = CodexKnowledge.read(
                SeedSetsTest.ROOT.resolve(CodexManifest.FOLDER).resolve(tag), tag);
        org.shatterfish.api.Weights weights = WeightsFile.read(
                WeightsFile.of(SeedSetsTest.ROOT, Brains.SHATTERFISH), Brains.SHATTERFISH);
        org.shatterfish.brain.BrainDecider a = (org.shatterfish.brain.BrainDecider) Brains.of(Brains.SHATTERFISH, one, codex, weights);
        org.shatterfish.brain.BrainDecider b = (org.shatterfish.brain.BrainDecider) Brains.of(Brains.SHATTERFISH, other, codex, weights);
        assertEquals(a.brain().seed(), b.brain().seed());
    }
}
