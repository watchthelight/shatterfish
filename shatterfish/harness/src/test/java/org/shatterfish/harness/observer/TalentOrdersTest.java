package org.shatterfish.harness.observer;

import com.shatteredpixel.shatteredpixeldungeon.actors.hero.HeroClass;
import com.shatteredpixel.shatteredpixeldungeon.actors.hero.Talent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.shatterfish.harness.driver.HeadlessDriver;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Brain's talent orders (story 10.50) name talents by the lower-case title the talents pane shows, and the
 * Brain cannot see the game to check them. This is the one place that holds both: it reads the orders out of
 * the Brain's {@code Talents} class and holds each name to a first-tier talent of exactly one class, by the
 * title the game gives it ({@code Talent.title()}, which {@code Observer} publishes at {@code Observer.java:484}),
 * so a renamed or mistyped talent fails here by name and not silently in a Run that spends nothing.
 *
 * <p>The harness's test classpath carries the Brain (see {@code harness/build.gradle}), which is why this test
 * lives here and not in the Brain's own tests, which have no game code.
 */
@Timeout(value = 5, unit = TimeUnit.MINUTES)
class TalentOrdersTest {

    private static final long RUN_SALT = 0x5A17_5A17L;

    private HeadlessDriver driver;

    @AfterEach
    void endTheRun() {
        if (driver != null) {
            driver.close();
            driver = null;
        }
    }

    @SuppressWarnings("unchecked")
    private static List<List<String>> orders() throws ReflectiveOperationException {
        Field field = Class.forName("org.shatterfish.brain.Talents").getDeclaredField("ORDERS");
        field.setAccessible(true);
        return (List<List<String>>) field.get(null);
    }

    /** The titles of a class's first-tier talents, lower case, as the pane shows them. */
    private static List<String> tierOneTitles(HeroClass cls) {
        ArrayList<LinkedHashMap<Talent, Integer>> lists = new ArrayList<>();
        Talent.initClassTalents(cls, lists);
        List<String> titles = new ArrayList<>();
        for (Talent talent : lists.get(0).keySet()) {
            titles.add(talent.title().toLowerCase(Locale.ROOT));
        }
        return titles;
    }

    @Test
    @DisplayName("every name in a talent order is a first-tier talent's title, and each order is one class's")
    void every_order_name_is_a_tier_one_title() throws ReflectiveOperationException {
        // The titles come from the game's message files, which a started Run has loaded.
        driver = HeadlessDriver.start(14_142_135L, HeroClass.WARRIOR, RUN_SALT);
        driver.stepToInputWait();

        List<List<String>> orders = orders();
        assertEquals(HeroClass.values().length, orders.size(), "one order for each class");
        List<HeroClass> taken = new ArrayList<>();
        for (List<String> order : orders) {
            assertEquals(5, order.size(), "a first-tier talent point comes at each of levels 2 to 6: " + order);
            HeroClass owner = null;
            for (HeroClass cls : HeroClass.values()) {
                if (tierOneTitles(cls).contains(order.get(0))) {
                    owner = cls;
                }
            }
            assertTrue(owner != null, "the first name of " + order + " is no class's first-tier title");
            assertFalse(taken.contains(owner), owner + " has two orders");
            taken.add(owner);
            List<String> titles = tierOneTitles(owner);
            for (String name : order) {
                assertTrue(titles.contains(name), "'" + name + "' is no first-tier title of " + owner + ": " + titles);
            }
            for (String name : titles) {
                long points = order.stream().filter(name::equals).count();
                assertTrue(points <= 2, "a first-tier talent holds two points, and '" + name + "' is given " + points);
            }
            assertFalse(order.contains("shield of light"), "Shield of Light would stop the Cleric's tome cast");
        }
        assertEquals(HeroClass.values().length, taken.size());
    }
}
