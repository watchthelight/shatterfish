package org.shatterfish.brain;

import org.shatterfish.api.Action;
import org.shatterfish.api.ItemRef;
import org.shatterfish.api.ItemView;
import org.shatterfish.api.Observation;
import org.shatterfish.api.RunLog;

import java.util.List;

/**
 * The waterskin as a rest that costs one turn (issue #219, the food plan).
 *
 * <p><b>Why.</b> A rest heals one hit point every ten turns (Regeneration.java:44) and each of those
 * turns is a point of hunger (Hunger.java:95). A drink from the waterskin spends one turn
 * (Waterskin.java:45, :121) and heals five percent of the hero's health for every drop it takes
 * ({@code Dewdrop.consumeDew}, Dewdrop.java:82-86), using only as many drops as the missing health
 * needs (Waterskin.java:91-115). The hero picks dewdrops up all game (a dewdrop goes into a waterskin
 * that is not full, Dewdrop.java:59-62) and, until this class, never drank them: a floor's rests were
 * the largest single use of its food after exploring.
 *
 * <p><b>What the screen says.</b> The game offers the drink only while the skin holds a drop
 * (Waterskin.java:76-78), so an offered {@code DRINK} on the waterskin is the whole test; the Brain
 * reads no volume. A drink is only ever handed over where the Brain would have rested, never to heal
 * while walking: the hero regenerates for nothing then, and a drop spent on it is a drop not there
 * for the rest that costs turns.
 */
final class Dew {

    /** The waterskin's name as the pack shows it. */
    static final String WATERSKIN = "waterskin";

    private Dew() {
    }

    /** Whether {@code action} is a drink from the waterskin: it heals at once, with nothing landing over turns. */
    static boolean isDrink(Action action) {
        return action instanceof Action.UseItem use && use.item().name().equals(WATERSKIN) && use.action().equals("DRINK");
    }

    /**
     * Whether the waterskin has room for a drop: the status the pack draws on it reads {@code n/m} with
     * {@code n} under {@code m} (Waterskin.java:47, :193). A dewdrop picked up goes into a skin that is
     * not full (Dewdrop.java:59-62), so it is taken at full health too, to be drunk at the next rest.
     */
    static boolean room(Observation observation) {
        for (ItemView item : observation.inventory().items()) {
            if (item.name().equals(WATERSKIN)) {
                String status = item.status();
                int slash = status.indexOf('/');
                if (slash <= 0) {
                    return false;
                }
                try {
                    return Integer.parseInt(status.substring(0, slash).trim()) < Integer.parseInt(status.substring(slash + 1).trim());
                } catch (NumberFormatException unreadable) {
                    return false;
                }
            }
        }
        return false;
    }

    /**
     * The drink that stands for a rest, or null: the hero is short of health and the screen offers
     * the waterskin's drink. {@code why} names the rest it replaces.
     */
    static RunLog.Choice drink(Observation observation, List<Action> offered, String why) {
        if (observation.hero().hp() >= observation.hero().ht()) {
            return null;
        }
        List<ItemView> items = observation.inventory().items();
        for (int index = 0; index < items.size(); index++) {
            ItemView item = items.get(index);
            if (!item.name().equals(WATERSKIN)) {
                continue;
            }
            Action drink = new Action.UseItem(new ItemRef(index, item.name(), item.quantity()), "DRINK");
            if (offered.contains(drink)) {
                return new RunLog.Choice(drink, Policies.CERTAIN, "dew: " + why);
            }
        }
        return null;
    }
}
