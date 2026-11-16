package dev.ranastudios.crystal.protocol.kit;

/**
 * What the rule checks need to know about Minecraft's items, enchantments and
 * potions. The client answers from Minecraft's registries, CrystalCore from
 * Paper's API, tests from a small table. Ids are namespaced
 * ("minecraft:totem_of_undying").
 */
public interface ItemFacts {
    /** A real item you can hold (not air, not a technical block). */
    boolean exists(String item);

    int maxStack(String item);

    /** 0 when the item has no durability. */
    int maxDamage(String item);

    boolean enchantmentExists(String enchantment);

    int maxLevel(String enchantment);

    /** The enchantment can go on this item in vanilla (anvil rules). */
    boolean canEnchant(String enchantment, String item);

    /** The two enchantments can be on the same item. */
    boolean compatible(String a, String b);

    boolean potionExists(String potion);
}
