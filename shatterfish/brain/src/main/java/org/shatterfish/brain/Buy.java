package org.shatterfish.brain;

import org.shatterfish.api.Action;
import org.shatterfish.api.Codex;
import org.shatterfish.api.EquipSlot;
import org.shatterfish.api.HeapKind;
import org.shatterfish.api.HeapView;
import org.shatterfish.api.Heuristic;
import org.shatterfish.api.ItemKind;
import org.shatterfish.api.ItemView;
import org.shatterfish.api.MapSection;
import org.shatterfish.api.Observation;
import org.shatterfish.api.RunLog;
import org.shatterfish.api.Tunables;

import java.util.List;

/**
 * The buy Policy (story 10.53): spend the gold the hero carries on what keeps it alive on the floors below the
 * shop, from a calm screen.
 *
 * <p><b>Why.</b> 131 of 145 Runs that killed Goo died holding 400 or more gold, and 73 final fights began with the
 * hero starving (docs/ideas/2026-11-12-what-loses-on-depths-6-to-8.md). The depth 6 shop always stocks two small
 * rations, a potion of healing and a leather armour (ShopRoom.java:232, :277, :291-292).
 *
 * <p><b>What a purchase is.</b> A Step onto a for-sale heap, or a click on the hero's own cell when it already stands
 * there, opens the trade window (Hero.java:1075-1081, :1992-1996); its first button buys at the price the heap shows
 * (WndTradeItem.java, Shopkeeper.sellPrice: value * 5 * (depth / 5 + 1)). Only a heap that holds one item with a
 * price is bought; a Step onto a stack picks the whole stack up, which is stealing and makes the shopkeeper flee with
 * the stock (Shopkeeper.java:93-193), so {@link Brain#decide} offers no Policy but this one a Step onto a for-sale
 * cell, and none this one's onto a cell it does not want.
 *
 * <p><b>What it wants,</b> in this order and each only when the price is at most the gold held: food the eat Policy
 * knows while the pack holds at most {@code buy.food_cap} turns of it; a potion of healing, only when the heap shows
 * it by name (an unidentified potion shows its colour, and its identity is not read); an armour that absorbs more
 * than every armour the hero holds by the equip Policy's own margin. Anything else is left on the shelf.
 */
final class Buy implements Policy {

    /** The Policy's name, as the Decision records it and {@link Brain#policyNames()} lists it. */
    static final String NAME = "buy";

    /** The shopkeeper's name on the screen (shopkeeper.name in actors.properties); it is never talked to or hit. */
    static final String SHOPKEEPER = "shopkeeper";

    /** What a purchase's reason begins with. */
    static final String BUY = "buy: ";

    /** The shun an attempted purchase leaves on its cell, so that no cell is bought from twice on a floor. */
    static final String BOUGHT = "Bought";

    /** Turns of food held at or under which food is bought; a ration is 300 turns (Food.java:51). */
    @Heuristic("buy-shop-stock")
    static final int FOOD_CAP = 1500;

    /** Potions of healing held under which one is bought. */
    @Heuristic("buy-shop-stock")
    static final int HEALING_CAP = 2;

    /** Whether armour is bought: 1 yes. */
    @Heuristic("buy-shop-stock")
    static final int ARMOUR = 1;

    private final Codex.Knowledge knowledge;
    private final Tunables.Vector tunables;

    Buy(Codex.Knowledge knowledge, Tunables.Vector tunables) {
        this.knowledge = knowledge;
        this.tunables = tunables;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String goal() {
        return "shop: buy";
    }

    @Override
    public boolean enters(Observation observation, Memory memory) {
        return Calm.quiet(observation, knowledge)
                && observation.map().heaps().stream().anyMatch(heap -> rank(observation, memory, heap, knowledge, tunables) >= 0);
    }

    /** Whether {@code action} is one only this Policy is offered: a click on stock, or on the hero's own stock cell. */
    static boolean stock(Observation observation, Action action) {
        if (action instanceof Action.Buy) {
            return true;
        }
        if (action instanceof Action.Step step) {
            return forSale(observation, step.cell());
        }
        return action instanceof Action.PickUp && forSale(observation, observation.hero().cell());
    }

    /** Whether the shopkeeper stands on {@code cell}. */
    static boolean shopkeeper(Observation observation, int cell) {
        return observation.actors().actors().stream()
                .anyMatch(actor -> actor.cell() == cell && SHOPKEEPER.equalsIgnoreCase(actor.name()));
    }

    /** Whether {@code action} talks to or strikes the shopkeeper. */
    static boolean shopkeeper(Observation observation, Action action) {
        return action instanceof Action.Interact interact && shopkeeper(observation, interact.cell())
                || action instanceof Action.Attack attack && shopkeeper(observation, attack.cell());
    }

    private static boolean forSale(Observation observation, int cell) {
        return observation.map().heaps().stream().anyMatch(heap -> heap.cell() == cell && heap.kind() == HeapKind.FOR_SALE);
    }

    /**
     * Whether the trade window open on {@code observation} is one to press the buy button of: the hero stands on
     * a for-sale heap this Policy wants, and the Action that opened the window was this Policy's Step onto that
     * cell, or its click on the cell it stood on. A window a person opened, or one the screen shows over some other
     * Action, is left (story 10.53).
     */
    static boolean opened(Observation observation, Memory memory, Codex.Knowledge knowledge, Tunables.Vector tunables) {
        int hero = observation.hero().cell();
        HeapView heap = heapAt(observation, hero);
        if (heap == null) {
            return false;
        }
        String opener = memory.windows().opener();
        return (opener.equals(new Action.Step(hero).toString()) || opener.equals(new Action.Buy(hero).toString()))
                && rank(observation, memory, heap, knowledge, tunables) >= 0;
    }

    /** The for-sale heap on {@code cell}, or null. */
    static HeapView heapAt(Observation observation, int cell) {
        for (HeapView heap : observation.map().heaps()) {
            if (heap.cell() == cell && heap.kind() == HeapKind.FOR_SALE) {
                return heap;
            }
        }
        return null;
    }

    /** Whether a purchase was already tried on {@code cell} of this floor. */
    private static boolean bought(Observation observation, Memory memory, int cell) {
        return memory.windows().shuns(observation.header().depth(), observation.header().branch(), BOUGHT + "[" + cell + "]");
    }

    /**
     * How much this Policy wants {@code heap}: 0 for food, 1 for a potion of healing, 2 for armour, and -1 for
     * a heap it leaves (not for sale as a single priced item, dearer than the gold held, tried already, or not wanted).
     */
    static int rank(Observation observation, Memory memory, HeapView heap, Codex.Knowledge knowledge, Tunables.Vector tunables) {
        if (heap.kind() != HeapKind.FOR_SALE || heap.hidden() || heap.price() <= 0 || heap.price() > observation.hero().gold()
                || bought(observation, memory, heap.cell()) || shopkeeper(observation, heap.cell())) {
            return -1;
        }
        String name = Beliefs.untitled(heap.item());
        Integer energy = Eat.ENERGY.get(name);
        if (energy != null && !Eat.UNEATEN.contains(name)) {
            return (long) Larder.food(observation) + energy <= tunables.getInt(Tunables.BUY_FOOD_CAP) ? 0 : -1;
        }
        if (name.equals(Heal.POTION)) {
            return held(observation, Heal.POTION) < tunables.getInt(Tunables.BUY_HEALING_CAP) ? 1 : -1;
        }
        if (tunables.getInt(Tunables.BUY_ARMOUR) == 1 && betterArmour(observation, name, knowledge)) {
            return 2;
        }
        return -1;
    }

    private static int held(Observation observation, String name) {
        int count = 0;
        for (ItemView item : observation.inventory().items()) {
            if (item.name().equals(name)) {
                count += item.quantity();
            }
        }
        return count;
    }

    /**
     * Whether the armour named {@code name}, new and identified at level 0 as the shop sells it, absorbs more than every
     * armour held by more than the swap margin ({@link Equip#swapMargin}). A worn armour whose level is not shown is
     * weighed at the upgrades the hero is expected to have read ({@link Equip#PROJECTED_UPGRADES}); a held armour the
     * Codex cannot rate keeps the shelf's.
     */
    private static boolean betterArmour(Observation observation, String name, Codex.Knowledge knowledge) {
        Equip equip = Equip.namer(knowledge);
        Equip.Piece candidate = equip.gear(name);
        if (candidate == null || candidate.kind() != ItemKind.ARMOR) {
            return false;
        }
        int strength = observation.hero().strength() + observation.hero().strengthBonus();
        long best = 0;
        for (ItemView item : observation.inventory().items()) {
            if (item.kind() != ItemKind.ARMOR) {
                continue;
            }
            Equip.Piece held = equip.piece(item);
            if (held == null) {
                return false;
            }
            if (item.slot() == EquipSlot.ARMOR && !(item.levelKnown() && item.visiblyUpgraded() > 0)) {
                held = equip.gear(item.name()).atLevel(Equip.PROJECTED_UPGRADES);
            }
            best = Math.max(best, Equip.armourAbsorbed(held, strength));
        }
        return Equip.armourAbsorbed(candidate, strength) > best + Equip.swapMargin(true);
    }

    @Override
    public RunLog.Choice choose(Observation observation, Memory memory, List<Action> offered, Stream stream) {
        MapSection map = observation.map();
        int hero = observation.hero().cell();
        boolean[] walk = Explore.walkable(observation, memory, 0, false);
        HeapView best = null;
        int bestRank = Integer.MAX_VALUE;
        int bestDistance = Integer.MAX_VALUE;
        for (HeapView heap : map.heaps()) {
            int rank = rank(observation, memory, heap, knowledge, tunables);
            if (rank < 0 || rank > bestRank) {
                continue;
            }
            int distance = 0;
            if (heap.cell() != hero) {
                boolean[] open = walk.clone();
                open[heap.cell()] = true;
                distance = Pickup.distances(map, open, hero)[heap.cell()];
                if (distance < 0) {
                    continue;
                }
            }
            if (rank < bestRank || distance < bestDistance) {
                best = heap;
                bestRank = rank;
                bestDistance = distance;
            }
        }
        if (best == null) {
            return null;
        }
        String name = Beliefs.untitled(best.item());
        if (best.cell() == hero) {
            Action buy = new Action.Buy(hero);
            // One click on the cell underfoot: a window that did not open is not asked for again and again.
            return offered.contains(buy) && !memory.last().equals(Beliefs.kind(buy)) ? new RunLog.Choice(buy, Policies.CERTAIN, BUY + name) : null;
        }
        boolean[] open = walk.clone();
        open[best.cell()] = true;
        Action step = Pickup.firstStep(map, open, hero, best.cell(), offered);
        if (step == null) {
            return null;
        }
        return new RunLog.Choice(step, Policies.CERTAIN, step.equals(new Action.Step(best.cell())) ? BUY + name : "shop: " + bestDistance);
    }
}
