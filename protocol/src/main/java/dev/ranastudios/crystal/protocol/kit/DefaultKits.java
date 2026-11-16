package dev.ranastudios.crystal.protocol.kit;

import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static dev.ranastudios.crystal.protocol.kit.KitItem.enchant;
import static dev.ranastudios.crystal.protocol.kit.KitItem.of;
import static dev.ranastudios.crystal.protocol.kit.KitItem.potion;

/**
 * CC's default kits (DESIGN §Kits, D-06, layouts D-32), built in code so
 * Reset and Restore defaults always give the same kit. Every kit fills 36
 * slots + offhand (Custom kits are empty).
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

    // ------------------------------------------------------------------ kits

    private static Kit base(String id, String name, String ruleset) {
        Kit k = new Kit(name, ruleset);
        k.base = id;
        return k;
    }

    /**
     * The layout rule every default follows (Edo's kits, D-32): the hotbar,
     * then the three inventory rows top to bottom (slots 9-17, 18-26, 27-35);
     * pearls in the left columns, totems in a block in the middle, potions and
     * XP on the right, refills in the bottom row under their hotbar column
     * where they fit. Armour and a totem in the offhand.
     */
    private static Kit layout(String id, String name, String armor, List<JsonObject> hotbar,
                              List<JsonObject> row1, List<JsonObject> row2, List<JsonObject> row3) {
        Kit k = base(id, name, Kit.VANILLA);
        List<List<JsonObject>> rows = List.of(hotbar, row1, row2, row3);
        int[] firstSlot = {0, 9, 18, 27};
        for (int r = 0; r < rows.size(); r++) {
            if (rows.get(r).size() != 9) {
                throw new IllegalStateException(id + " row " + r + " has " + rows.get(r).size() + " items");
            }
            for (int c = 0; c < 9; c++) {
                k.put(firstSlot[r] + c, rows.get(r).get(c));
            }
        }
        for (int s = Kit.BOOTS; s <= Kit.HELMET; s++) {
            k.put(s, armor(armor, s));
        }
        k.put(Kit.OFFHAND, totem());
        return k;
    }

    private static List<JsonObject> row(JsonObject... items) {
        return List.of(items);
    }

    private static JsonObject t() {
        return totem();
    }

    private static Kit tierTest() {
        return layout("tt", "Tier Test", "netherite",
            row(sword("netherite"), pearls(), stack("obsidian"), stack("end_crystal"), stack("golden_apple"),
                stack("respawn_anchor"), stack("glowstone"), axe(), totem()),
            row(stack("cobblestone"), of("firework_rocket", 24), t(), t(), t(), t(), t(), t(), shield()),
            row(mace(), elytra(), t(), t(), t(), t(), t(), t(), pickaxe()),
            row(pearls(), pearls(), stack("end_crystal"), stack("end_crystal"), stack("experience_bottle"),
                stack("experience_bottle"), stack("experience_bottle"), crossbow(), stack("arrow")));
    }

    private static Kit ht3() {
        return layout("ht3", "HT3+", "netherite",
            row(sword("netherite"), pearls(), stack("obsidian"), stack("end_crystal"), stack("golden_apple"),
                stack("respawn_anchor"), stack("glowstone"), crossbow(), totem()),
            row(pearls(), pearls(), strength(), t(), t(), t(), speed(), stack("experience_bottle"), stack("experience_bottle")),
            row(pearls(), pearls(), speed(), t(), t(), t(), strength(), stack("experience_bottle"), stack("experience_bottle")),
            row(pearls(), pearls(), stack("end_crystal"), stack("end_crystal"), stack("golden_apple"), stack("glowstone"),
                stack("glowstone"), stack("arrow"), stack("experience_bottle")));
    }

    private static Kit exCrystal() {
        return layout("excrystal", "EXCrystal", "diamond",
            row(sword("diamond"), pearls(), stack("obsidian"), stack("end_crystal"), stack("golden_apple"),
                elytra(), stack("firework_rocket"), crossbow(), totem()),
            row(stack("wind_charge"), stack("wind_charge"), stack("cobweb"), t(), t(), t(), strength(), strength(), strength()),
            row(pearls(), pearls(), stack("end_crystal"), t(), t(), t(), strength(), strength(), strength()),
            row(pearls(), pearls(), stack("obsidian"), stack("end_crystal"), stack("golden_apple"), stack("firework_rocket"),
                stack("firework_rocket"), stack("arrow"), shield()));
    }

    private static Kit metaTier() {
        return layout("meta", "Meta Tier", "netherite",
            row(sword("netherite"), pearls(), stack("obsidian"), stack("end_crystal"), stack("golden_apple"),
                stack("respawn_anchor"), stack("glowstone"), axe(), totem()),
            row(t(), t(), t(), t(), t(), t(), t(), t(), t()),
            row(t(), t(), t(), t(), t(), t(), t(), t(), t()),
            row(pearls(), pearls(), stack("end_crystal"), stack("end_crystal"), pearls(), stack("respawn_anchor"),
                stack("glowstone"), stack("experience_bottle"), stack("experience_bottle")));
    }

    private static Kit smp() {
        return layout("smp", "SMP", "diamond",
            row(sword("diamond"), pearls(), stack("obsidian"), stack("end_crystal"), of("golden_apple", 32),
                of("respawn_anchor", 32), stack("glowstone"), totem(), totem()),
            row(pearls(), pearls(), t(), t(), t(), t(), t(), stack("obsidian"), stack("obsidian")),
            row(pearls(), pearls(), t(), t(), t(), t(), t(), stack("obsidian"), stack("obsidian")),
            row(pearls(), pearls(), t(), t(), t(), t(), t(), stack("experience_bottle"), stack("experience_bottle")));
    }

    /**
     * Fingerprints of the defaults as CC wrote them before D-32 (first 8
     * bytes of SHA-256 over the items JSON). A default kit on disk that still
     * matches was never edited and is replaced by the new layout.
     */
    public static final java.util.Map<String, String> OLD_LAYOUTS = java.util.Map.of(
        "tt", "2e49e71095ce55c7", "ht3", "8c620410cd9c470f", "excrystal", "df5008744257110d",
        "meta", "d99a724e0dc2f137", "smp", "8fabc5120858d514");

    public static String fingerprint(Kit kit) {
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256")
                .digest(kit.toJson().get("items").toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", h[i]));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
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
