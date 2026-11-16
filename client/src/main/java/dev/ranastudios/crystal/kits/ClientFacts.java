package dev.ranastudios.crystal.kits;

import dev.ranastudios.crystal.protocol.kit.ItemFacts;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;

import java.util.Optional;

/** {@link ItemFacts} from Minecraft's own registries. */
public final class ClientFacts implements ItemFacts {
    private final HolderLookup.Provider registries;

    public ClientFacts(HolderLookup.Provider registries) {
        this.registries = registries;
    }

    private static Optional<Item> item(String id) {
        Identifier key = Identifier.tryParse(id);
        return key == null ? Optional.empty() : BuiltInRegistries.ITEM.getOptional(key).filter(i -> i != Items.AIR);
    }

    private Optional<Holder.Reference<Enchantment>> enchantment(String id) {
        Identifier key = Identifier.tryParse(id);
        return key == null ? Optional.empty()
            : registries.lookupOrThrow(Registries.ENCHANTMENT).get(ResourceKey.create(Registries.ENCHANTMENT, key));
    }

    @Override
    public boolean exists(String id) {
        return item(id).isPresent();
    }

    @Override
    public int maxStack(String id) {
        return item(id).map(i -> new ItemStack(i).getMaxStackSize()).orElse(0);
    }

    @Override
    public int maxDamage(String id) {
        return item(id).map(i -> new ItemStack(i).getMaxDamage()).orElse(0);
    }

    @Override
    public boolean enchantmentExists(String id) {
        return enchantment(id).isPresent();
    }

    @Override
    public int maxLevel(String id) {
        return enchantment(id).map(e -> e.value().getMaxLevel()).orElse(0);
    }

    @Override
    public boolean canEnchant(String enchantment, String id) {
        try {
            return enchantment(enchantment).flatMap(e -> item(id).map(i -> e.value().isSupportedItem(new ItemStack(i)))).orElse(false);
        } catch (IllegalStateException unboundTags) {
            // Title screen: Minecraft's item tags only exist in a world, so this can't be checked here
            return true;
        }
    }

    @Override
    public boolean compatible(String a, String b) {
        var ea = enchantment(a);
        var eb = enchantment(b);
        try {
            return ea.isPresent() && eb.isPresent() && (a.equals(b) || Enchantment.areCompatible(ea.get(), eb.get()));
        } catch (IllegalStateException unboundTags) {
            return ea.isPresent() && eb.isPresent();
        }
    }

    @Override
    public boolean potionExists(String id) {
        Identifier key = Identifier.tryParse(id);
        return key != null && BuiltInRegistries.POTION.containsKey(key);
    }
}
