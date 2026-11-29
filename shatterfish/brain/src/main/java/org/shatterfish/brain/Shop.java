package org.shatterfish.brain;

import org.shatterfish.api.Action;
import org.shatterfish.api.Alignment;
import org.shatterfish.api.Codex;
import org.shatterfish.api.EquipSlot;
import org.shatterfish.api.HeapKind;
import org.shatterfish.api.HeapView;
import org.shatterfish.api.Heuristic;
import org.shatterfish.api.ItemKind;
import org.shatterfish.api.ItemView;
import org.shatterfish.api.MapSection;
import org.shatterfish.api.Observation;
import org.shatterfish.api.PromptKind;
import org.shatterfish.api.RunLog;
import org.shatterfish.api.Tunables;

import java.util.ArrayList;
import java.util.List;

/**
 * The shop Policy (story 10.53, issue #475): buy what the death audit of depths 6 to 8 found the hero dying
 * without. The depth 6 shop stocks two small rations, a potion of healing and a leather armour among its
 * wares (ShopRoom.java:222-343), and 131 of 145 Runs past Goo died holding 400 gold or more.
 *
 * <p>What the screen shows is all it uses. A for-sale heap is drawn with its top item, and a single item for
 * sale prints its price (Heap.java:371-379), which the Observation carries as {@link HeapView#price()}; the
 * gold is on the hero's status. Nothing here reads the shop's stock beyond the heaps the hero has seen.
 *
 * <p>It wants, in this order:
 * <ol>
 *   <li><b>food</b>, any food the eat Policy knows ({@link Eat#ENERGY}), while the food carried
 *       ({@link Larder#food}) is under {@link #FOOD_BELOW} turns;</li>
 *   <li><b>a potion of healing</b>, only when the heap's title says so (a shop's potions are not identified
 *       unless the Run already knows the kind, so an unnamed potion is never taken for one), while fewer than
 *       {@link #HEALING_HELD} are held;</li>
 *   <li><b>armour</b> that absorbs more than the worn suit by the equip Policy's own margin
 *       ({@link Equip#swapMargin}), both weighed as the equip Policy weighs them, and that the hero's strength
 *       can wear without a penalty.</li>
 * </ol>
 * and only at a price not over the gold held. Of the heaps it wants it goes to the one first in that order, the
 * nearer first.
 *
 * <p>A Step onto a lone item for sale opens the trade window (Hero.java:1066-1077, :1990-1995), so the Policy
 * hands over only the Step onto the heap it wants, and the Buy click when it already stands on it. The prompt
 * Policy then presses the window's buy button when {@link #opened} finds the window to be the one this Policy
 * would have opened ({@link Answers}), and leaves otherwise. The loops this closes: the explore Policy plans
 * around stock (Explore.walkable), the Brain offers no other Policy a Step onto stock or a talk with the
 * shopkeeper ({@link #withheld}), and a heap whose Buy the Brain left is not wanted again.
 */
final class Shop implements Policy {

    /** The Policy's name, as the Decision records it and {@link Brain#policyNames()} lists it. */
    static final String NAME = "shop";

    /** The trade window's buy button, which reads "Buy for 100g" (windows.properties: {@code windows.wndtradeitem.buy}). */
    static final String BUY = "Buy for ";

    /** A potion of healing's name once the Run knows it (PotionOfHealing). */
    static final String HEALING = "potion of healing";

    /** The shopkeeper's name on the screen. */
    static final String KEEPER = "shopkeeper";

    /**
     * Food is bought while the turns of it carried are under this. A small ration holds 150 turns and costs 100
     * gold at depth 6 (SmallRation.java, Shopkeeper.java:201-203), so 600 buys the two the shop holds for a hero
     * with none, and nothing for one with four rations. 0 buys no food.
     */
    @Heuristic("shop-stock")
    static final int FOOD_BELOW = 600;

    /** A potion of healing is bought while fewer than this are held, named. 0 buys none. */
    @Heuristic("shop-stock")
    static final int HEALING_HELD = 1;

    /** 1 buys armour that beats the worn suit at the hero's strength; 0 buys none. */
    @Heuristic("shop-stock")
    static final int ARMOUR = 1;

    private final Codex.Knowledge knowledge;
    private final Equip equip;
    private final Tunables.Vector tunables;

    Shop(Codex.Knowledge knowledge, Tunables.Vector tunables) {
        this.knowledge = knowledge;
        this.equip = Equip.namer(knowledge);
        this.tunables = tunables;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String goal() {
        return "items: buy";
    }

    /** The want of one kind, in the order they are bought. */
    private enum Want { FOOD, HEALING, ARMOUR }

    /** A wanted heap, with its want and the reason the Decision gives. */
    private record Wanted(HeapView heap, Want want, String why) {
    }

    /**
     * Why {@code heap} is wanted now, or null: it is for sale as one priced item, the hero holds the gold, no
     * one stands on it, the Brain has not left its Buy on this floor, and the item is one of the three wants.
     */
    private Wanted wanted(Observation observation, Memory memory, HeapView heap) {
        if (heap.kind() != HeapKind.FOR_SALE || heap.price() <= 0 || heap.price() > observation.hero().gold()
                || observation.actors().actors().stream().anyMatch(actor -> actor.cell() == heap.cell())) {
            return null;
        }
        var header = observation.header();
        if (memory.windows().shuns(header.depth(), header.branch(), new Action.Buy(heap.cell()).toString())) {
            return null;
        }
        String name = Beliefs.untitled(heap.item());
        Integer energy = Eat.ENERGY.get(name);
        if (energy != null && !Eat.UNEATEN.contains(name)) {
            int below = tunables.getInt(Tunables.SHOP_FOOD_BELOW);
            return Larder.food(observation) < below ? new Wanted(heap, Want.FOOD, name + " " + heap.price()) : null;
        }
        if (name.equals(HEALING)) {
            int held = observation.inventory().items().stream().filter(item -> item.name().equals(HEALING))
                    .mapToInt(ItemView::quantity).sum();
            return held < tunables.getInt(Tunables.SHOP_HEALING_HELD) ? new Wanted(heap, Want.HEALING, name + " " + heap.price()) : null;
        }
        if (tunables.getInt(Tunables.SHOP_ARMOUR) > 0 && betterArmour(observation, name)) {
            return new Wanted(heap, Want.ARMOUR, name + " " + heap.price());
        }
        return null;
    }

    /**
     * Whether the suit named {@code name} beats the worn one at the hero's strength, weighed as the equip Policy
     * weighs a spare ({@link Equip#gain}): both at the level the scrolls of upgrade to come will give, the shop's
     * suit shown at level 0. A suit already carried is not bought again; a worn suit the Codex has no plain
     * figures for (a glyph, an unknown name) is not replaced, since the equip Policy would not wear a spare over it.
     */
    private boolean betterArmour(Observation observation, String name) {
        Equip.Piece shop = equip.gear(name);
        if (shop == null || shop.kind() != ItemKind.ARMOR) {
            return false;
        }
        int strength = observation.hero().strength() + observation.hero().strengthBonus();
        if (shop.strength() > strength) {
            return false;
        }
        ItemView worn = null;
        for (ItemView item : observation.inventory().items()) {
            if (item.kind() == ItemKind.ARMOR && item.name().equals(name)) {
                return false;
            }
            if (item.slot() == EquipSlot.ARMOR) {
                worn = item;
            }
        }
        if (worn == null) {
            return true;
        }
        Equip.Piece wearing = equip.piece(worn);
        Equip.Piece base = equip.gear(worn.name());
        if (wearing == null || base == null) {
            return false;
        }
        if (worn.visiblyUpgraded() == 0) {
            wearing = base.atLevel(Equip.PROJECTED_UPGRADES);
        }
        long gain = Equip.armourAbsorbed(shop.atLevel(Equip.PROJECTED_UPGRADES), strength)
                - Equip.armourAbsorbed(wearing, strength);
        return gain > Equip.swapMargin(true);
    }

    /** The heap under the hero, when it is for sale. */
    private static HeapView underfoot(Observation observation) {
        int hero = observation.hero().cell();
        for (HeapView heap : observation.map().heaps()) {
            if (heap.cell() == hero && heap.kind() == HeapKind.FOR_SALE) {
                return heap;
            }
        }
        return null;
    }

    /**
     * Why the trade window on {@code observation} is one this Policy opened, or null: the Brain's last Action was
     * the Step onto the stock or the Buy click on it, the hero stands on the heap, the Policy wants it, and the
     * window draws a buy button at the heap's price. The prompt Policy presses that button for this and leaves
     * every other window ({@link Answers#shop}).
     */
    String opened(Observation observation, Memory memory) {
        if (observation.header().prompt() != PromptKind.SHOP || !(memory.last().equals("Step") || memory.last().equals("Buy"))) {
            return null;
        }
        HeapView heap = underfoot(observation);
        if (heap == null) {
            return null;
        }
        Wanted wanted = wanted(observation, memory, heap);
        if (wanted == null || observation.prompt().options().stream().map(String::strip)
                .noneMatch(label -> label.equals(BUY + heap.price() + "g"))) {
            return null;
        }
        return wanted.why();
    }

    @Override
    public boolean enters(Observation observation, Memory memory) {
        return Calm.quiet(observation, knowledge) && plan(observation, memory) != null;
    }

    /** The heap this Policy goes for and the cells it walks over to reach it. */
    private record Plan(Wanted wanted, boolean[] walk) {
    }

    /**
     * The wanted heap first in the order of wants, the nearer first, reached over cells the Pickup Policy would
     * walk (around the regions the fight Policy retreated from, and through them when nothing is left otherwise)
     * with the heap's own cell opened, since Explore.walkable closes every cell with stock on it, and the actors'
     * cells closed, the shopkeeper's among them. Null when there is none, or the hero has stood still long enough
     * for the Policies below it to take a turn.
     */
    private Plan plan(Observation observation, Memory memory) {
        MapSection map = observation.map();
        int hero = observation.hero().cell();
        List<Wanted> wants = new ArrayList<>();
        for (HeapView heap : map.heaps()) {
            Wanted wanted = wanted(observation, memory, heap);
            if (wanted != null) {
                wants.add(wanted);
            }
        }
        if (wants.isEmpty()) {
            return null;
        }
        for (long keepFor : new long[]{0, tunables.getInt(Tunables.BRAIN_AVOID_WAITS) / 2}) {
            boolean[] base = Explore.walkable(observation, memory, keepFor, false);
            for (var actor : observation.actors().actors()) {
                if (actor.cell() < base.length) {
                    base[actor.cell()] = false;
                }
            }
            Plan best = null;
            int bestDistance = Integer.MAX_VALUE;
            for (Wanted wanted : wants) {
                int cell = wanted.heap().cell();
                boolean[] walk = base.clone();
                walk[cell] = true;
                int distance = cell == hero ? 0 : Pickup.distances(map, walk, hero)[cell];
                if (distance < 0) {
                    continue;
                }
                if (best == null || wanted.want().compareTo(best.wanted().want()) < 0
                        || wanted.want() == best.wanted().want() && distance < bestDistance) {
                    best = new Plan(wanted, walk);
                    bestDistance = distance;
                }
            }
            if (best != null && (best.wanted().heap().cell() == hero || !Pickup.stuck(memory))) {
                return best;
            }
        }
        return null;
    }

    @Override
    public RunLog.Choice choose(Observation observation, Memory memory, List<Action> offered, Stream stream) {
        Plan plan = plan(observation, memory);
        if (plan == null) {
            return null;
        }
        int hero = observation.hero().cell();
        HeapView heap = plan.wanted().heap();
        String why = "buy: " + plan.wanted().why();
        if (heap.cell() == hero) {
            Action buy = new Action.Buy(heap.cell());
            return offered.contains(buy) ? new RunLog.Choice(buy, Policies.CERTAIN, why) : null;
        }
        Action step = Pickup.firstStep(observation.map(), plan.walk(), hero, heap.cell(), offered);
        return step == null ? null : new RunLog.Choice(step, Policies.CERTAIN,
                why + " " + Pickup.distances(observation.map(), plan.walk(), hero)[heap.cell()]);
    }

    /**
     * {@code offered} less what no Policy but this one may be handed on a screen with stock: a Step onto a cell
     * with an item for sale, which opens the trade window, and a talk with the shopkeeper, which opens the
     * window that sells. Both opened a window the Brain only left, and a random draw of either looped.
     */
    static List<Action> withheld(Observation observation, List<Action> offered) {
        List<HeapView> stock = observation.map().heaps().stream().filter(heap -> heap.kind() == HeapKind.FOR_SALE).toList();
        boolean keeper = observation.actors().actors().stream().anyMatch(Shop::isKeeper);
        if (stock.isEmpty() && !keeper) {
            return offered;
        }
        return offered.stream().filter(action -> !(action instanceof Action.Step step
                && stock.stream().anyMatch(heap -> heap.cell() == step.cell()))
                && !(action instanceof Action.Interact talk && observation.actors().actors().stream()
                .anyMatch(actor -> isKeeper(actor) && actor.cell() == talk.cell()))).toList();
    }

    private static boolean isKeeper(org.shatterfish.api.ActorView actor) {
        return actor.name().equalsIgnoreCase(KEEPER) && actor.alignment() != Alignment.ENEMY;
    }
}
