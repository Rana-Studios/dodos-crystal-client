package dev.ranastudios.crystal.protocol.kit;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The kit rule sets a server can allow, and the checks behind them. A server
 * (CrystalCore) never trusts a kit: it must pass at least one rule set the
 * server allows, and one bad item refuses the whole kit. CC's Delve tab uses
 * the same Delve check, so a Delve kit that saves in CC loads on live.
 *
 * <p>Every check returns null when the kit passes, or a short reason in plain
 * English when it doesn't.
 */
public final class KitRules {
    public enum RuleSet {
        /** Any vanilla-legal kit. */
        ANY("any", "Any legal kit"),
        TT("tt", "Tier Test"),
        HT3("ht3", "HT3+"),
        EXCRYSTAL("excrystal", "EXCrystal"),
        META("meta", "Meta Tier"),
        SMP("smp", "SMP"),
        /** The live Delve server's kit rules. */
        DELVE("delve", "Delve");

        public final String id;
        public final String label;

        RuleSet(String id, String label) {
            this.id = id;
            this.label = label;
        }

        public static Optional<RuleSet> byId(String id) {
            for (RuleSet r : values()) {
                if (r.id.equals(id.toLowerCase(Locale.ROOT).strip())) {
                    return Optional.of(r);
                }
            }
            return Optional.empty();
        }
    }

    static final String TOTEM = "minecraft:totem_of_undying";
    static final String ANCHOR = "minecraft:respawn_anchor";
    static final String ROCKET = "minecraft:firework_rocket";
    static final String GAPPLE = "minecraft:golden_apple";

    /** Item data a server kit may carry; anything else (names, lore, attributes, custom data…) refuses the kit. */
    static final Set<String> ALLOWED_COMPONENTS = Set.of(KitItem.ENCHANTMENTS, KitItem.POTION_CONTENTS, KitItem.DAMAGE);
    static final Set<String> POTION_ITEMS = Set.of(
        "minecraft:potion", "minecraft:splash_potion", "minecraft:lingering_potion", "minecraft:tipped_arrow");
    static final Set<String> SMP_ITEMS = Set.of(TOTEM, "minecraft:ender_pearl", "minecraft:end_crystal", "minecraft:obsidian",
        "minecraft:glowstone", "minecraft:experience_bottle", "minecraft:diamond_sword", GAPPLE, ANCHOR,
        "minecraft:diamond_helmet", "minecraft:diamond_chestplate", "minecraft:diamond_leggings", "minecraft:diamond_boots");

    private KitRules() {}

    /** Null when the kit passes at least one of {@code allowed}; otherwise why not. */
    public static String checkAny(Kit kit, List<RuleSet> allowed, ItemFacts facts) {
        if (allowed.isEmpty()) {
            return "this server allows no kits";
        }
        List<String> reasons = new ArrayList<>();
        for (RuleSet r : allowed) {
            String why = check(kit, r, facts);
            if (why == null) {
                return null;
            }
            reasons.add(r.label + ": " + why);
        }
        return allowed.size() == 1 ? reasons.getFirst() : String.join("; ", reasons);
    }

    /** The first of {@code allowed} the kit passes, in the order given. */
    public static Optional<RuleSet> firstPassing(Kit kit, List<RuleSet> allowed, ItemFacts facts) {
        for (RuleSet r : allowed) {
            if (check(kit, r, facts) == null) {
                return Optional.of(r);
            }
        }
        return Optional.empty();
    }

    public static String check(Kit kit, RuleSet rules, ItemFacts facts) {
        if (rules == RuleSet.DELVE) {
            return delve(kit, facts);
        }
        String why = legal(kit, facts);
        if (why != null) {
            return why;
        }
        return switch (rules) {
            case ANY, META, DELVE -> null;
            case TT -> first(atMost(kit, TOTEM, 14, "totems"), atMost(kit, ROCKET, 24, "rockets"),
                atMost(kit, ANCHOR, 64, "anchors"));
            case HT3 -> atMost(kit, TOTEM, 8, "totems");
            case EXCRYSTAL -> first(atMost(kit, TOTEM, 8, "totems"), atMost(kit, ANCHOR, 0, "anchors"));
            case SMP -> first(only(kit, SMP_ITEMS), atMost(kit, GAPPLE, 32, "golden apples"), atMost(kit, ANCHOR, 32, "anchors"));
        };
    }

    /** Vanilla-legal: real items, legal stacks, enchantments and potions vanilla allows, no other item data. */
    public static String legal(Kit kit, ItemFacts facts) {
        for (Map.Entry<Integer, JsonObject> e : kit.items.entrySet()) {
            String why = legalItem(e.getValue(), facts, facts.maxStack(String.valueOf(KitItem.id(e.getValue()))));
            if (why != null) {
                return why;
            }
        }
        return null;
    }

    private static String legalItem(JsonObject item, ItemFacts facts, int maxStack) {
        String id = KitItem.id(item);
        if (id == null || !facts.exists(id)) {
            return "unknown item " + id;
        }
        String name = pretty(id);
        int count = KitItem.count(item);
        if (count < 1 || count > maxStack) {
            return name + ": stack of " + count + " (max " + maxStack + ")";
        }
        for (String c : KitItem.componentMap(item).keySet()) {
            if (!ALLOWED_COMPONENTS.contains(c)) {
                return name + " carries extra item data (" + c + ")";
            }
        }
        Map<String, Integer> enchants = KitItem.enchantments(item);
        if (enchants == null) {
            return name + ": malformed enchantments";
        }
        List<String> seen = new ArrayList<>();
        for (Map.Entry<String, Integer> en : enchants.entrySet()) {
            String ench = en.getKey();
            if (!facts.enchantmentExists(ench)) {
                return name + ": unknown enchantment " + ench;
            }
            if (en.getValue() < 1 || en.getValue() > facts.maxLevel(ench)) {
                return name + ": " + pretty(ench) + " " + en.getValue() + " (max " + facts.maxLevel(ench) + ")";
            }
            if (!facts.canEnchant(ench, id)) {
                return name + " can't have " + pretty(ench);
            }
            for (String other : seen) {
                if (!facts.compatible(ench, other)) {
                    return name + ": " + pretty(ench) + " and " + pretty(other) + " don't go together";
                }
            }
            seen.add(ench);
        }
        String potion = KitItem.potion(item);
        if (potion == null) {
            return name + ": custom potion contents";
        }
        if (!potion.isEmpty() && (!POTION_ITEMS.contains(id) || !facts.potionExists(potion))) {
            return name + ": not a vanilla potion (" + potion + ")";
        }
        int damage = KitItem.damage(item);
        if (damage < 0 || (damage > 0 && damage >= facts.maxDamage(id))) {
            return name + ": impossible damage " + damage;
        }
        return null;
    }

    /** The live Delve server's kit rules: Delve items only, totems and anchors to 16, no enchantments, potions or item data. */
    public static String delve(Kit kit, ItemFacts facts) {
        for (JsonObject item : kit.items.values()) {
            String id = KitItem.id(item);
            if (id == null || !facts.exists(id)) {
                return "unknown item " + id;
            }
            if (!DelveKitItems.allowed(id, facts)) {
                return pretty(id) + " doesn't exist in Delve";
            }
            int count = KitItem.count(item);
            int max = DelveKitItems.maxStack(id, facts);
            if (count < 1 || count > max) {
                return pretty(id) + ": stack of " + count + " (max " + max + ")";
            }
            Map<String, JsonElement> comps = KitItem.componentMap(item);
            if (comps.containsKey(KitItem.ENCHANTMENTS)) {
                Map<String, Integer> en = KitItem.enchantments(item);
                if (en == null || !en.isEmpty()) {
                    return pretty(id) + " is enchanted (Delve has no enchantments)";
                }
            }
            for (String c : comps.keySet()) {
                if (!c.equals(KitItem.DAMAGE) && !c.equals(KitItem.ENCHANTMENTS)) {
                    return pretty(id) + " carries extra item data (" + c + ")";
                }
            }
            int damage = KitItem.damage(item);
            if (damage < 0 || (damage > 0 && damage >= facts.maxDamage(id))) {
                return pretty(id) + ": impossible damage " + damage;
            }
        }
        return null;
    }

    private static String atMost(Kit kit, String id, int max, String what) {
        int n = kit.total(id);
        return n > max ? (max == 0 ? "no " + what + " allowed" : "too many " + what + " (" + n + ", max " + max + ")") : null;
    }

    private static String only(Kit kit, Set<String> ids) {
        for (JsonObject item : kit.items.values()) {
            if (!ids.contains(KitItem.id(item))) {
                return pretty(KitItem.id(item)) + " isn't allowed";
            }
        }
        return null;
    }

    private static String first(String... reasons) {
        for (String r : reasons) {
            if (r != null) {
                return r;
            }
        }
        return null;
    }

    /** "minecraft:totem_of_undying" → "Totem of undying". */
    public static String pretty(String id) {
        String s = String.valueOf(id);
        s = s.substring(s.indexOf(':') + 1).replace('_', ' ');
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
