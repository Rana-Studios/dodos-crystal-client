package dev.ranastudios.crystal.rules;

import java.util.List;

/** The Delve formulas, free of Minecraft types so they can be unit-tested. */
public final class DelveMath {
    private DelveMath() {}

    /** Blast falloff: 1 up to {@code full} blocks, linear to 0 at {@code range}. */
    public static double falloff(double distance, double full, double range) {
        if (distance >= range) {
            return 0.0;
        }
        return distance <= full ? 1.0 : 1.0 - (distance - full) / (range - full);
    }

    /**
     * Armour reduction from the four worn items' ids ("netherite_chestplate"...):
     * each piece gives its set's share times its slot's split, capped.
     */
    public static double reduction(DelveRules.Armour a, List<String> worn) {
        double total = 0.0;
        for (String id : worn) {
            if (id == null) {
                continue;
            }
            int cut = id.indexOf('_');
            if (cut < 0) {
                continue;
            }
            Double set = a.sets.get(id.substring(0, cut));
            Double split = a.split.get(id.substring(cut + 1));
            if (set != null && split != null) {
                total += set * split;
            }
        }
        return Math.min(a.cap, total);
    }

    /** Melee: sword damage (or the flat other-item value) times charge; nothing below the minimum charge. */
    public static double melee(DelveRules.Melee m, String heldItem, double charge) {
        if (charge < m.minCharge) {
            return 0.0;
        }
        double[] sword = m.swords.get(heldItem);
        return (sword == null ? m.otherItemDamage : sword[0]) * charge;
    }

    /** Minecraft's attack speed is base + the sword's own -2.4; this base gives the Delve cooldown. */
    public static double attackSpeedBase(DelveRules.Melee m, String heldItem) {
        double[] sword = m.swords.get(heldItem);
        return sword == null ? 4.0 : 1.0 / sword[1] + 2.4;
    }
}
