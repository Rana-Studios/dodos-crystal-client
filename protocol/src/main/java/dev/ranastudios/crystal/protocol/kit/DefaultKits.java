package dev.ranastudios.crystal.protocol.kit;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static dev.ranastudios.crystal.protocol.kit.KitItem.enchant;
import static dev.ranastudios.crystal.protocol.kit.KitItem.of;
import static dev.ranastudios.crystal.protocol.kit.KitItem.potion;

/**
 * CC's default kits (DESIGN §Kits, D-06), built in code so Reset and Restore
 * defaults always give the same kit. Every kit fills 36 slots + offhand
 * (Custom kits are empty); slots the tables don't name are totems.
 * The Delve default is the live server's starting kit (D-25).
 */
public final class DefaultKits {
    private static final Map<String, Supplier<Kit>> KITS = new LinkedHashMap<>();

    static {
        KITS.put("tt", DefaultKits::tierTest);
        KITS.put("ht3", DefaultKits::ht3);
        KITS.put("excrystal", DefaultKits::exCrystal);
        KITS.put("meta", DefaultKits::metaTier);
        KITS.put("smp", DefaultKits::smp);
        KITS.put("custom", () -> base("custom", "Custom", Kit.VANILLA));
        KITS.put("delve", DefaultKits::delve);
        KITS.put("delve_custom", () -> base("delve_custom", "Custom", Kit.DELVE));
    }

    private DefaultKits() {}

    /** Default kit ids, in the order the Kits screen shows them. */
    public static List<String> ids() {
        return List.copyOf(KITS.keySet());
    }

    public static boolean isDefault(String id) {
        return KITS.containsKey(id);
    }

    /** A fresh copy of a default kit; null for an unknown id. */
    public static Kit get(String id) {
        Supplier<Kit> s = KITS.get(id);
        return s == null ? null : s.get();
    }

    // ------------------------------------------------------------------ items

    static JsonObject stack(String id) {
        return of(id, 64);
    }

    static JsonObject pearls() {
        return of("ender_pearl", 16);
    }

    static JsonObject totem() {
        return of("totem_of_undying");
    }

    static JsonObject armor(String material, int slot) {
        return switch (slot) {
            case Kit.HELMET -> enchant(of(material + "_helmet"), "protection", 4, "unbreaking", 3, "mending", 1);
            case Kit.CHESTPLATE -> enchant(of(material + "_chestplate"), "protection", 4, "unbreaking", 3, "mending", 1);
            case Kit.LEGGINGS -> enchant(of(material + "_leggings"), "blast_protection", 4, "unbreaking", 3, "mending", 1);
            default -> enchant(of(material + "_boots"), "blast_protection", 4, "feather_falling", 4, "unbreaking", 3, "mending", 1);
        };
    }

    static JsonObject sword(String material) {
        return enchant(of(material + "_sword"), "sharpness", 5, "unbreaking", 3, "knockback", 1);
    }

    static JsonObject axe() {
        return enchant(of("netherite_axe"), "sharpness", 5, "unbreaking", 3, "efficiency", 5);
    }

    static JsonObject pickaxe() {
        return enchant(of("netherite_pickaxe"), "efficiency", 5, "unbreaking", 3, "mending", 1);
    }

    static JsonObject mace() {
        return enchant(of("mace"), "density", 5, "wind_burst", 1, "unbreaking", 3);
    }

    static JsonObject crossbow() {
        return enchant(of("crossbow"), "quick_charge", 3, "unbreaking", 3, "multishot", 1);
    }

    static JsonObject shield() {
        return enchant(of("shield"), "unbreaking", 3);
    }

    static JsonObject elytra() {
        return enchant(of("elytra"), "mending", 1);
    }

    static JsonObject strength() {
        return potion(of("splash_potion"), "long_strength");
    }

    static JsonObject speed() {
        return potion(of("splash_potion"), "long_swiftness");
    }

    static List<JsonObject> times(int n, Supplier<JsonObject> item) {
        List<JsonObject> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(item.get());
        }
        return out;
    }

    // ------------------------------------------------------------------ kits

    private static Kit base(String id, String name, String ruleset) {
        Kit k = new Kit(name, ruleset);
        k.base = id;
        return k;
    }

    /** Hotbar, then the inventory list from slot 9, totems in every slot left, armour, totem in the offhand. */
    private static Kit fill(String id, String name, String armor, List<JsonObject> hotbar, List<List<JsonObject>> inventory) {
        Kit k = base(id, name, Kit.VANILLA);
        for (int i = 0; i < hotbar.size(); i++) {
            k.put(i, hotbar.get(i));
        }
        int slot = 9;
        for (List<JsonObject> group : inventory) {
            for (JsonObject item : group) {
                k.put(slot++, item);
            }
        }
        for (int s = 0; s < 36; s++) {
            if (!k.items.containsKey(s)) {
                k.put(s, totem());
            }
        }
        for (int s = Kit.BOOTS; s <= Kit.HELMET; s++) {
            k.put(s, armor(armor, s));
        }
        k.put(Kit.OFFHAND, totem());
        return k;
    }

    private static Kit tierTest() {
        return fill("tt", "Tier Test", "netherite",
            List.of(sword("netherite"), pearls(), stack("obsidian"), stack("end_crystal"), stack("golden_apple"),
                stack("respawn_anchor"), stack("glowstone"), axe(), totem()),
            List.of(List.of(mace(), elytra(), shield(), stack("cobblestone"), of("firework_rocket", 24), pickaxe()),
                times(2, DefaultKits::pearls), times(2, () -> stack("end_crystal")),
                times(3, () -> stack("experience_bottle")), List.of(stack("arrow"), crossbow())));
    }

    private static Kit ht3() {
        return fill("ht3", "HT3+", "netherite",
            List.of(sword("netherite"), pearls(), stack("obsidian"), stack("end_crystal"), stack("golden_apple"),
                stack("respawn_anchor"), stack("glowstone"), crossbow(), totem()),
            List.of(times(6, DefaultKits::pearls), times(2, DefaultKits::strength), times(2, DefaultKits::speed),
                times(5, () -> stack("experience_bottle")), times(2, () -> stack("end_crystal")),
                List.of(stack("golden_apple")), times(2, () -> stack("glowstone")), List.of(stack("arrow"))));
    }

    private static Kit exCrystal() {
        return fill("excrystal", "EXCrystal", "diamond",
            List.of(sword("diamond"), pearls(), stack("obsidian"), stack("end_crystal"), stack("golden_apple"),
                elytra(), stack("firework_rocket"), crossbow(), totem()),
            List.of(times(2, () -> stack("wind_charge")), List.of(stack("cobweb")), times(6, DefaultKits::strength),
                times(4, DefaultKits::pearls), times(2, () -> stack("end_crystal")), List.of(stack("obsidian"), stack("golden_apple")),
                times(2, () -> stack("firework_rocket")), List.of(stack("arrow"), shield())));
    }

    private static Kit metaTier() {
        return fill("meta", "Meta Tier", "netherite",
            List.of(sword("netherite"), pearls(), stack("obsidian"), stack("end_crystal"), stack("golden_apple"),
                stack("respawn_anchor"), stack("glowstone"), axe(), totem()),
            List.of(times(3, DefaultKits::pearls), times(2, () -> stack("end_crystal")),
                List.of(stack("respawn_anchor"), stack("glowstone")), times(2, () -> stack("experience_bottle"))));
    }

    private static Kit smp() {
        return fill("smp", "SMP", "diamond",
            List.of(sword("diamond"), pearls(), stack("obsidian"), stack("end_crystal"), of("golden_apple", 32),
                of("respawn_anchor", 32), stack("glowstone"), totem(), totem()),
            List.of(times(6, DefaultKits::pearls), times(4, () -> stack("obsidian")),
                times(2, () -> stack("experience_bottle"))));
    }

    /** Live's KitManager.defaultKit(): full Voidite (netherite) and the crystal set, no enchantments. */
    private static Kit delve() {
        Kit k = base("delve", "Delve", Kit.DELVE);
        k.put(0, of("netherite_sword"));
        k.put(1, of("end_crystal", 64));
        k.put(2, of("obsidian", 64));
        k.put(3, of("respawn_anchor", DelveKitItems.SMALL_STACK));
        k.put(4, of("glowstone", 64));
        k.put(5, of("totem_of_undying", DelveKitItems.SMALL_STACK));
        k.put(6, of("golden_apple", 64));
        k.put(7, of("netherite_pickaxe"));
        k.put(8, of("totem_of_undying", DelveKitItems.SMALL_STACK));
        k.put(Kit.BOOTS, of("netherite_boots"));
        k.put(Kit.LEGGINGS, of("netherite_leggings"));
        k.put(Kit.CHESTPLATE, of("netherite_chestplate"));
        k.put(Kit.HELMET, of("netherite_helmet"));
        k.put(Kit.OFFHAND, of("totem_of_undying", DelveKitItems.SMALL_STACK));
        return k;
    }
}
