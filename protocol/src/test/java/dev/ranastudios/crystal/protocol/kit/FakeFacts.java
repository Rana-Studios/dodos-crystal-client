package dev.ranastudios.crystal.protocol.kit;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Just enough of Minecraft's item facts for the kit tests (vanilla 1.21.11 values). */
final class FakeFacts implements ItemFacts {
    static final FakeFacts INSTANCE = new FakeFacts();

    /** Shapes Minecraft doesn't have (live's Material.getMaterial returns null for them). */
    private static final Set<String> MISSING = Set.of("minecraft:stone_wall", "minecraft:smooth_stone_stairs",
        "minecraft:smooth_stone_wall", "minecraft:polished_andesite_wall", "minecraft:air", "minecraft:nonsense");
    private static final Set<String> SIXTEEN = Set.of("minecraft:ender_pearl", "minecraft:snowball", "minecraft:egg");

    private static final Map<String, Integer> MAX_LEVEL = Map.ofEntries(
        Map.entry("minecraft:protection", 4), Map.entry("minecraft:blast_protection", 4),
        Map.entry("minecraft:feather_falling", 4), Map.entry("minecraft:unbreaking", 3), Map.entry("minecraft:mending", 1),
        Map.entry("minecraft:sharpness", 5), Map.entry("minecraft:knockback", 2), Map.entry("minecraft:efficiency", 5),
        Map.entry("minecraft:density", 5), Map.entry("minecraft:wind_burst", 3), Map.entry("minecraft:breach", 4),
        Map.entry("minecraft:quick_charge", 3), Map.entry("minecraft:multishot", 1), Map.entry("minecraft:piercing", 4));

    /** Enchantment → item name endings it can go on. */
    private static final Map<String, List<String>> TARGETS = Map.ofEntries(
        Map.entry("minecraft:protection", List.of("_helmet", "_chestplate", "_leggings", "_boots")),
        Map.entry("minecraft:blast_protection", List.of("_helmet", "_chestplate", "_leggings", "_boots")),
        Map.entry("minecraft:feather_falling", List.of("_boots")),
        Map.entry("minecraft:unbreaking", List.of("_helmet", "_chestplate", "_leggings", "_boots", "_sword", "_axe",
            "_pickaxe", "mace", "crossbow", "shield", "elytra")),
        Map.entry("minecraft:mending", List.of("_helmet", "_chestplate", "_leggings", "_boots", "_sword", "_axe",
            "_pickaxe", "mace", "crossbow", "shield", "elytra")),
        Map.entry("minecraft:sharpness", List.of("_sword", "_axe")),
        Map.entry("minecraft:knockback", List.of("_sword")),
        Map.entry("minecraft:efficiency", List.of("_axe", "_pickaxe", "_shovel")),
        Map.entry("minecraft:density", List.of("mace")), Map.entry("minecraft:wind_burst", List.of("mace")),
        Map.entry("minecraft:breach", List.of("mace")),
        Map.entry("minecraft:quick_charge", List.of("crossbow")), Map.entry("minecraft:multishot", List.of("crossbow")),
        Map.entry("minecraft:piercing", List.of("crossbow")));

    private static final List<Set<String>> EXCLUSIVE = List.of(
        Set.of("minecraft:protection", "minecraft:blast_protection"),
        Set.of("minecraft:sharpness", "minecraft:density", "minecraft:breach"),
        Set.of("minecraft:density", "minecraft:breach"),
        Set.of("minecraft:multishot", "minecraft:piercing"));

    @Override
    public boolean exists(String item) {
        return !MISSING.contains(item);
    }

    @Override
    public int maxStack(String item) {
        if (SIXTEEN.contains(item)) {
            return 16;
        }
        return maxDamage(item) > 0 || item.endsWith("totem_of_undying") || item.endsWith("potion") ? 1 : 64;
    }

    @Override
    public int maxDamage(String item) {
        for (String t : List.of("_sword", "_axe", "_pickaxe", "_shovel", "_helmet", "_chestplate", "_leggings", "_boots",
                "mace", "crossbow", "shield", "elytra")) {
            if (item.endsWith(t)) {
                return 250;
            }
        }
        return 0;
    }

    @Override
    public boolean enchantmentExists(String enchantment) {
        return MAX_LEVEL.containsKey(enchantment);
    }

    @Override
    public int maxLevel(String enchantment) {
        return MAX_LEVEL.getOrDefault(enchantment, 0);
    }

    @Override
    public boolean canEnchant(String enchantment, String item) {
        return TARGETS.getOrDefault(enchantment, List.of()).stream().anyMatch(item::endsWith);
    }

    @Override
    public boolean compatible(String a, String b) {
        return a.equals(b) || EXCLUSIVE.stream().noneMatch(s -> s.contains(a) && s.contains(b));
    }

    @Override
    public boolean potionExists(String potion) {
        return Set.of("minecraft:long_strength", "minecraft:long_swiftness", "minecraft:strength").contains(potion);
    }
}
