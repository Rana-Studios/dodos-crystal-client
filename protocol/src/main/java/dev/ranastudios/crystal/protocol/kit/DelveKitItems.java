package dev.ranastudios.crystal.protocol.kit;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The items a Delve kit may hold: the Minecraft stand-ins for Delve's items,
 * exactly as the live server's {@code DelveItems} lists them, minus the live
 * {@code kit.blacklist}. {@code DelveKitItemsMatchTest} fails if the two
 * differ (refresh the live copy with tools/sync_delve_rules.py).
 */
public final class DelveKitItems {
    /** Totems (Ward Stones) and anchors stack to 16 in Delve. */
    public static final int SMALL_STACK = 16;

    static final List<String> TOOL_MATERIALS = List.of("wooden", "stone", "copper", "iron", "diamond", "netherite");
    static final List<String> ARMOR_MATERIALS = List.of("leather", "copper", "iron", "diamond", "netherite");
    static final List<String> TOOLS = List.of("sword", "pickaxe", "axe", "shovel");
    static final List<String> ARMOR = List.of("helmet", "chestplate", "leggings", "boots");

    static final List<String> COMBAT = List.of(
        "end_crystal", "obsidian", "respawn_anchor", "glowstone", "totem_of_undying", "golden_apple");

    static final List<String> BLOCKS = List.of(
        "stone", "andesite", "deepslate", "blackstone", "netherrack",
        "stone_bricks", "deepslate_bricks", "polished_blackstone_bricks", "nether_bricks",
        "smooth_stone", "polished_andesite", "polished_deepslate", "polished_blackstone",
        "chiseled_stone_bricks", "chiseled_deepslate", "chiseled_polished_blackstone", "chiseled_nether_bricks",
        "dirt", "grass_block", "sand", "gravel", "snow_block",
        "oak_log", "oak_leaves", "glass", "kelp", "brain_coral", "ladder",
        "furnace", "crafting_table", "blast_furnace", "smithing_table", "red_carpet",
        "coal_ore", "copper_ore", "iron_ore", "gold_ore", "diamond_ore",
        "ancient_debris", "emerald_ore", "redstone_ore", "lapis_ore", "nether_gold_ore",
        "terracotta", "yellow_terracotta", "white_terracotta", "cyan_terracotta",
        "light_blue_terracotta", "lime_terracotta", "red_terracotta", "magenta_terracotta");

    /** Stones that also come as stairs, slab and wall (where Minecraft has that shape). */
    static final List<String> SHAPED_PREFIXES = List.of(
        "stone", "andesite", "blackstone", "stone_brick", "deepslate_brick", "polished_blackstone_brick",
        "nether_brick", "smooth_stone", "polished_andesite", "polished_deepslate", "polished_blackstone");

    /** Live's kit.blacklist entries that would otherwise be allowed (none today; the match test keeps it honest). */
    static final Set<String> BLACKLIST = Set.of();

    private DelveKitItems() {}

    /**
     * Every candidate id before the existence filter, in palette order. Some
     * shapes don't exist in Minecraft (stone_wall); live drops them with
     * Material.getMaterial, CC with {@link ItemFacts#exists}.
     */
    public static Set<String> candidates() {
        Set<String> out = new LinkedHashSet<>();
        COMBAT.forEach(id -> out.add("minecraft:" + id));
        out.add("minecraft:elytra");
        BLOCKS.forEach(id -> out.add("minecraft:" + id));
        for (String m : TOOL_MATERIALS) {
            for (String t : TOOLS) {
                out.add("minecraft:" + m + "_" + t);
            }
        }
        for (String m : ARMOR_MATERIALS) {
            for (String a : ARMOR) {
                out.add("minecraft:" + m + "_" + a);
            }
        }
        for (String p : SHAPED_PREFIXES) {
            for (String s : List.of("stairs", "slab", "wall")) {
                out.add("minecraft:" + p + "_" + s);
            }
        }
        BLACKLIST.forEach(b -> out.remove("minecraft:" + b));
        return out;
    }

    public static boolean allowed(String id, ItemFacts facts) {
        return candidates().contains(KitItem.ns(id)) && facts.exists(KitItem.ns(id));
    }

    /** What the Delve editor offers, in palette order: gear, combat, blocks. */
    public static List<String> palette(ItemFacts facts) {
        List<String> out = new ArrayList<>();
        for (String id : candidates()) {
            if (facts.exists(id)) {
                out.add(id);
            }
        }
        return out;
    }

    /** The largest stack a Delve kit may hold of this item. */
    public static int maxStack(String id, ItemFacts facts) {
        String ns = KitItem.ns(id);
        return ns.equals("minecraft:totem_of_undying") || ns.equals("minecraft:respawn_anchor")
            ? SMALL_STACK : facts.maxStack(ns);
    }

    public static boolean smallStack(String id) {
        String ns = KitItem.ns(id);
        return ns.equals("minecraft:totem_of_undying") || ns.equals("minecraft:respawn_anchor");
    }
}
