package org.shatterfish.brain;

import org.shatterfish.api.Action;
import org.shatterfish.api.ActorView;
import org.shatterfish.api.Codex;
import org.shatterfish.api.Emote;
import org.shatterfish.api.EquipSlot;
import org.shatterfish.api.HeroSection;
import org.shatterfish.api.Heuristic;
import org.shatterfish.api.ItemKind;
import org.shatterfish.api.ItemRef;
import org.shatterfish.api.ItemView;
import org.shatterfish.api.Observation;
import org.shatterfish.api.Playbook;
import org.shatterfish.api.PromptKind;
import org.shatterfish.api.RunLog;

import java.util.List;
import java.util.Set;

/**
 * Zap the Mage's staff at an enemy in view (story 7.6, FR-35). The Mage starts with a staff holding a
 * wand of magic missile ({@code HeroClass.java:190-196}), and no other Policy ever uses it: until this
 * one the staff was only ever swung as a club.
 *
 * <p><b>Why it pays.</b> A zap is a bolt that hits the first character on its line for 2 to 8 at level 0
 * ({@code WandOfMagicMissile.java:47-53}), against the staff's own swing of 1 to 6 ({@code
 * MeleeWeapon.java:250-259}, {@code MagesStaff.java:89-93}); it takes one turn ({@code Wand.java:80}),
 * costs one charge ({@code Wand.java:437-439}, {@code :489}), a zap without one fizzles ({@code Wand.java:158-162}), and a wand of magic missile starts with three, full ({@code WandOfMagicMissile.java:91-93}), and
 * gains them back as the hero plays ({@code Wand.java:801-875}). An enemy walking up to the hero takes a
 * bolt for each cell of the way.
 *
 * <p><b>What it takes.</b> The class's {@code kit.zap_reach} in the Playbook is above zero; no Prompt is
 * open; the nearest hostile in view that is awake and mobile is at most that far away; no Goo is among
 * the enemies (the fight Policy dodges its pump); the line to it is clear of walls and of other
 * characters; and the worn staff names a wand of magic missile and shows a charge on its status
 * ({@code MagesStaff.java:332-335}, {@code Wand.java:337-344}: {@code cur/max}). It is a Choice of one:
 * {@code UseItemAt(staff, ZAP, enemy cell)}, which {@link org.shatterfish.api.ValidActions} offers for
 * every character in view. A staff holding another wand is left to the swing: the damage this Policy
 * stands on is magic missile's.
 *
 * <p><b>A held wand (issue #219, step 7).</b> Of 40 Warriors on main, 14 died with a wand or a bomb
 * unused, 12 of them with a wand. Any class zaps a wand it carries, whatever the Playbook's reach, when
 * the fight is going badly: the hero is under half its health or {@link Fight#favourable} says no. The
 * wand is one of {@link #HARMLESS_TO_HERO}, those whose zap at an enemy does the hero no harm
 * (Wand classes under {@code items/wands/}; the others burn, arc back or do the enemy no damage). A wand
 * not identified shows no charge and always offers ZAP ({@code Wand.java:108-109}, {@code :338-343}); a
 * zap with none left fizzles without passing a turn ({@code Wand.java:158-162}) and the wand then stops
 * being offered, so an unknown wand is simply tried. Reach is {@link #WAND_REACH} and the line must be clear.
 */
final class Zap implements Policy {

    /** The Policy's name, as the Decision records it and {@link Brain#policyNames()} lists it. */
    static final String NAME = "zap";

    /** The item action that zaps (MagesStaff.java:67). */
    static final String ZAP = "ZAP";

    /** The farthest an enemy is zapped at with a held wand: about as far as a bolt is worth a charge. */
    @Heuristic(Heuristic.UNLINKED)
    static final int WAND_REACH = 5;

    /**
     * The wands that hurt or hinder an enemy and cost the hero nothing: magic missile, disintegration,
     * frost, prismatic light, corruption (WandOfMagicMissile.java:56-62, WandOfDisintegration.java:73-123,
     * WandOfFrost.java:81-104, WandOfPrismaticLight.java:87-105, WandOfCorruption.java:127-185). Not
     * lightning (arcs to a hero beside the target, WandOfLightning.java:92-93), fireblast (burns the
     * ground, WandOfFireblast.java:103-141), corrosion (gas at the target, WandOfCorrosion.java:58-74),
     * regrowth, warding, transfusion, living earth or blast wave, which do the enemy no damage or move the hero.
     */
    static final Set<String> HARMLESS_TO_HERO = Set.of("wand of magic missile", "wand of disintegration",
            "wand of frost", "wand of prismatic light", "wand of corruption");

    private final Codex.Knowledge knowledge;
    private final Playbook playbook;

    Zap(Codex.Knowledge knowledge, Playbook playbook) {
        this.knowledge = knowledge;
        this.playbook = playbook;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String goal() {
        return "zap: staff";
    }

    @Override
    public boolean enters(Observation observation, Memory memory) {
        return observation.header().prompt() == PromptKind.NONE
                && !Fight.enemies(observation, knowledge).isEmpty()
                && ((playbook.kit(observation.header().heroClass()).zapReach() > 0 && staff(observation) >= 0)
                || wand(observation) >= 0);
    }

    @Override
    public RunLog.Choice choose(Observation observation, Memory memory, List<Action> offered, Stream stream) {
        int reach = playbook.kit(observation.header().heroClass()).zapReach();
        List<ActorView> enemies = Fight.enemies(observation, knowledge);
        int index = staff(observation);
        if (reach <= 0 || index < 0) {
            index = wand(observation);
            reach = WAND_REACH;
            HeroSection hero = observation.hero();
            if (index < 0 || (2 * hero.hp() >= hero.ht() && Fight.favourable(observation, knowledge, enemies))) {
                return null;
            }
        }
        if (enemies.isEmpty() || enemies.stream().anyMatch(enemy -> Goo.NAME.equals(enemy.name()))) {
            return null;
        }
        int hero = observation.hero().cell();
        ActorView target = null;
        int best = Integer.MAX_VALUE;
        for (ActorView enemy : enemies) {
            if (enemy.emote() == Emote.SLEEP || Bestiary.immobile(knowledge, observation.header().depth(),
                    observation.header().branch(), enemy.name())) {
                continue;
            }
            int distance = Fight.chebyshev(observation.map(), hero, enemy.cell());
            if (distance < best || (distance == best && enemy.cell() < target.cell())) {
                best = distance;
                target = enemy;
            }
        }
        if (target == null || best > reach || !Ranged.clear(observation, hero, target.cell())) {
            return null;
        }
        if (zappedWithoutEffect(memory)) {
            return null;
        }
        ItemView staff = observation.inventory().items().get(index);
        Action zap = new Action.UseItemAt(new ItemRef(index, staff.name(), staff.quantity()), ZAP, target.cell());
        return offered.contains(zap) ? new RunLog.Choice(zap, Policies.CERTAIN, "zap: " + staff.name()) : null;
    }

    /** The index in the pack of the first held wand of {@link #HARMLESS_TO_HERO} that offers ZAP and shows no empty counter, or -1. */
    static int wand(Observation observation) {
        List<ItemView> items = observation.inventory().items();
        for (int index = 0; index < items.size(); index++) {
            ItemView item = items.get(index);
            if (item.kind() == ItemKind.WAND && HARMLESS_TO_HERO.contains(item.name()) && item.actions().contains(ZAP)
                    && (item.status().isEmpty() || charged(item.status()))) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Whether the last wait was a zap and the nearest enemy stands as far off as it did then. A bolt the
     * game refuses (its line blocked at the hero's own side, {@code Wand.java:682-709}) passes no turn and
     * leaves the screen as it was, so the same zap again is a Run that never moves on; the wait is left
     * to the other Policies, and the next zap is tried after them. A bolt that lands leaves the enemy
     * nearer, or dead, so this costs a working zap one wait only against an enemy that stands still.
     */
    private static boolean zappedWithoutEffect(Memory memory) {
        return "UseItemAt".equals(memory.last()) && memory.near() >= 0 && memory.near() == memory.before();
    }

    /** The index in the pack of the worn staff of magic missile that shows a charge, or -1. */
    static int staff(Observation observation) {
        List<ItemView> items = observation.inventory().items();
        for (int index = 0; index < items.size(); index++) {
            ItemView item = items.get(index);
            if (item.slot() == EquipSlot.WEAPON && item.name().contains("staff of magic missile")
                    && item.actions().contains(ZAP) && charged(item.status())) {
                return index;
            }
        }
        return -1;
    }

    /** Whether a staff's status text, {@code cur/max} (Wand.java:340), shows at least one charge; {@code ?/max} shows none. */
    static boolean charged(String status) {
        int slash = status.indexOf('/');
        if (slash <= 0 || slash == status.length() - 1) {
            return false;
        }
        for (int i = 0; i < status.length(); i++) {
            if (i != slash && !Character.isDigit(status.charAt(i))) {
                return false;
            }
        }
        return Integer.parseInt(status.substring(0, slash)) > 0;
    }
}
