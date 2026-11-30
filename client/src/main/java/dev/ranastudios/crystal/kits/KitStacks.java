package dev.ranastudios.crystal.kits;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import dev.ranastudios.crystal.compat.Mc;
import dev.ranastudios.crystal.protocol.kit.Kit;
import dev.ranastudios.crystal.protocol.kit.KitItem;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import dev.ranastudios.crystal.rules.DelveCombat;
import net.minecraft.client.Minecraft;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.TreeMap;

/** Kit items to Minecraft ItemStacks and back, and putting a kit into a player's inventory. */
public final class KitStacks {
    private static HolderLookup.@Nullable Provider vanilla;
    private static HolderLookup.@Nullable Provider opsFor;
    private static @Nullable RegistryOps<JsonElement> ops;

    private KitStacks() {}

    /**
     * Registries to read items with: the world's when there is one, otherwise
     * vanilla's built-in set (enchantments are data-driven, so the title
     * screen needs this to show kits with their enchantments).
     */
    public static HolderLookup.Provider registries() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            return mc.level.registryAccess();
        }
        if (vanilla == null) {
            vanilla = VanillaRegistries.createLookup();
        }
        Mc.bindItems(vanilla);
        return vanilla;
    }

    /**
     * One RegistryOps per registry set, reused: an item decoded with one ops
     * only encodes with an ops that hands out the same registry lookups, and
     * vanilla's built-in set makes new lookup objects on every request.
     */
    private static synchronized RegistryOps<JsonElement> ops(HolderLookup.Provider registries) {
        if (ops == null || opsFor != registries) {
            ops = RegistryOps.create(JsonOps.INSTANCE, registries);
            opsFor = registries;
        }
        return ops;
    }

    public static ItemStack decode(JsonObject item, HolderLookup.Provider registries) {
        return ItemStack.CODEC.parse(ops(registries), item).result().orElse(ItemStack.EMPTY);
    }

    /** Null for an empty stack. Delve's 16-stack marker is left out: loading adds it back where it belongs. */
    public static @Nullable JsonObject encode(ItemStack stack, HolderLookup.Provider registries) {
        return encode(stack, registries, null);
    }

    /**
     * As {@link #encode(ItemStack, HolderLookup.Provider)}. With a world's
     * registries this is Minecraft's own codec, every component included.
     * Vanilla's built-in registry set (the title screen) can read items but
     * not write data-driven references like enchantments back, so there CC
     * writes the fields the editor can change by hand (id, count,
     * enchantments, potion, damage) and keeps every other component from
     * {@code base}, the item's JSON before editing.
     */
    public static @Nullable JsonObject encode(ItemStack stack, HolderLookup.Provider registries, @Nullable JsonObject base) {
        if (stack.isEmpty()) {
            return null;
        }
        ItemStack copy = stack.copy();
        // Back to the item's own stack size. remove() would write "!max_stack_size", a marker that takes
        // the stack size away (pearls would stop stacking) and that servers rightly refuse
        copy.set(DataComponents.MAX_STACK_SIZE, copy.getItem().components().get(DataComponents.MAX_STACK_SIZE));
        var result = ItemStack.CODEC.encodeStart(ops(registries), copy);
        if (result.result().isPresent()) {
            return result.result().get().getAsJsonObject();
        }
        return byHand(copy, base);
    }

    private static JsonObject byHand(ItemStack stack, @Nullable JsonObject base) {
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        JsonObject out = base != null && id.equals(KitItem.id(base)) ? base.deepCopy() : new JsonObject();
        out.addProperty("id", id);
        out.addProperty("count", stack.getCount());
        JsonObject comps = out.has("components") && out.get("components").isJsonObject() ? out.getAsJsonObject("components") : new JsonObject();
        levels(comps, KitItem.ENCHANTMENTS, stack.get(DataComponents.ENCHANTMENTS));
        levels(comps, "minecraft:stored_enchantments", stack.get(DataComponents.STORED_ENCHANTMENTS));
        PotionContents potion = stack.get(DataComponents.POTION_CONTENTS);
        comps.remove(KitItem.POTION_CONTENTS);
        if (potion != null && potion.potion().isPresent()) {
            JsonObject p = new JsonObject();
            p.addProperty("potion", potion.potion().get().unwrapKey().orElseThrow().identifier().toString());
            comps.add(KitItem.POTION_CONTENTS, p);
        }
        comps.remove(KitItem.DAMAGE);
        if (stack.getDamageValue() > 0) {
            comps.addProperty(KitItem.DAMAGE, stack.getDamageValue());
        }
        out.remove("components");
        if (comps.size() > 0) {
            out.add("components", comps);
        }
        return out;
    }

    private static void levels(JsonObject comps, String key, @Nullable ItemEnchantments enchantments) {
        comps.remove(key);
        if (enchantments == null || enchantments.isEmpty()) {
            return;
        }
        JsonObject levels = new JsonObject();
        for (var e : enchantments.entrySet()) {
            levels.addProperty(e.getKey().unwrapKey().orElseThrow().identifier().toString(), e.getIntValue());
        }
        comps.add(key, levels);
    }

    /**
     * An item's tooltip. Minecraft's own needs the world's tags (to colour
     * curses), so on the title screen CC writes it itself: name, then each
     * enchantment with its level.
     */
    public static java.util.List<net.minecraft.network.chat.Component> tooltip(ItemStack stack) {
        Minecraft mc = Minecraft.getInstance();
        try {
            return net.minecraft.client.gui.screens.Screen.getTooltipFromItem(mc, stack);
        } catch (IllegalStateException unboundTags) {
            java.util.List<net.minecraft.network.chat.Component> lines = new java.util.ArrayList<>();
            lines.add(stack.getHoverName());
            for (ItemEnchantments e : new ItemEnchantments[] {
                    stack.get(DataComponents.ENCHANTMENTS), stack.get(DataComponents.STORED_ENCHANTMENTS)}) {
                if (e == null) {
                    continue;
                }
                for (var entry : e.entrySet()) {
                    int level = entry.getIntValue();
                    var name = entry.getKey().value().description().copy();
                    if (level != 1 || entry.getKey().value().getMaxLevel() != 1) {
                        name.append(" ").append(net.minecraft.network.chat.Component.translatable("enchantment.level." + level));
                    }
                    lines.add(name.withStyle(net.minecraft.ChatFormatting.GRAY));
                }
            }
            return lines;
        }
    }

    /** Slot → stack. In Delve worlds totems and anchors carry their 16-stack size. Items that don't decode are left out. */
    public static Map<Integer, ItemStack> stacks(Kit kit, HolderLookup.Provider registries, boolean delveWorld) {
        Map<Integer, ItemStack> out = new TreeMap<>();
        kit.items.forEach((slot, json) -> {
            ItemStack s = decode(json, registries);
            if (!s.isEmpty()) {
                if (delveWorld) {
                    DelveCombat.normalize(s);
                }
                out.put(slot, s);
            }
        });
        return out;
    }

    /** The player's inventory as kit items (the same slot numbers as Inventory's). */
    public static Map<Integer, JsonObject> capture(Inventory inv, HolderLookup.Provider registries) {
        Map<Integer, JsonObject> out = new TreeMap<>();
        for (int s = 0; s < Kit.SLOTS; s++) {
            JsonObject item = encode(inv.getItem(s), registries);
            if (item != null) {
                out.put(s, item);
            }
        }
        return out;
    }

    /**
     * Gives the kit. Replace: everything else goes. Refill: a slot is only
     * touched when it's empty (the kit item goes in) or holds the same item
     * (topped up to the kit's count); nothing the player put there is overwritten.
     */
    public static void apply(ServerPlayer player, Map<Integer, ItemStack> stacks, boolean refill) {
        Inventory inv = player.getInventory();
        if (!refill) {
            inv.clearContent();
        }
        stacks.forEach((slot, kitStack) -> {
            ItemStack current = inv.getItem(slot);
            if (current.isEmpty()) {
                inv.setItem(slot, kitStack.copy());
            } else if (refill && ItemStack.isSameItemSameComponents(current, kitStack) && current.getCount() < kitStack.getCount()) {
                current.setCount(kitStack.getCount());
            }
        });
        player.containerMenu.broadcastChanges();
        player.inventoryMenu.broadcastChanges();
    }
}
