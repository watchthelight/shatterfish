package org.shatterfish.brain;

import org.shatterfish.api.Playbook;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.shatterfish.api.Action;
import org.shatterfish.api.ActorView;
import org.shatterfish.api.Belief;
import org.shatterfish.api.BlobCell;
import org.shatterfish.api.BuffView;
import org.shatterfish.api.Codex;
import org.shatterfish.api.HeroSection;
import org.shatterfish.api.HeroSubclass;
import org.shatterfish.api.Hunger;
import org.shatterfish.api.ItemKind;
import org.shatterfish.api.ItemRef;
import org.shatterfish.api.ItemView;
import org.shatterfish.api.KnownAppearance;
import org.shatterfish.api.Observation;
import org.shatterfish.api.PromptKind;
import org.shatterfish.api.QuickslotView;
import org.shatterfish.api.Tile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The test-item Policy (story 4.10): an unidentified potion is drunk when the knowledge has a use --
 * the hero at half health or below, healing likely enough, a quarter of the hit points left after the
 * worst case -- at the cell that makes that worst case smallest; a scroll is read at full health when
 * its item-picker identities are unlikely; never in a fight or in harm, never twice on a floor that
 * refused it; the hero steps out of its own cloud, through the door it was credited with, and rests.
 */
class TestItemPolicyTest {

    /** Liquid flame or healing, even odds: at depth 1, 30 dry, 9 beside water, 6 on it. */
    private static final Codex.Knowledge FLAME = new Codex.Knowledge(Screens.MANIFEST,
            List.of(new Codex.Identities(ItemKind.POTION, List.of("jade potion", "azure potion"),
                    List.of(new Codex.Candidate("items.potions.PotionOfLiquidFlame", "potion of liquid flame", 3),
                            new Codex.Candidate("items.potions.PotionOfHealing", "potion of healing", 6)))),
            List.of(), List.of());

    /** Toxic gas or healing: at depth 1, 10 in the open and 3 beside a door with a way through. */
    private static final Codex.Knowledge GAS = new Codex.Knowledge(Screens.MANIFEST,
            List.of(new Codex.Identities(ItemKind.POTION, List.of("jade potion", "azure potion"),
                    List.of(new Codex.Candidate("items.potions.PotionOfToxicGas", "potion of toxic gas", 3),
                            new Codex.Candidate("items.potions.PotionOfHealing", "potion of healing", 6)))),
            List.of(), List.of());

    /** A potion that is healing one time in ten: under the reference healing odds. */
    private static final Codex.Knowledge RARE_HEALING = new Codex.Knowledge(Screens.MANIFEST,
            List.of(new Codex.Identities(ItemKind.POTION, List.of("jade potion"),
                    List.of(new Codex.Candidate("items.potions.PotionOfHealing", "potion of healing", 1),
                            new Codex.Candidate("items.potions.PotionOfMindVision", "potion of mind vision", 9)))),
            List.of(), List.of());

    /** A ration: food enough that food is not tight (story 4.13, Larder), so the full behaviour shows. */
    private static final ItemView RATION = Screens.item(ItemKind.FOOD, "ration of food", 1);

    /** Crimson potions that are healing one time in two, and never strength or experience. */
    private static final Codex.Knowledge NO_GAINS = new Codex.Knowledge(Screens.MANIFEST,
            List.of(new Codex.Identities(ItemKind.POTION, List.of("crimson potion"),
                    List.of(new Codex.Candidate("items.potions.PotionOfHealing", "potion of healing", 1),
                            new Codex.Candidate("items.potions.PotionOfMindVision", "potion of mind vision", 1)))),
            List.of(), List.of());

    /** Crimson potions that are strength one time in four (story 4.13's gains). */
    private static final Codex.Knowledge GAINS = new Codex.Knowledge(Screens.MANIFEST,
            List.of(new Codex.Identities(ItemKind.POTION, List.of("crimson potion"),
                    List.of(new Codex.Candidate("items.potions.PotionOfStrength", "potion of strength", 1),
                            new Codex.Candidate("items.potions.PotionOfMindVision", "potion of mind vision", 3)))),
            List.of(), List.of());

    /**
     * Scrolls mostly without an item picker: identify one in seven (under the reference inventory odds),
     * magic mapping and teleportation the rest. {@link Screens#CODEX}'s scrolls are all item-picker
     * scrolls (upgrade and identify).
     */
    private static final Codex.Knowledge SCROLLS = new Codex.Knowledge(Screens.MANIFEST,
            List.of(new Codex.Identities(ItemKind.SCROLL, List.of("scroll of KAUNAN", "scroll of SOWILO"),
                    List.of(new Codex.Candidate("items.scrolls.ScrollOfIdentify", "scroll of identify", 1),
                            new Codex.Candidate("items.scrolls.ScrollOfMagicMapping", "scroll of magic mapping", 3),
                            new Codex.Candidate("items.scrolls.ScrollOfTeleportation", "scroll of teleportation", 3)))),
            List.of(), List.of());

    private static Brain brain(Codex.Knowledge knowledge) {
        return new Brain(knowledge, Screens.WEIGHTS, 7L);
    }

    private static List<Tile> row(int cells, int water, int door) {
        List<Tile> tiles = new ArrayList<>(Collections.nCopies(cells, Tile.EMPTY));
        if (water >= 0) {
            tiles.set(water, Tile.WATER);
        }
        if (door >= 0) {
            tiles.set(door, Tile.DOOR);
        }
        return tiles;
    }

    /** The Steps a one-row floor offers from {@code hero}. */
    private static List<Action> steps(int hero, int cells) {
        List<Action> steps = new ArrayList<>();
        if (hero > 0) {
            steps.add(new Action.Step(hero - 1));
        }
        if (hero < cells - 1) {
            steps.add(new Action.Step(hero + 1));
        }
        return steps;
    }

    private static Action drink(int index, String name, int quantity) {
        return new Action.UseItem(new ItemRef(index, name, quantity), TestItem.DRINK);
    }

    private static Action read(int index, String name, int quantity) {
        return new Action.UseItem(new ItemRef(index, name, quantity), TestItem.READ);
    }

    /** A one-row floor, the hero on its cell, holding {@code items}, offering its Steps and {@code more}. */
    private static Observation screen(int depth, List<Tile> tiles, HeroSection hero, List<ItemView> items,
                                      List<ActorView> actors, List<BlobCell> blobs, List<KnownAppearance> known,
                                      Action... more) {
        List<Action> offered = new ArrayList<>(steps(hero.cell(), tiles.size()));
        offered.addAll(List.of(more));
        return Screens.lab(depth, tiles.size(), tiles, blobs, hero, items, actors, known, offered.toArray(Action[]::new));
    }

    private static Brain.Decided decide(Brain brain, Observation screen) {
        return brain.decide(screen, brain.update(screen, null));
    }

    private static HeroSection hungry(int cell, int hp, int ht) {
        return new HeroSection(cell, "", HeroSubclass.NONE, "", 1, 0, 1, hp, ht, 0, 10, 0, 0, 0, Hunger.HUNGRY,
                List.of(), List.of(), List.of(0, 0, 0, 0),
                Collections.nCopies(HeroSection.QUICKSLOTS, new QuickslotView("", false)));
    }

    /** A memory as it is {@code waits} waits after a test, with this refuge and these balks and clouds. */
    private static Memory after(long waits, long tested, int refuge, List<Memory.Balk> balked, List<Memory.Cloud> clouds) {
        return new Memory(waits, 1, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                Memory.Spot.NOWHERE, 0, true, List.of(), List.of(), "", 0, -1, -1, List.of(), List.of(), "", List.of(),
                Memory.Pack.NONE, Memory.Aim.NONE, -1, Memory.Trial.NONE, balked, 0, tested, clouds, refuge);
    }

    /** The screen with {@code cell} remembered but not in view. */
    private static Observation hide(Observation screen, int cell) {
        org.shatterfish.api.MapSection map = screen.map();
        List<org.shatterfish.api.Fog> fog = new ArrayList<>(map.fog());
        fog.set(cell, org.shatterfish.api.Fog.VISITED);
        org.shatterfish.api.MapSection hidden = new org.shatterfish.api.MapSection(map.width(), map.height(), map.tiles(),
                fog, map.traps(), map.heaps(), map.blobs(), map.feeling(), map.transitions());
        return new Observation(screen.header(), hidden, screen.actors(), screen.hero(), screen.inventory(),
                screen.journal(), screen.log(), screen.actions(), screen.prompt());
    }

    @Test
    @DisplayName("an unknown potion is drunk at half health, plainly, and the reason names it")
    void safe_potion_drunk() {
        ItemView crimson = Screens.unknown(ItemKind.POTION, "crimson potion", 1);
        Observation here = screen(1, row(3, -1, -1), Screens.heroAt(1, 10, 20, List.of()), List.of(crimson),
                List.of(), List.of(), List.of(), drink(0, "crimson potion", 1));
        Brain.Decided decided = decide(brain(Screens.CODEX), here);
        assertEquals("test-item", decided.decision().policy());
        assertEquals(drink(0, "crimson potion", 1), decided.action());
        assertEquals("test: crimson potion (healing_odds_per_mille)", decided.decision().chosen().why());
    }

    @Test
    @DisplayName("a potion that can only heal is drunk only at half health or below, and only when healing is likely enough")
    void potion_needs_a_use() {
        ItemView crimson = Screens.unknown(ItemKind.POTION, "crimson potion", 1);
        TestItem policy = new TestItem(NO_GAINS);
        for (int hp : new int[]{20, 11}) {
            Observation whole = screen(1, row(3, -1, -1), Screens.heroAt(1, hp, 20, List.of()), List.of(crimson),
                    List.of(), List.of(), List.of(), drink(0, "crimson potion", 1));
            assertFalse(policy.enters(whole, Memory.START), hp + " of 20");
        }
        Observation half = screen(1, row(3, -1, -1), Screens.heroAt(1, 10, 20, List.of()), List.of(crimson),
                List.of(), List.of(), List.of(), drink(0, "crimson potion", 1));
        assertTrue(policy.enters(half, Memory.START), "10 of 20");
        ItemView jade = Screens.unknown(ItemKind.POTION, "jade potion", 1);
        Observation rare = screen(1, row(3, -1, -1), Screens.heroAt(1, 10, 20, List.of()), List.of(jade), List.of(),
                List.of(), List.of(), drink(0, "jade potion", 1));
        assertFalse(new TestItem(RARE_HEALING).enters(rare, Memory.START), "healing one time in ten");
    }

    @Test
    @DisplayName("before the Goo seal, a calm hero at full health tries the unknown potion likeliest to heal (issue #432)")
    void preseal_potion_test() {
        ItemView crimson = Screens.unknown(ItemKind.POTION, "crimson potion", 1);
        TestItem policy = new TestItem(NO_GAINS);
        for (int depth : new int[]{4, 5}) {
            Observation whole = screen(depth, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(crimson),
                    List.of(), List.of(), List.of(), drink(0, "crimson potion", 1));
            assertTrue(policy.enters(whole, Memory.START), "depth " + depth + " at full health");
            Brain.Decided decided = decide(brain(NO_GAINS), whole);
            assertEquals(drink(0, "crimson potion", 1), decided.action());
            assertEquals("test: crimson potion (preseal_depth)", decided.decision().chosen().why());
        }
        for (int depth : new int[]{1, 3}) {
            Observation early = screen(depth, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(crimson),
                    List.of(), List.of(), List.of(), drink(0, "crimson potion", 1));
            assertFalse(policy.enters(early, Memory.START), "depth " + depth + " is too early for the lever");
        }
        ItemView jade = Screens.unknown(ItemKind.POTION, "jade potion", 1);
        Observation rare = screen(4, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(jade), List.of(),
                List.of(), List.of(), drink(0, "jade potion", 1));
        assertFalse(new TestItem(RARE_HEALING).enters(rare, Memory.START), "healing one time in ten stays unknown");
        Observation hurt = screen(4, row(3, -1, -1), Screens.heroAt(1, 14, 20, List.of()), List.of(crimson),
                List.of(), List.of(), List.of(), drink(0, "crimson potion", 1));
        assertFalse(policy.enters(hurt, Memory.START), "only at full health");
    }

    /** The worn cloth armour, identified, in the armour slot. */
    private static final ItemView ARMOUR = new ItemView(ItemKind.ARMOR, "cloth armor", 1, true, 0, true, false, "",
            org.shatterfish.api.EquipSlot.ARMOR, List.of(), "");

    @Test
    @DisplayName("with armour worn, an unknown scroll is read onto it at full health, even an item-picker one; a known scroll of upgrade too (story 4.13)")
    void scroll_onto_the_armour() {
        ItemView kaunan = Screens.unknown(ItemKind.SCROLL, "scroll of KAUNAN", 1);
        ItemRef armour = new ItemRef(0, "cloth armor", 1);
        Action onto = new Action.UseItemOn(new ItemRef(1, "scroll of KAUNAN", 1), TestItem.READ, armour);
        Observation worn = screen(1, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(ARMOUR, kaunan),
                List.of(), List.of(), List.of(), read(1, "scroll of KAUNAN", 1), onto);
        TestItem.Plan plan = new TestItem(Screens.CODEX).plan(worn, Memory.START, worn.actions().actions());
        assertEquals(onto, plan.choice().action(), "upgrade or identify likely, and the armour takes an upgrade");
        Observation bare = screen(1, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(kaunan),
                List.of(), List.of(), List.of(), read(0, "scroll of KAUNAN", 1));
        assertFalse(new TestItem(Screens.CODEX).enters(bare, Memory.START), "no armour: the item-picker rule of story 4.10");

        ItemView upgrade = new ItemView(ItemKind.SCROLL, TestItem.UPGRADE, 1, true, 0, true, false, "",
                org.shatterfish.api.EquipSlot.NONE, List.of(TestItem.READ), "");
        Action up = new Action.UseItemOn(new ItemRef(1, TestItem.UPGRADE, 1), TestItem.READ, armour);
        Observation known = screen(1, row(3, -1, -1), Screens.heroAt(1, 12, 20, List.of()), List.of(ARMOUR, upgrade),
                List.of(), List.of(), List.of(), read(1, TestItem.UPGRADE, 1), up);
        TestItem.Plan upgraded = new TestItem(Screens.CODEX).plan(known, Memory.START, known.actions().actions());
        assertEquals(up, upgraded.choice().action(), "a known scroll of upgrade goes onto the armour, at any health");
        assertEquals("upgrade: cloth armor", upgraded.choice().why());
        assertTrue(new TestItem(Screens.CODEX).enters(known, Memory.START), "a known upgrade alone makes the Policy enter");
        for (String buff : List.of(TestItem.BLINDED, TestItem.MAGIC_IMMUNE)) {
            Observation refused = screen(1, row(3, -1, -1), Screens.heroAt(1, 12, 20, List.of(new BuffView(buff, false, 0))),
                    List.of(ARMOUR, upgrade), List.of(), List.of(), List.of(), read(1, TestItem.UPGRADE, 1), up);
            assertNull(TestItem.upgrade(refused, refused.actions().actions(), Playbook.Upgrade.REFERENCE),
                    buff + ": the game refuses the read with no time spent (Scroll.java:179-182)");
            assertFalse(new TestItem(Screens.CODEX).enters(refused, Memory.START), buff);
        }
        Brain.Decided decided = new Brain(Screens.CODEX, Screens.WEIGHTS, 5L).decide(known, Memory.START.belief());
        assertEquals(up, decided.action(), "and the Brain reads it onto the armour: " + decided.decision());
    }

    @Test
    @DisplayName("an upgrade goes onto the worn weapon while its level is no higher than the armour's, else onto the armour (story 4.13)")
    void upgrade_target() {
        for (int[] levels : new int[][]{{0, 0, 1}, {0, 1, 1}, {1, 1, 1}, {2, 1, 0}}) {
            ItemView weapon = new ItemView(ItemKind.WEAPON, "worn shortsword", 1, true, levels[0], true, false, "",
                    org.shatterfish.api.EquipSlot.WEAPON, List.of(), "");
            ItemView armour = new ItemView(ItemKind.ARMOR, "cloth armor", 1, true, levels[1], true, false, "",
                    org.shatterfish.api.EquipSlot.ARMOR, List.of(), "");
            Observation screen = screen(1, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(weapon, armour),
                    List.of(), List.of(), List.of());
            ItemRef expected = levels[2] == 1 ? new ItemRef(0, "worn shortsword", 1) : new ItemRef(1, "cloth armor", 1);
            assertEquals(expected, TestItem.target(screen, Playbook.Upgrade.REFERENCE), "weapon +" + levels[0] + ", armour +" + levels[1]);
        }
        Observation bare = screen(1, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(Screens.item(
                ItemKind.WEAPON, "worn shortsword", 1)), List.of(), List.of(), List.of());
        assertNull(TestItem.target(bare, Playbook.Upgrade.REFERENCE), "no armour worn: no target");
    }

    @Test
    @DisplayName("the Playbook moves the upgrade line and the tie slot: the same screen, other targets (story 7.2)")
    void upgrade_target_follows_the_playbook() {
        ItemView weapon = new ItemView(ItemKind.WEAPON, "worn shortsword", 1, true, 1, true, false, "",
                org.shatterfish.api.EquipSlot.WEAPON, List.of(), "");
        ItemView armour = new ItemView(ItemKind.ARMOR, "cloth armor", 1, true, 1, true, false, "",
                org.shatterfish.api.EquipSlot.ARMOR, List.of(), "");
        Observation tied = screen(1, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(weapon, armour),
                List.of(), List.of(), List.of());
        ItemRef sword = new ItemRef(0, "worn shortsword", 1);
        ItemRef cloth = new ItemRef(1, "cloth armor", 1);
        assertEquals(sword, TestItem.target(tied, Playbook.Upgrade.REFERENCE), "levels tied, the weapon first");
        assertEquals(cloth, TestItem.target(tied, Playbook.Upgrade.REFERENCE.with(java.util.Map.of("tie", "ARMOR"))),
                "levels tied, the Playbook says the armour");
        assertEquals(sword, TestItem.target(tied, Playbook.Upgrade.REFERENCE.with(java.util.Map.of("weapon_lead", 1L, "tie", "ARMOR"))),
                "a lead of one: the weapon may be one level ahead before the armour is upgraded");
        assertEquals(cloth, TestItem.target(tied, Playbook.Upgrade.REFERENCE.with(java.util.Map.of("weapon_lead", -1L))),
                "a lead of minus one: the armour first until it is one level behind");
    }

    @Test
    @DisplayName("the Playbook's healing odds and class entries are what the Policy decides by (story 7.2)")
    void identify_follows_the_playbook() {
        ItemView crimson = Screens.unknown(ItemKind.POTION, "crimson potion", 1);
        Observation half = screen(1, row(3, -1, -1), Screens.heroAt(1, 10, 20, List.of()), List.of(crimson),
                List.of(), List.of(), List.of(), drink(0, "crimson potion", 1));
        TestItem reference = new TestItem(Screens.CODEX);
        assertTrue(reference.enters(half, Memory.START), "the reference odds drink it: a crimson potion at half health");
        Playbook strict = new Playbook("shatterfish", 1, Playbook.Identify.REFERENCE.with(java.util.Map.of(
                "healing_odds_per_mille", 1000L, "gain_odds_per_mille", 1000L)), Playbook.Upgrade.REFERENCE, List.of());
        assertFalse(new TestItem(Screens.CODEX, strict).enters(half, Memory.START), "odds of one in one: never a gamble");
        // A class entry for another class changes nothing here; one for the hero's own class does.
        org.shatterfish.api.HeroClass heroClass = half.header().heroClass();
        org.shatterfish.api.HeroClass elsewhere = heroClass == org.shatterfish.api.HeroClass.MAGE
                ? org.shatterfish.api.HeroClass.ROGUE : org.shatterfish.api.HeroClass.MAGE;
        Playbook other = new Playbook("shatterfish", 1, Playbook.Identify.REFERENCE, Playbook.Upgrade.REFERENCE, List.of(
                new Playbook.ClassEntry(elsewhere, strict.identify(), Playbook.Upgrade.REFERENCE)));
        assertTrue(new TestItem(Screens.CODEX, other).enters(half, Memory.START), "another class's entry leaves the hero alone");
        Playbook own = new Playbook("shatterfish", 1, Playbook.Identify.REFERENCE, Playbook.Upgrade.REFERENCE, List.of(
                new Playbook.ClassEntry(heroClass, strict.identify(), Playbook.Upgrade.REFERENCE)));
        assertFalse(new TestItem(Screens.CODEX, own).enters(half, Memory.START), "the hero's own entry decides");
    }

    @Test
    @DisplayName("an unknown scroll is read onto the upgrade's target, the weapon, but never onto the Mage's staff (story 4.13)")
    void unknown_scroll_target() {
        ItemView kaunan = Screens.unknown(ItemKind.SCROLL, "scroll of KAUNAN", 1);
        for (String weaponName : List.of("worn shortsword", "mage's staff of magic missile")) {
            ItemView weapon = new ItemView(ItemKind.WEAPON, weaponName, 1, true, 0, true, false, "",
                    org.shatterfish.api.EquipSlot.WEAPON, List.of(), "");
            ItemRef onto = weaponName.startsWith(Fight.MAGES_STAFF) ? new ItemRef(1, "cloth armor", 1)
                    : new ItemRef(0, weaponName, 1);
            Action read = new Action.UseItemOn(new ItemRef(2, "scroll of KAUNAN", 1), TestItem.READ, onto);
            Observation worn = screen(1, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()),
                    List.of(weapon, ARMOUR, kaunan), List.of(), List.of(), List.of(), read(2, "scroll of KAUNAN", 1), read);
            TestItem.Plan plan = new TestItem(Screens.CODEX).plan(worn, Memory.START, worn.actions().actions());
            assertEquals(read, plan.choice().action(), weaponName);
        }
    }

    @Test
    @DisplayName("a potion likely enough to be strength or experience is drunk at any health, the reserve kept (story 4.13)")
    void potion_for_gains() {
        ItemView crimson = Screens.unknown(ItemKind.POTION, "crimson potion", 1);
        TestItem policy = new TestItem(GAINS);
        for (int hp : new int[]{20, 15, 10}) {
            Observation screen = screen(1, row(3, -1, -1), Screens.heroAt(1, hp, 20, List.of()), List.of(crimson),
                    List.of(), List.of(), List.of(), drink(0, "crimson potion", 1));
            assertTrue(policy.enters(screen, Memory.START), hp + " of 20: strength one time in four");
        }
        Observation none = screen(1, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(crimson),
                List.of(), List.of(), List.of(), drink(0, "crimson potion", 1));
        assertFalse(new TestItem(NO_GAINS).enters(none, Memory.START), "no strength or experience among the candidates");
        // Gas and flame among the candidates: drunk at full health, where the worst of them is survived,
        // and not at 4 of 20, where it is not (SafeTest), gains or no gains.
        TestItem harmful = new TestItem(GAINS_HARM);
        Action drink = new Action.UseItem(new ItemRef(0, "crimson potion", 1), TestItem.DRINK);
        Observation whole = screen(1, row(3, -1, -1), Screens.heroAt(1, 60, 60, List.of()), List.of(crimson),
                List.of(), List.of(), List.of(), drink(0, "crimson potion", 1));
        TestItem.Plan drunk = harmful.plan(whole, Memory.START, whole.actions().actions());
        assertEquals(drink, drunk == null ? null : drunk.choice().action(), "60 of 60 survives gas or flame");
        Observation low = screen(1, row(3, -1, -1), Screens.heroAt(1, 4, 20, List.of()), List.of(crimson),
                List.of(), List.of(), List.of(), drink(0, "crimson potion", 1));
        TestItem.Plan risked = harmful.plan(low, Memory.START, low.actions().actions());
        assertNotEquals(drink, risked == null ? null : risked.choice().action(), "4 of 20: gas or flame would kill");
    }

    /** Crimson potions that are strength one time in three, else toxic gas or liquid flame. */
    private static final Codex.Knowledge GAINS_HARM = new Codex.Knowledge(Screens.MANIFEST,
            List.of(new Codex.Identities(ItemKind.POTION, List.of("crimson potion"),
                    List.of(new Codex.Candidate("items.potions.PotionOfStrength", "potion of strength", 1),
                            new Codex.Candidate("items.potions.PotionOfToxicGas", "potion of toxic gas", 1),
                            new Codex.Candidate("items.potions.PotionOfLiquidFlame", "potion of liquid flame", 1)))),
            List.of(), List.of());

    @Test
    @DisplayName("a scroll is read only at full health, and only while its item-picker identities are unlikely")
    void scroll_needs_a_use() {
        ItemView kaunan = Screens.unknown(ItemKind.SCROLL, "scroll of KAUNAN", 1);
        Observation whole = screen(2, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(kaunan),
                List.of(), List.of(), List.of(), read(0, "scroll of KAUNAN", 1));
        assertTrue(new TestItem(SCROLLS).enters(whole, Memory.START), "identify one in seven, full health, a fresh floor");
        Observation hurt = screen(2, row(3, -1, -1), Screens.heroAt(1, 19, 20, List.of()), List.of(kaunan),
                List.of(), List.of(), List.of(), read(0, "scroll of KAUNAN", 1));
        assertFalse(new TestItem(SCROLLS).enters(hurt, Memory.START), "19 of 20: Lullaby would not be harmless");
        assertFalse(new TestItem(Screens.CODEX).enters(whole, Memory.START),
                "upgrade or identify: a read would be spent on the picker");
    }

    @Test
    @DisplayName("never in a fight: an enemy in view keeps the Policy out")
    void not_in_a_fight() {
        ItemView crimson = Screens.unknown(ItemKind.POTION, "crimson potion", 1);
        Observation fight = screen(1, row(3, -1, -1), Screens.heroAt(1, 10, 20, List.of()), List.of(crimson),
                List.of(Screens.enemy("rat", 2)), List.of(), List.of(), drink(0, "crimson potion", 1));
        assertNotEquals("test-item", decide(brain(Screens.CODEX), fight).decision().policy());
        assertFalse(new TestItem(Screens.CODEX).enters(fight, Memory.START));
    }

    @Test
    @DisplayName("never a test while standing in fire or gas, escaping or not")
    void no_test_in_harm() {
        ItemView crimson = Screens.unknown(ItemKind.POTION, "crimson potion", 1);
        Observation inGas = screen(1, row(3, -1, -1), Screens.heroAt(1, 10, 20, List.of()), List.of(crimson),
                List.of(), List.of(new BlobCell(1, List.of("ToxicGas"))), List.of(), drink(0, "crimson potion", 1));
        TestItem policy = new TestItem(Screens.CODEX);
        assertFalse(policy.enters(inGas, Memory.START), "another's cloud: no escape, and no test");
        assertNull(policy.plan(inGas, Memory.START, inGas.actions().actions()));
        Memory spent = after(Playbook.Identify.REFERENCE.escapeWaits() + 5, 0, -1, List.of(), List.of());
        assertNull(policy.plan(inGas, spent, inGas.actions().actions()), "the escape's waits over: still no test");
    }

    @Test
    @DisplayName("it ranks below heal, fight and eat and above pick-up, equip and explore")
    void placement() {
        List<String> policies = brain(Screens.CODEX).policies();
        assertTrue(policies.indexOf("test-item") > policies.indexOf("eat"), policies.toString());
        assertTrue(policies.indexOf("test-item") > policies.indexOf("heal"), policies.toString());
        assertTrue(policies.indexOf("test-item") < policies.indexOf("pick-up"), policies.toString());
        assertTrue(policies.indexOf("test-item") < policies.indexOf("explore"), policies.toString());
    }

    @Test
    @DisplayName("lethal here, a reserve left on water five Steps away: it walks there, one Step a wait, and drinks on the water")
    void lethal_here_walks_to_water() {
        Brain brain = brain(FLAME);
        ItemView jade = Screens.unknown(ItemKind.POTION, "jade potion", 1);
        List<Tile> tiles = row(7, 6, -1);
        Belief belief = null;
        List<Action> taken = new ArrayList<>();
        for (int hero = 1; hero <= 6; hero++) {
            Observation screen = screen(1, tiles, Screens.heroAt(hero, 20, 40, List.of()), List.of(jade, RATION), List.of(),
                    List.of(), List.of(), drink(0, "jade potion", 1));
            belief = brain.update(screen, belief);
            Brain.Decided decided = brain.decide(screen, belief);
            assertEquals("test-item", decided.decision().policy(), "at " + hero);
            taken.add(decided.action());
            belief = brain.handed(screen, belief, decided);
        }
        assertEquals(List.of(new Action.Step(2), new Action.Step(3), new Action.Step(4), new Action.Step(5),
                new Action.Step(6), drink(0, "jade potion", 1)), taken);
    }

    @Test
    @DisplayName("survivable is not enough for a potion: a quarter of the hit points must be left after the worst case")
    void reserve_margin() {
        assertTrue(TestItem.reserved(20, 40, 10));
        assertFalse(TestItem.reserved(20, 40, 11));
        ItemView jade = Screens.unknown(ItemKind.POTION, "jade potion", 1);
        Observation onWater = screen(1, row(3, 1, -1), Screens.heroAt(1, 8, 20, List.of()), List.of(jade), List.of(),
                List.of(), List.of(), drink(0, "jade potion", 1));
        TestItem policy = new TestItem(FLAME);
        assertTrue(SafeTest.of(SafeTest.candidates(new Beliefs.Guess("jade potion", ItemKind.POTION,
                List.of(new Beliefs.Odds("potion of liquid flame", 0.5), new Beliefs.Odds("potion of healing", 0.5))),
                FLAME), onWater).safe(), "6 against 8 is survivable");
        assertNull(policy.plan(onWater, Memory.START, onWater.actions().actions()), "but leaves 2 of 20: no drink");
    }

    @Test
    @DisplayName("lethal everywhere in reach: not tried, and the Policy does not take the wait")
    void lethal_everywhere_untested() {
        ItemView jade = Screens.unknown(ItemKind.POTION, "jade potion", 1);
        Observation weak = screen(1, row(7, 6, -1), Screens.heroAt(1, 5, 40, List.of()), List.of(jade), List.of(),
                List.of(), List.of(), drink(0, "jade potion", 1));
        assertNull(new TestItem(FLAME).plan(weak, Memory.START, weak.actions().actions()));
        assertNotEquals("test-item", decide(brain(FLAME), weak).decision().policy());
        Observation farWater = screen(1, row(12, 11, -1), Screens.heroAt(1, 20, 40, List.of()), List.of(jade),
                List.of(), List.of(), List.of(), drink(0, "jade potion", 1));
        assertNull(new TestItem(FLAME).plan(farWater, Memory.START, farWater.actions().actions()),
                "water ten Steps away is beyond reach");
    }

    @Test
    @DisplayName("a door with a way through beside the cell cuts toxic gas's worst case; the Policy steps beside it to drink")
    void door_shortens_gas() {
        ItemView jade = Screens.unknown(ItemKind.POTION, "jade potion", 1);
        List<Tile> tiles = row(4, -1, 2);
        Observation screen = screen(1, tiles, Screens.heroAt(0, 14, 40, List.of()), List.of(jade, RATION), List.of(),
                List.of(), List.of(), drink(0, "jade potion", 1));
        List<SafeTest.Candidate> candidates = SafeTest.candidates(new Beliefs.Guess("jade potion", ItemKind.POTION,
                List.of(new Beliefs.Odds("potion of toxic gas", 0.5), new Beliefs.Odds("potion of healing", 0.5))), GAS);
        assertEquals(10, SafeTest.of(candidates, screen, 0).worst().damage(), "ten turns in the open");
        assertEquals(3, SafeTest.of(candidates, screen, 1).worst().damage(), "three beside the door");
        assertEquals(3, SafeTest.refuge(screen, 1), "the refuge is the cell beyond the door");
        Brain.Decided decided = decide(brain(GAS), screen);
        assertEquals(new Action.Step(1), decided.action());
        assertEquals("cell: jade potion (reach)", decided.decision().chosen().why());
        Observation beside = screen(1, tiles, Screens.heroAt(1, 14, 40, List.of()), List.of(jade), List.of(),
                List.of(), List.of(), drink(0, "jade potion", 1));
        Brain brain = brain(GAS);
        Belief belief = brain.update(beside, null);
        Brain.Decided drunk = brain.decide(beside, belief);
        assertEquals(drink(0, "jade potion", 1), drunk.action());
        assertEquals(3, Memory.of(brain.handed(beside, belief, drunk)).refuge(), "the drink records the refuge");
    }

    @Test
    @DisplayName("a walk to a testing cell goes on through a doorway it passes, where nothing is tested (issue #174)")
    void walk_through_a_doorway() {
        ItemView jade = Screens.unknown(ItemKind.POTION, "jade potion", 1);
        // The testing cell is 4, beside the door at 5 with a way through; the hero stands in the doorway at 2.
        List<Tile> tiles = row(7, -1, 5);
        tiles.set(2, Tile.OPEN_DOOR);
        Observation inDoor = screen(1, tiles, Screens.heroAt(2, 14, 40, List.of()), List.of(jade, RATION), List.of(),
                List.of(), List.of(), drink(0, "jade potion", 1));
        Memory walking = new Memory(3, 1, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                new Memory.Spot(1, 0, 2), 0, true, List.of(), List.of(), "Step", 0, -1, -1, List.of(), List.of(), "",
                List.of(), Memory.Pack.NONE, Memory.Aim.NONE, -1, Memory.Trial.NONE, List.of(), 1, -1, List.of(), -1);
        TestItem policy = new TestItem(GAS);
        assertTrue(TestItem.passing(inDoor, walking));
        assertTrue(policy.enters(inDoor, walking), "mid-walk, the doorway does not stop the walk");
        TestItem.Plan plan = policy.plan(inDoor, walking, inDoor.actions().actions());
        assertTrue(plan != null && plan.choice().action() instanceof Action.Step, String.valueOf(plan));
        assertEquals("cell: jade potion (reach)", plan.choice().why());
        assertFalse(TestItem.passing(inDoor, Memory.START), "not walking: the doorway stops it, as before");
        assertFalse(policy.enters(inDoor, Memory.START));
    }

    @Test
    @DisplayName("a door with no way through is no credit: the escape could not leave the gas behind it")
    void door_without_a_way_through() {
        List<Tile> tiles = row(4, -1, 2);
        tiles.set(3, Tile.WALL);
        Observation walled = screen(1, tiles, Screens.heroAt(0, 20, 40, List.of()), List.of(), List.of(), List.of(),
                List.of());
        List<SafeTest.Candidate> candidates = SafeTest.candidates(new Beliefs.Guess("jade potion", ItemKind.POTION,
                List.of(new Beliefs.Odds("potion of toxic gas", 0.5), new Beliefs.Odds("potion of healing", 0.5))), GAS);
        assertEquals(-1, SafeTest.refuge(walled, 1));
        assertEquals(10, SafeTest.of(candidates, walled, 1).worst().damage());
    }

    @Test
    @DisplayName("the door the hero stands in counts: it shuts behind the hero; a door held open does not")
    void doorway_counts() {
        List<SafeTest.Candidate> candidates = SafeTest.candidates(new Beliefs.Guess("jade potion", ItemKind.POTION,
                List.of(new Beliefs.Odds("potion of toxic gas", 0.5), new Beliefs.Odds("potion of healing", 0.5))), GAS);
        List<Tile> open = row(4, -1, -1);
        open.set(2, Tile.OPEN_DOOR);
        Observation inTheDoor = screen(1, open, Screens.heroAt(2, 20, 20, List.of()), List.of(), List.of(), List.of(),
                List.of());
        assertEquals(3, SafeTest.of(candidates, inTheDoor, 1).worst().damage(), "the hero's own doorway shuts behind it");
        Observation shutBeside = screen(1, row(4, -1, 2), Screens.heroAt(0, 20, 20, List.of()), List.of(), List.of(),
                List.of(), List.of());
        assertEquals(3, SafeTest.of(candidates, shutBeside, 1).worst().damage(), "the same cell, the door shut");
        Observation openBeside = screen(1, open, Screens.heroAt(0, 20, 20, List.of()), List.of(), List.of(), List.of(),
                List.of());
        assertEquals(10, SafeTest.of(candidates, openBeside, 1).worst().damage(),
                "a door open with nobody the screen shows in it is held open: no refuge");
    }

    @Test
    @DisplayName("worth most first: the appearance with more copies held goes before one with fewer")
    void most_worth_first() {
        ItemView amber = Screens.unknown(ItemKind.POTION, "amber potion", 1);
        ItemView crimson = Screens.unknown(ItemKind.POTION, "crimson potion", 2);
        Observation screen = screen(1, row(3, -1, -1), Screens.heroAt(1, 10, 20, List.of()), List.of(amber, crimson),
                List.of(), List.of(), List.of(), drink(0, "amber potion", 1), drink(1, "crimson potion", 2));
        assertEquals(drink(1, "crimson potion", 2), decide(brain(Screens.CODEX), screen).action());
    }

    @Test
    @DisplayName("what a test identifies narrows every other appearance's candidates through the journal")
    void candidates_narrow() {
        ItemView amber = Screens.unknown(ItemKind.POTION, "amber potion", 1);
        Observation before = screen(1, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(amber),
                List.of(), List.of(), List.of());
        Observation after = screen(1, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(amber),
                List.of(), List.of(), List.of(new KnownAppearance(ItemKind.POTION, "potion of healing")));
        List<String> was = Beliefs.identities(before, Screens.CODEX).get(0).odds().stream().map(Beliefs.Odds::name).toList();
        List<String> is = Beliefs.identities(after, Screens.CODEX).get(0).odds().stream().map(Beliefs.Odds::name).toList();
        assertTrue(was.contains("potion of healing"), was.toString());
        assertFalse(is.contains("potion of healing"), is.toString());
        assertEquals(was.size() - 1, is.size());
    }

    @Test
    @DisplayName("a test the game did not carry out is balked at: not tried again on that floor, tried again on the next")
    void refused_test_balks() {
        Brain brain = brain(SCROLLS);
        ItemView kaunan = Screens.unknown(ItemKind.SCROLL, "scroll of KAUNAN", 1);
        Observation screen = screen(2, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(kaunan),
                List.of(), List.of(), List.of(), read(0, "scroll of KAUNAN", 1));
        assertEquals(read(0, "scroll of KAUNAN", 1), decide(brain, screen).action(), "the first time, it reads");
        List<String> policies = new ArrayList<>();
        Belief belief = null;
        for (int wait = 0; wait < 6; wait++) {
            belief = brain.update(screen, belief);
            Brain.Decided decided = brain.decide(screen, belief);
            policies.add(decided.decision().policy());
            belief = brain.handed(screen, belief, decided);
        }
        assertEquals("test-item", policies.get(0));
        assertTrue(policies.subList(1, 6).stream().noneMatch("test-item"::equals), policies.toString());
        Observation below = screen(3, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(kaunan),
                List.of(), List.of(), List.of(), read(0, "scroll of KAUNAN", 1));
        belief = brain.update(below, belief);
        assertEquals("test-item", brain.decide(below, belief).decision().policy(), "a new floor tries it again");
    }

    @Test
    @DisplayName("a test that happened is no balk: the appearance left the pack")
    void carried_out_is_no_balk() {
        Brain brain = brain(SCROLLS);
        ItemView kaunan = Screens.unknown(ItemKind.SCROLL, "scroll of KAUNAN", 2);
        ItemView sowilo = Screens.unknown(ItemKind.SCROLL, "scroll of SOWILO", 1);
        Observation before = screen(2, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(kaunan, sowilo),
                List.of(), List.of(), List.of(), read(0, "scroll of KAUNAN", 2), read(1, "scroll of SOWILO", 1));
        assertEquals(read(0, "scroll of KAUNAN", 2), decide(brain, before).action());
        Observation after = screen(2, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()),
                List.of(Screens.unknown(ItemKind.SCROLL, "scroll of KAUNAN", 1), sowilo), List.of(), List.of(),
                List.of(), read(0, "scroll of KAUNAN", 1), read(1, "scroll of SOWILO", 1));
        Belief belief = Screens.drive(brain, before, after);
        assertEquals(List.of(), Memory.of(belief).balked(), "one of two was read: carried out");
    }

    @Test
    @DisplayName("an appearance with one candidate left is known by elimination and not tried, even healing at half health")
    void single_candidate_skipped() {
        ItemView crimson = Screens.unknown(ItemKind.POTION, "crimson potion", 1);
        Observation screen = screen(2, row(3, -1, -1), Screens.heroAt(1, 10, 20, List.of()), List.of(crimson),
                List.of(), List.of(), List.of(new KnownAppearance(ItemKind.POTION, "potion of strength"),
                        new KnownAppearance(ItemKind.POTION, "potion of mind vision"),
                        new KnownAppearance(ItemKind.POTION, "potion of frost")),
                drink(0, "crimson potion", 1));
        assertEquals("potion of healing", Beliefs.identities(screen, Screens.CODEX).get(0).odds().get(0).name());
        assertEquals(1, Beliefs.identities(screen, Screens.CODEX).get(0).odds().size());
        assertFalse(new TestItem(Screens.CODEX).enters(screen, Memory.START));
    }

    @Test
    @DisplayName("a scroll is read plainly, never onto another item: an unknown upgrade read onto one opens a window no Action answers")
    void scroll_read_plainly() {
        ItemView kaunan = Screens.unknown(ItemKind.SCROLL, "scroll of KAUNAN", 1);
        ItemView tome = Screens.using("holy tome", "DROP");
        ItemRef kaunanRef = new ItemRef(0, "scroll of KAUNAN", 1);
        Observation screen = screen(2, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(kaunan, tome),
                List.of(), List.of(), List.of(), new Action.UseItemOn(kaunanRef, TestItem.READ,
                        new ItemRef(1, "holy tome", 1)), read(0, "scroll of KAUNAN", 1));
        assertEquals(read(0, "scroll of KAUNAN", 1), decide(brain(SCROLLS), screen).action());
    }

    @Test
    @DisplayName("not read while blinded or immune to magic, which the game refuses without a turn")
    void no_read_blind() {
        ItemView kaunan = Screens.unknown(ItemKind.SCROLL, "scroll of KAUNAN", 1);
        for (String buff : List.of(TestItem.BLINDED, TestItem.MAGIC_IMMUNE)) {
            Observation screen = screen(1, row(3, -1, -1),
                    Screens.heroAt(1, 20, 20, List.of(new BuffView(buff, false, 0))), List.of(kaunan), List.of(),
                    List.of(), List.of(), read(0, "scroll of KAUNAN", 1));
            assertFalse(new TestItem(SCROLLS).enters(screen, Memory.START), buff);
        }
    }

    @Test
    @DisplayName("the scroll's cancel confirmation is answered yes: no would reopen the picker")
    void cancel_confirmation_answered_yes() {
        // InventoryScroll.WndConfirmCancel (InventoryScroll.java:56-80, items.properties:1155-1157).
        Brain.Decided decided = brain(Screens.CODEX).decide(Screens.prompted(PromptKind.ITEM, "Scroll Of Upgrade",
                Policies.SCROLL_CANCEL, List.of("Yes, I'm positive", "No, I changed my mind"),
                new Action.AnswerPrompt(0), new Action.AnswerPrompt(1)), null);
        assertEquals(new Action.AnswerPrompt(0), decided.action());
    }

    @Test
    @DisplayName("every other item confirmation is declined: a known harmful potion is not drunk, a beneficial one not thrown")
    void item_confirmations_declined() {
        // Potion.java:239-252 (items.properties:738, :740-742) and :265-281.
        Brain.Decided harmful = brain(Screens.CODEX).decide(Screens.prompted(PromptKind.HARMFUL_POTION,
                "Harmful potion!", "Are you sure you want to drink it? In most cases you should throw such potions at"
                        + " your enemies.", List.of("Yes, I know what I'm doing", "No, I changed my mind"),
                new Action.AnswerPrompt(0), new Action.AnswerPrompt(1)), null);
        assertEquals(new Action.AnswerPrompt(1), harmful.action());
        assertEquals("decline: No, I changed my mind", harmful.decision().chosen().why());
        Brain.Decided beneficial = brain(Screens.CODEX).decide(Screens.prompted(PromptKind.ITEM, "Beneficial potion",
                "Are you sure you want to throw it?", List.of("Yes, I know what I'm doing", "No, I changed my mind"),
                new Action.AnswerPrompt(0), new Action.AnswerPrompt(1)), null);
        assertEquals(new Action.AnswerPrompt(1), beneficial.action());
        Brain.Decided other = brain(Screens.CODEX).decide(Screens.prompted(PromptKind.OTHER, "Warp beacon",
                "Where to?", List.of("Yes, I know what I'm doing", "No, I changed my mind"),
                new Action.AnswerPrompt(0), new Action.AnswerPrompt(1)), null);
        // Story 4.10 declined only item Prompts this way and left the rest to story 4.11's lowest answer;
        // issue #170 found the chasm's "yes" pressed so, and "No, I changed my mind" now declines any kind.
        assertEquals(new Action.AnswerPrompt(1), other.action(), "any kind is declined by the same words (issue #170)");
    }

    @Test
    @DisplayName("out of its own gas: after its test, one Step a wait toward the nearest clear cell, then nothing to escape")
    void escapes_its_gas() {
        Brain brain = brain(Screens.CODEX);
        List<Tile> tiles = row(5, -1, -1);
        List<BlobCell> gas = List.of(new BlobCell(0, List.of("ToxicGas")), new BlobCell(1, List.of("ToxicGas")),
                new BlobCell(2, List.of("ToxicGas")));
        Observation drinking = screen(1, tiles, Screens.heroAt(1, 10, 20, List.of()),
                List.of(Screens.unknown(ItemKind.POTION, "crimson potion", 1)), List.of(), List.of(), List.of(),
                drink(0, "crimson potion", 1));
        Belief belief = brain.update(drinking, null);
        Brain.Decided drunk = brain.decide(drinking, belief);
        assertEquals(drink(0, "crimson potion", 1), drunk.action());
        belief = brain.handed(drinking, belief, drunk);
        List<Action> taken = new ArrayList<>();
        List<String> why = new ArrayList<>();
        for (int hero = 1; hero <= 4; hero++) {
            Observation screen = screen(1, tiles, Screens.heroAt(hero, 20, 20, List.of()), List.of(), List.of(), gas,
                    List.of());
            belief = brain.update(screen, belief);
            Brain.Decided decided = brain.decide(screen, belief);
            if (hero < 4) {
                // In the cloud the escape Policy steps out (issue #408); at its edge the test-item Policy goes on.
                assertEquals(hero < 3 ? "escape" : "test-item", decided.decision().policy(), "in the gas or at its edge at " + hero);
                why.add(decided.decision().chosen().why());
            } else {
                assertNotEquals("test-item", decided.decision().policy(), "clear of it");
            }
            taken.add(decided.action());
            belief = brain.handed(screen, belief, decided);
        }
        assertEquals(List.of(new Action.Step(2), new Action.Step(3), new Action.Step(4)), taken.subList(0, 3));
        assertEquals(List.of("escape: ToxicGas", "escape: ToxicGas", "escape: edge (escape_waits)"), why);

        // Dizzy in the gas (story 4.13): the Brain withholds a dizzy hero's Steps on a calm screen, but
        // not in harm, where a Step the vertigo may turn still beats staying in the cloud.
        belief = brain.update(drinking, null);
        belief = brain.handed(drinking, belief, brain.decide(drinking, belief));
        Observation dizzy = screen(1, tiles, Screens.heroAt(1, 20, 20,
                List.of(new BuffView(Explore.VERTIGO, false, 0))), List.of(), List.of(), gas, List.of());
        belief = brain.update(dizzy, belief);
        Brain.Decided stepped = brain.decide(dizzy, belief);
        assertEquals(new Action.Step(2), stepped.action(), stepped.decision().toString());
    }

    @Test
    @DisplayName("after its test the hero leaves the cloud's edge before it rests or drinks again, over several screens")
    void no_rest_or_test_at_the_edge() {
        Brain brain = brain(Screens.CODEX);
        List<Tile> tiles = row(8, -1, -1);
        ItemView crimson = Screens.unknown(ItemKind.POTION, "crimson potion", 1);
        ItemView amber = Screens.unknown(ItemKind.POTION, "amber potion", 1);
        Observation drinking = screen(1, tiles, Screens.heroAt(1, 10, 20, List.of()), List.of(crimson, amber),
                List.of(), List.of(), List.of(), drink(0, "crimson potion", 1), drink(1, "amber potion", 1));
        Belief belief = brain.update(drinking, null);
        Brain.Decided drunk = brain.decide(drinking, belief);
        assertEquals(drink(0, "crimson potion", 1), drunk.action());
        belief = brain.handed(drinking, belief, drunk);
        // The cloud grows from 0-2 to 0-3 and stays; the hero, hurt and holding amber, is at 1, 2, 3, 4, 5.
        List<String> why = new ArrayList<>();
        int[] reach = {2, 3, 3, 3, 3};
        for (int wait = 0; wait < reach.length; wait++) {
            int hero = 1 + wait;
            List<BlobCell> gas = new ArrayList<>();
            for (int cell = 0; cell <= reach[wait]; cell++) {
                gas.add(new BlobCell(cell, List.of("ToxicGas")));
            }
            Observation screen = screen(1, tiles, Screens.heroAt(hero, 10, 20, List.of()), List.of(amber), List.of(),
                    gas, List.of(), drink(0, "amber potion", 1), new Action.Rest(true));
            belief = brain.update(screen, belief);
            Brain.Decided decided = brain.decide(screen, belief);
            why.add(decided.decision().policy() + " " + decided.decision().chosen().why());
            belief = brain.handed(screen, belief, decided);
        }
        assertEquals(List.of("escape escape: ToxicGas", "escape escape: ToxicGas", "escape escape: ToxicGas",
                "test-item escape: edge (escape_waits)", "test-item test: amber potion (healing_odds_per_mille)"), why,
                "no drink and no rest until the cell and its neighbours are clear");
    }

    @Test
    @DisplayName("while a cloud is about, the escape carries on to the refuge beyond the credited door")
    void escape_carries_on_to_the_refuge() {
        List<Tile> tiles = row(7, -1, -1);
        Memory tested = Memory.START.trying(new Memory.Trial("jade potion", 1, -1), 6);
        Observation onTheWay = screen(1, tiles, Screens.heroAt(4, 20, 20, List.of()), List.of(), List.of(),
                List.of(new BlobCell(0, List.of("ToxicGas"))), List.of());
        assertTrue(TestItem.escaping(onTheWay, tested, Playbook.Identify.REFERENCE), "clear here, but not yet through the door");
        assertEquals(new Action.Step(5), TestItem.escape(onTheWay, tested, onTheWay.actions().actions(), Playbook.Identify.REFERENCE));
        Observation there = screen(1, tiles, Screens.heroAt(6, 20, 20, List.of()), List.of(), List.of(),
                List.of(new BlobCell(0, List.of("ToxicGas"))), List.of());
        assertFalse(TestItem.escaping(there, tested, Playbook.Identify.REFERENCE), "on the refuge");
        Observation noCloud = screen(1, tiles, Screens.heroAt(4, 20, 20, List.of()), List.of(), List.of(), List.of(),
                List.of());
        assertFalse(TestItem.escaping(noCloud, tested, Playbook.Identify.REFERENCE), "no cloud anywhere: a harmless potion, nothing to flee");
    }

    @Test
    @DisplayName("not in a doorway: a hero standing in one holds the door open")
    void not_in_a_doorway() {
        List<Tile> tiles = row(3, -1, -1);
        tiles.set(1, Tile.OPEN_DOOR);
        ItemView crimson = Screens.unknown(ItemKind.POTION, "crimson potion", 1);
        Observation inDoor = screen(1, tiles, Screens.heroAt(1, 10, 20, List.of()), List.of(crimson), List.of(),
                List.of(), List.of(), drink(0, "crimson potion", 1), new Action.Rest(true));
        TestItem policy = new TestItem(Screens.CODEX);
        assertFalse(policy.enters(inDoor, Memory.START), "no test in the doorway");
        assertFalse(policy.enters(inDoor, after(3, 0, -1, List.of(), List.of())), "no rest in the doorway");
    }

    @Test
    @DisplayName("no rest on a locked boss floor, where nothing would end it, nor inside a region the fight Policy retreated from")
    void rest_where_it_ends() {
        TestItem policy = new TestItem(Screens.CODEX);
        Memory justTested = after(3, 0, -1, List.of(), List.of());
        Observation locked = screen(1, row(3, -1, -1),
                Screens.heroAt(1, 12, 20, List.of(new BuffView(TestItem.LOCKED, false, 0))), List.of(), List.of(),
                List.of(), List.of(), new Action.Rest(true));
        assertFalse(policy.enters(locked, justTested), "floor is locked");
        Observation open = screen(1, row(3, -1, -1), Screens.heroAt(1, 12, 20, List.of()), List.of(), List.of(),
                List.of(), List.of(), new Action.Rest(true));
        assertTrue(policy.enters(open, justTested));
        Memory retreated = justTested.avoiding(new Memory.Avoid(1, 0, 2, 2, 50));
        assertFalse(policy.enters(open, retreated), "inside the region the fight Policy left");
    }

    @Test
    @DisplayName("no door credit while an ally is in view: it could step into the doorway and hold it open")
    void no_credit_with_an_ally() {
        ActorView ally = new ActorView(0, "sheep", org.shatterfish.api.Alignment.ALLY, 1, false,
                org.shatterfish.api.Emote.NONE, List.of());
        Observation withAlly = screen(1, row(4, -1, 2), Screens.heroAt(1, 20, 40, List.of()), List.of(), List.of(ally),
                List.of(), List.of());
        assertEquals(-1, SafeTest.refuge(withAlly, 1));
        Observation alone = screen(1, row(4, -1, 2), Screens.heroAt(1, 20, 40, List.of()), List.of(), List.of(),
                List.of(), List.of());
        assertEquals(3, SafeTest.refuge(alone, 1));
    }

    @Test
    @DisplayName("the escape makes for the refuge beyond the credited door, not the nearest clear cell deeper in the room")
    void escape_to_the_refuge() {
        // Row of 7: the hero in its gas on 3; cells 1 and 5 are the nearest clear cells (2 Steps), and
        // the lower index would win; the refuge is 6.
        Observation inGas = screen(1, row(7, -1, -1), Screens.heroAt(3, 20, 20, List.of()), List.of(), List.of(),
                List.of(new BlobCell(3, List.of("ToxicGas"))), List.of());
        Memory without = Memory.START.trying(new Memory.Trial("jade potion", 1, -1), -1);
        assertEquals(new Action.Step(2), TestItem.escape(inGas, without, inGas.actions().actions(), Playbook.Identify.REFERENCE));
        Memory with = Memory.START.trying(new Memory.Trial("jade potion", 1, -1), 6);
        assertEquals(6, with.refuge());
        assertEquals(new Action.Step(4), TestItem.escape(inGas, with, inGas.actions().actions(), Playbook.Identify.REFERENCE));
    }

    @Test
    @DisplayName("the escape aims past the cloud's edge, not to the next cell the gas will reach")
    void escape_past_the_edge() {
        // Row: 0 clean, 1-4 gas (the hero on 2), 5 clean, 6 clean. The nearest clean cell, 0, borders
        // the gas and is where it spreads next; 6 is the nearest with no gas beside it.
        Observation inGas = screen(1, row(7, -1, -1), Screens.heroAt(2, 20, 20, List.of()), List.of(), List.of(),
                List.of(new BlobCell(1, List.of("ToxicGas")), new BlobCell(2, List.of("ToxicGas")),
                        new BlobCell(3, List.of("ToxicGas")), new BlobCell(4, List.of("ToxicGas"))), List.of());
        Memory justTested = Memory.START.trying(new Memory.Trial("jade potion", 1, -1));
        assertEquals(new Action.Step(3), TestItem.escape(inGas, justTested, inGas.actions().actions(), Playbook.Identify.REFERENCE));
    }

    @Test
    @DisplayName("a cloud it did not make, or made more than the escape's waits ago, is not its to leave")
    void other_clouds_are_not_its_to_leave() {
        Observation inGas = screen(1, row(5, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(), List.of(),
                List.of(new BlobCell(1, List.of("ToxicGas"))), List.of());
        TestItem policy = new TestItem(Screens.CODEX);
        assertFalse(policy.enters(inGas, Memory.START), "no test handed over: another Policy's cloud");
        Memory justTested = Memory.START.trying(new Memory.Trial("crimson potion", 1, -1));
        assertEquals(0, justTested.tested());
        assertTrue(policy.enters(inGas, justTested));
        assertFalse(policy.enters(inGas, after(Playbook.Identify.REFERENCE.escapeWaits() + 1, 0, -1, List.of(), List.of())),
                "the escape's waits are over");
        assertEquals(-1, Memory.START.trying(new Memory.Trial("crimson potion", 1, 3)).tested(),
                "a Step toward a testing cell is not a test");
    }

    @Test
    @DisplayName("burning off water: toward the nearest water; on water, nothing to escape")
    void burning_to_water() {
        List<BuffView> burning = List.of(new BuffView(TestItem.BURNING, true, 800));
        List<Tile> tiles = row(5, 4, -1);
        Observation dry = screen(1, tiles, Screens.heroAt(1, 20, 20, burning), List.of(), List.of(), List.of(),
                List.of());
        Memory justTested = Memory.START.trying(new Memory.Trial("jade potion", 1, -1));
        TestItem.Plan plan = new TestItem(Screens.CODEX).plan(dry, justTested, dry.actions().actions());
        assertEquals(new Action.Step(2), plan.choice().action());
        assertEquals("escape: burning (escape_waits)", plan.choice().why());
        Observation wet = screen(1, tiles, Screens.heroAt(4, 20, 20, burning), List.of(), List.of(), List.of(),
                List.of());
        assertFalse(TestItem.inHarm(wet));
    }

    @Test
    @DisplayName("after a test, short of full health on a calm screen: rest, for a bounded while, and not when hungry")
    void rest_after_a_test() {
        TestItem policy = new TestItem(Screens.CODEX);
        Observation hurt = screen(1, row(3, -1, -1), Screens.heroAt(1, 12, 20, List.of()), List.of(RATION), List.of(),
                List.of(), List.of(), new Action.Rest(true), new Action.Search());
        Memory justTested = after(3, 0, -1, List.of(), List.of());
        TestItem.Plan plan = policy.plan(hurt, justTested, hurt.actions().actions());
        assertEquals(new Action.Rest(true), plan.choice().action());
        assertEquals("rest: after-test (rest_waits)", plan.choice().why());
        assertTrue(policy.enters(hurt, justTested));
        assertFalse(policy.enters(hurt, Memory.START), "no test handed over: nothing owed");
        assertFalse(policy.enters(hurt, after(Playbook.Identify.REFERENCE.restWaits() + 1, 0, -1, List.of(), List.of())), "bounded");
        Observation whole = screen(1, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(), List.of(),
                List.of(), List.of(), new Action.Rest(true));
        assertFalse(policy.enters(whole, justTested), "at full health");
        Observation hungry = screen(1, row(3, -1, -1), hungry(1, 12, 20), List.of(), List.of(), List.of(), List.of(),
                new Action.Rest(true));
        assertFalse(policy.enters(hungry, justTested), "a hungry hero does not rest for it");
    }

    @Test
    @DisplayName("the trial, the balks, the clouds and the refuge survive the Belief's bytes")
    void memory_round_trip() {
        Memory memory = Memory.START.trying(new Memory.Trial("scroll of KAUNAN", 2, 5));
        memory = new Memory(memory.waits(), memory.deepest(), memory.facts(), memory.found(), memory.held(),
                memory.known(), memory.labels(), memory.pending(), memory.monsters(), memory.at(), memory.streak(),
                memory.calm(), memory.dwelt(), memory.blocked(), memory.last(), memory.holds(), memory.near(),
                memory.before(), memory.flights(), memory.avoid(), memory.underfoot(), memory.refused(), memory.pack(),
                memory.aim(), memory.drank(), memory.trial(),
                List.of(new Memory.Balk(3, 0, "jade potion", false), new Memory.Balk(3, 0, "azure potion", true)), 4, 9,
                List.of(new Memory.Cloud(3, 0, 12, 40)), 17);
        assertEquals(memory, Memory.of(memory.belief()));
        assertTrue(memory.balks(3, 0, "jade potion"));
        assertFalse(memory.balks(4, 0, "jade potion"));
        assertFalse(memory.balks(3, 0, "azure potion"), "a walk balk does not stop the test");
        assertTrue(memory.balksWalking(3, 0, "azure potion"));
    }

    @Test
    @DisplayName("a cell seen clouded is kept out of until seen clear or its waits pass; a shut door's cell never keeps one")
    void clouds_are_remembered() {
        Brain brain = brain(Screens.CODEX);
        List<Tile> tiles = row(6, -1, -1);
        tiles.set(4, Tile.OPEN_DOOR);
        Observation gassed = screen(1, tiles, Screens.heroAt(1, 20, 20, List.of()), List.of(), List.of(),
                List.of(new BlobCell(2, List.of("ToxicGas")), new BlobCell(4, List.of("ToxicGas"))), List.of());
        Memory seen = Memory.of(brain.update(gassed, null));
        assertTrue(seen.clouded(1, 0, 2, seen.waits()));
        assertTrue(seen.clouded(1, 0, 4, seen.waits()), "an open door holds gas");
        assertFalse(Explore.walkable(gassed, seen)[2], "no Policy walks onto it");
        assertTrue(Explore.walkable(gassed, seen, true, true)[2], "the way out goes through");
        Observation shut = screen(1, row(6, -1, 4), Screens.heroAt(1, 20, 20, List.of()), List.of(), List.of(),
                List.of(new BlobCell(2, List.of("ToxicGas"))), List.of());
        Memory later = Memory.of(brain.update(shut, seen.belief()));
        assertTrue(later.clouded(1, 0, 2, later.waits()), "still showing gas");
        assertFalse(later.clouded(1, 0, 4, later.waits()), "the door shut: solid, it holds none");
        assertTrue(Explore.walkable(shut, later)[4], "so the room behind it is not blocked");
        // Out of view (remembered, not seen), a cloud on a cell that is now a shut door is still dropped.
        Observation unseen = hide(shut, 4);
        Memory reopened = Memory.of(brain.update(unseen, seen.belief()));
        assertFalse(reopened.clouded(1, 0, 4, reopened.waits()), "a shut door out of view holds none either");
        Observation clear = screen(1, row(6, -1, 4), Screens.heroAt(1, 20, 20, List.of()), List.of(), List.of(),
                List.of(), List.of());
        Memory cleared = Memory.of(brain.update(clear, later.belief()));
        assertFalse(cleared.clouded(1, 0, 2, cleared.waits()), "seen clear, cleared");
        Memory remembered = after(10, -1, -1, List.of(), List.of(new Memory.Cloud(1, 0, 2, 10 + Memory.CLOUD_WAITS)));
        assertFalse(Explore.walkable(clear, remembered)[2], "unseen, kept out of");
        Memory lapsed = after(11 + Memory.CLOUD_WAITS, -1, -1, List.of(), remembered.clouds());
        assertTrue(Explore.walkable(clear, lapsed)[2], "until the cloud's waits pass");
    }

    @Test
    @DisplayName("a walk toward testing cells that goes on past the bound balks the walking only: the test on the spot is still allowed")
    void long_walk_balks() {
        Observation screen = screen(1, row(7, -1, -1), Screens.heroAt(5, 20, 20, List.of()),
                List.of(Screens.unknown(ItemKind.POTION, "jade potion", 1)), List.of(), List.of(), List.of());
        Memory walked = new Memory(4, 1, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                new Memory.Spot(1, 0, 4), 0, true, List.of(), List.of(), "Step", 0, -1, -1, List.of(), List.of(), "",
                List.of(), Memory.Pack.NONE, Memory.Aim.NONE, -1, new Memory.Trial("jade potion", 1, 5), List.of(),
                Playbook.Identify.REFERENCE.walks(), -1, List.of(), -1);
        Memory after = Beliefs.fold(walked, screen, FLAME);
        assertTrue(after.balksWalking(1, 0, "jade potion"), "one more Step than the bound");
        assertFalse(after.balks(1, 0, "jade potion"), "the test itself is not balked");
        Memory shorter = new Memory(4, 1, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                new Memory.Spot(1, 0, 4), 0, true, List.of(), List.of(), "Step", 0, -1, -1, List.of(), List.of(), "",
                List.of(), Memory.Pack.NONE, Memory.Aim.NONE, -1, new Memory.Trial("jade potion", 1, 5), List.of(), 3, -1,
                List.of(), -1);
        Memory fine = Beliefs.fold(shorter, screen, FLAME);
        assertFalse(fine.balksWalking(1, 0, "jade potion"));
        assertEquals(4, fine.walking(), "the Step carried out counts");
        // Walking balked, with water two Steps away: the drink where the hero stands, if it fits.
        ItemView jade = Screens.unknown(ItemKind.POTION, "jade potion", 1);
        Observation besideWater = screen(1, row(7, 6, -1), Screens.heroAt(5, 20, 40, List.of()), List.of(jade),
                List.of(), List.of(), List.of(), drink(0, "jade potion", 1));
        Memory balked = after(4, -1, -1, List.of(new Memory.Balk(1, 0, "jade potion", true)), List.of());
        assertEquals(drink(0, "jade potion", 1),
                new TestItem(FLAME).plan(besideWater, balked, besideWater.actions().actions()).choice().action(),
                "beside the water, nine against twenty of forty: drunk there, not walked on");
    }

    /** The screen with {@code transitions} drawn on it. */
    private static Observation withTransitions(Observation screen, org.shatterfish.api.TransitionView... transitions) {
        org.shatterfish.api.MapSection map = screen.map();
        org.shatterfish.api.MapSection drawn = new org.shatterfish.api.MapSection(map.width(), map.height(), map.tiles(),
                map.fog(), map.traps(), map.heaps(), map.blobs(), map.feeling(), List.of(transitions));
        return new Observation(screen.header(), drawn, screen.actors(), screen.hero(), screen.inventory(),
                screen.journal(), screen.log(), screen.actions(), screen.prompt());
    }

    @Test
    @DisplayName("an unknown scroll picked up on depth 1 is held, then read on arrival at depth 2, and not once the floor is explored (issue #411)")
    void scroll_waits_for_a_fresh_floor() {
        ItemView kaunan = Screens.unknown(ItemKind.SCROLL, "scroll of KAUNAN", 1);
        Observation first = screen(1, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(kaunan),
                List.of(), List.of(), List.of(), read(0, "scroll of KAUNAN", 1));
        assertFalse(new TestItem(SCROLLS).enters(first, Memory.START), "depth 1: held, though it is full health and calm");
        Observation second = screen(2, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(kaunan),
                List.of(), List.of(), List.of(), read(0, "scroll of KAUNAN", 1));
        TestItem.Plan plan = new TestItem(SCROLLS).plan(second, Memory.START, second.actions().actions());
        assertEquals(read(0, "scroll of KAUNAN", 1), plan.choice().action(), "arrival at depth 2");
        assertEquals("test: scroll of KAUNAN (inventory_odds_per_mille)", plan.choice().why());
        Memory explored = after(TestItem.ARRIVAL_WAITS + 1, -1, -1, List.of(), List.of());
        assertFalse(new TestItem(SCROLLS).enters(second, explored), "past the arrival waits the floor is no longer fresh");
        Memory still = after(TestItem.ARRIVAL_WAITS, -1, -1, List.of(), List.of());
        assertTrue(new TestItem(SCROLLS).enters(second, still), "the last wait of the arrival");
    }

    @Test
    @DisplayName("the hold never blocks the upgrade read: a scroll that is probably upgrade or identify is read at once, a known upgrade too (issue #411)")
    void hold_never_blocks_the_upgrade() {
        ItemView kaunan = Screens.unknown(ItemKind.SCROLL, "scroll of KAUNAN", 1);
        ItemRef armour = new ItemRef(0, "cloth armor", 1);
        Action onto = new Action.UseItemOn(new ItemRef(1, "scroll of KAUNAN", 1), TestItem.READ, armour);
        Observation worn = screen(1, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(ARMOUR, kaunan),
                List.of(), List.of(), List.of(), read(1, "scroll of KAUNAN", 1), onto);
        Memory explored = after(500, -1, -1, List.of(), List.of());
        TestItem.Plan plan = new TestItem(Screens.CODEX).plan(worn, explored, worn.actions().actions());
        assertEquals(onto, plan.choice().action(), "upgrade or identify throughout: read on depth 1 on an explored floor");
        ItemView upgrade = new ItemView(ItemKind.SCROLL, TestItem.UPGRADE, 1, true, 0, true, false, "",
                org.shatterfish.api.EquipSlot.NONE, List.of(TestItem.READ), "");
        Action up = new Action.UseItemOn(new ItemRef(1, TestItem.UPGRADE, 1), TestItem.READ, armour);
        Observation known = screen(1, row(3, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(ARMOUR, upgrade),
                List.of(), List.of(), List.of(), read(1, TestItem.UPGRADE, 1), up);
        assertEquals(up, new TestItem(SCROLLS).plan(known, explored, known.actions().actions()).choice().action(),
                "a known scroll of upgrade is read wherever the hero stands");
    }

    @Test
    @DisplayName("a known scroll of magic mapping is read on arrival, unless the way down is already in view, or the floor below is a boss floor (issue #411)")
    void known_mapping_on_arrival() {
        ItemView mapping = new ItemView(ItemKind.SCROLL, TestItem.MAPPING, 1, true, 0, true, false, "",
                org.shatterfish.api.EquipSlot.NONE, List.of(TestItem.READ), "");
        Action reads = read(0, TestItem.MAPPING, 1);
        Observation arrived = screen(2, row(5, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(mapping),
                List.of(), List.of(), List.of(), reads);
        TestItem.Plan plan = new TestItem(SCROLLS).plan(arrived, Memory.START, arrived.actions().actions());
        assertEquals(reads, plan.choice().action());
        assertEquals("test: scroll of magic mapping (arrival)", plan.choice().why());
        Observation first = screen(1, row(5, -1, -1), Screens.heroAt(1, 20, 20, List.of()), List.of(mapping),
                List.of(), List.of(), List.of(), reads);
        assertFalse(new TestItem(SCROLLS).enters(first, Memory.START), "depth 1 is not worth a map");
        assertFalse(new TestItem(SCROLLS).enters(arrived, after(TestItem.ARRIVAL_WAITS + 1, -1, -1, List.of(), List.of())),
                "an explored floor");
        org.shatterfish.api.TransitionView exit = new org.shatterfish.api.TransitionView(4,
                org.shatterfish.api.TransitionKind.REGULAR_EXIT);
        assertFalse(new TestItem(SCROLLS).enters(withTransitions(arrived, exit), Memory.START), "the exit is in view");
        Observation before = withTransitions(screen(4, row(5, -1, -1), Screens.heroAt(1, 20, 20, List.of()),
                List.of(mapping), List.of(), List.of(), List.of(), reads), exit);
        assertTrue(new TestItem(SCROLLS).enters(before, Memory.START), "the floor before a boss: mapped though the exit shows");
    }

    @Test
    @DisplayName("an unknown potion is still drunk at low health when healing is likely enough: no hold waits for an identify (issue #411)")
    void low_health_still_drinks() {
        ItemView crimson = Screens.unknown(ItemKind.POTION, "crimson potion", 1);
        ItemView kaunan = Screens.unknown(ItemKind.SCROLL, "scroll of KAUNAN", 1);
        for (int hp : new int[]{10, 6}) {
            Observation low = screen(2, row(3, -1, -1), Screens.heroAt(1, hp, 20, List.of()), List.of(kaunan, crimson),
                    List.of(), List.of(), List.of(), drink(1, "crimson potion", 1));
            TestItem.Plan plan = new TestItem(Screens.CODEX).plan(low, after(500, -1, -1, List.of(), List.of()),
                    low.actions().actions());
            assertNotNull(plan, hp + " of 20: the Policy acts");
            assertEquals(drink(1, "crimson potion", 1), plan.choice().action(), hp + " of 20");
        }
    }
}
