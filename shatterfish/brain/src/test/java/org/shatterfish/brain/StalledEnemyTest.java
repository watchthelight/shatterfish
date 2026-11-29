package org.shatterfish.brain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.shatterfish.api.Action;
import org.shatterfish.api.Belief;
import org.shatterfish.api.Hunger;
import org.shatterfish.api.Observation;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An enemy the hero can neither fight, flee nor wait out (story 10.56): the fight Policy holds four waits and then
 * offers nothing, and the Policies that walk the floor used to stand aside for an enemy in view, so the fallback took every
 * Decision. These screens are the unreachable skeleton of the prison: across a gap the hero cannot cross.
 */
class StalledEnemyTest {

    /** Rows with a rat the hero cannot reach across a chasm, and a frontier on the other side. */
    private static Observation across(int hp) {
        return FightPolicyTest.screen(1, hp, false, "worn shortsword", Hunger.NONE,
                "#########",
                "  .@ccc.r#",
                "#########");
    }

    private static List<Brain.Decided> each(Observation screen, int count) {
        Brain brain = new Brain(FightPolicyTest.KNOWLEDGE, Screens.WEIGHTS, 9L);
        Belief belief = null;
        List<Brain.Decided> all = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            belief = brain.update(screen, belief);
            Brain.Decided decided = brain.decide(screen, belief);
            assertTrue(screen.actions().actions().contains(decided.action()), "offered: " + decided.action());
            all.add(decided);
            belief = brain.handed(screen, belief, decided);
        }
        return all;
    }

    private static List<String> names(List<Brain.Decided> all) {
        return all.stream().map(d -> d.decision().policy() + "/" + d.decision().chosen().why()).toList();
    }

    @Test
    @DisplayName("after its holds, an enemy that never comes does not hand the Decisions to the fallback")
    void the_hero_walks_on() {
        List<Brain.Decided> all = each(across(3), 8);
        List<String> policies = all.stream().map(d -> d.decision().policy()).toList();
        int walked = Math.max(policies.indexOf("descend"), policies.indexOf("explore"));
        assertTrue(walked >= 0 && !policies.subList(0, walked).contains("fallback"),
                "the floor is walked once the holds are spent, before any fallback draw: " + names(all));
    }

    @Test
    @DisplayName("a hero at the low-health warning, holding a known potion of healing, drinks when the enemy in view does not come")
    void drinks_when_the_wait_is_not_healing() {
        Observation hurt = EatPolicyTest.holding(across(3), HealPolicyTest.potion("potion of healing", 1));
        List<Brain.Decided> all = each(hurt, 12);
        assertTrue(all.stream().anyMatch(d -> d.decision().policy().equals("heal")
                && d.action() instanceof Action.UseItem use && use.action().equals("DRINK")), names(all).toString());
        // Healthy, with the same potion, the hero keeps it.
        Observation well = EatPolicyTest.holding(across(18), HealPolicyTest.potion("potion of healing", 1));
        List<Brain.Decided> kept = each(well, 12);
        assertTrue(kept.stream().noneMatch(d -> d.decision().policy().equals("heal")), names(kept).toString());
    }
}
