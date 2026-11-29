package org.shatterfish.rig;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.shatterfish.api.Codex;
import org.shatterfish.brain.Brain;
import org.shatterfish.harness.boot.HeadlessBoot;
import org.shatterfish.harness.knowledge.CodexKnowledge;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The list of Policies a Brain is built with is the list its {@code policyNames} gives, for every model (issue #489).
 *
 * <p>{@code Brain.policyNames} is a typed list that sits beside the code that builds the Policies, and
 * {@code PolicyOrderTest} holds that list against its typed lines. Nothing held the two against each other for the
 * one-ply and the search model, because those two need the Codex's hit table, which the brain module's test Codex does
 * not carry, so the brain module cannot build them. The rig has the real Codex, so the comparison is here.
 */
class PolicyBuiltListTest {

    @Test
    @DisplayName("every model is built with the Policies, in the order, that policyNames gives for it")
    void built_is_named() {
        HeadlessBoot.ensure();
        Path root = SeedSetsTest.ROOT;
        String tag = HeadlessBoot.pinnedTag();
        Codex.Knowledge codex = CodexKnowledge.read(root.resolve("codex").resolve(tag), tag);
        for (Brain.Model model : Brain.Model.values()) {
            Brain brain = new Brain(codex, WeightsFile.read(root.resolve("weights/shatterfish.json"), "shatterfish"), 11L, model);
            assertEquals(Brain.policyNames(model), brain.policies(), "model " + model);
        }
    }
}
