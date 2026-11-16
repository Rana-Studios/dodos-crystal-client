package dev.ranastudios.crystal.core;

import dev.ranastudios.crystal.protocol.kit.ItemFacts;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionType;

/** {@link ItemFacts} from Paper's API: the server's own idea of what's legal. */
final class BukkitFacts implements ItemFacts {
    private final Registry<Enchantment> enchantments = RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT);
    private final Registry<PotionType> potions = RegistryAccess.registryAccess().getRegistry(RegistryKey.POTION);

    static Material material(String id) {
        Material m = Material.matchMaterial(id);
        return m == null || m.isAir() || !m.isItem() || m.isLegacy() ? null : m;
    }

    Enchantment enchantment(String id) {
        NamespacedKey key = NamespacedKey.fromString(id);
        return key == null ? null : enchantments.get(key);
    }

    PotionType potion(String id) {
        NamespacedKey key = NamespacedKey.fromString(id);
        return key == null ? null : potions.get(key);
    }

    @Override
    public boolean exists(String item) {
        return material(item) != null;
    }

    @Override
    public int maxStack(String item) {
        Material m = material(item);
        return m == null ? 0 : m.getMaxStackSize();
    }

    @Override
    public int maxDamage(String item) {
        Material m = material(item);
        return m == null ? 0 : m.getMaxDurability();
    }

    @Override
    public boolean enchantmentExists(String enchantment) {
        return enchantment(enchantment) != null;
    }

    @Override
    public int maxLevel(String enchantment) {
        Enchantment e = enchantment(enchantment);
        return e == null ? 0 : e.getMaxLevel();
    }

    @Override
    public boolean canEnchant(String enchantment, String item) {
        Enchantment e = enchantment(enchantment);
        Material m = material(item);
        return e != null && m != null && e.canEnchantItem(new ItemStack(m));
    }

    @Override
    public boolean compatible(String a, String b) {
        Enchantment ea = enchantment(a);
        Enchantment eb = enchantment(b);
        return ea != null && eb != null && (ea.equals(eb) || !ea.conflictsWith(eb));
    }

    @Override
    public boolean potionExists(String potion) {
        return potion(potion) != null;
    }
}
