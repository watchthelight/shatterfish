package org.shatterfish.harness.executor;

import com.shatteredpixel.shatteredpixeldungeon.Dungeon;
import com.shatteredpixel.shatteredpixeldungeon.actors.Actor;
import com.shatteredpixel.shatteredpixeldungeon.actors.hero.Hero;
import com.shatteredpixel.shatteredpixeldungeon.actors.hero.HeroClass;
import com.shatteredpixel.shatteredpixeldungeon.actors.hero.Talent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.shatterfish.api.Action;
import org.shatterfish.api.Observation;
import org.shatterfish.harness.driver.HeadlessDriver;
import org.shatterfish.harness.observer.Observer;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A talent Action takes no game time (story 10.50). The Brain's talents Policy takes a point whenever the pane
 * offers one, fight or no fight, because spending one costs nothing to weigh it against: {@code Hero.upgradeTalent}
 * ({@code Hero.java:377-388}) adds the point and calls {@code Talent.onTalentUpgraded}
 * ({@code Talent.java:497-582}), and neither spends the hero's time nor hands the hero an action. The Brain's own
 * tests run no game code, so this is where the claim meets the game: the clock and the hero's pending action are
 * as they were across the Action, and the point is in.
 */
@Timeout(value = 5, unit = TimeUnit.MINUTES)
class TalentActionTimeTest {

    private static final long RUN_SALT = 0x5A17_5A17L;

    private HeadlessDriver driver;

    @AfterEach
    void endTheRun() {
        if (driver != null) {
            driver.close();
            driver = null;
        }
    }

    @Test
    @DisplayName("a talent Action spends a point and no game time, for each class")
    void a_talent_action_takes_no_time() {
        for (HeroClass cls : HeroClass.values()) {
            driver = HeadlessDriver.start(24_012_345L, cls, RUN_SALT);
            driver.stepToInputWait();
            Hero hero = Dungeon.hero;
            while (hero.talentPointsAvailable(1) <= 0 && hero.lvl < 5) {
                hero.earnExp(hero.maxExp(), Hero.class);
            }
            assertTrue(hero.talentPointsAvailable(1) > 0, cls + " has a point to spend");

            Observation observation = new Observer().observe();
            Action.Talent talent = observation.actions().actions().stream()
                    .filter(Action.Talent.class::isInstance).map(Action.Talent.class::cast)
                    .findFirst().orElseThrow(() -> new AssertionError(cls + ": the set offers a talent"));
            int availableBefore = hero.talentPointsAvailable(1);
            int heldBefore = held(hero, talent.talent());
            float timeBefore = Actor.now();

            assertInstanceOf(Outcome.Applied.class, new ActionExecutor().execute(observation, talent));

            assertEquals(timeBefore, Actor.now(), cls + ": the clock did not move");
            assertNull(hero.curAction, cls + ": the hero was handed no action");
            assertEquals(availableBefore - 1, hero.talentPointsAvailable(1), cls + ": one point was spent");
            assertEquals(heldBefore + 1, held(hero, talent.talent()), cls + ": and it is in the talent");
            driver.close();
            driver = null;
        }
    }

    private static int held(Hero hero, String title) {
        for (java.util.Map<Talent, Integer> tier : hero.talents) {
            for (Talent talent : tier.keySet()) {
                if (talent.title().equals(title)) {
                    return hero.pointsInTalent(talent);
                }
            }
        }
        throw new AssertionError("no talent called " + title);
    }
}
