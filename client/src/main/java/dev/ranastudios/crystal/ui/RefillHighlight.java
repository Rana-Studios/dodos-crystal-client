package dev.ranastudios.crystal.ui;

import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.mode.CrystalMode;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.ARGB;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Set;

/**
 * Refill highlight (Crystal Options, Aesthetic; D-40): in any inventory
 * screen, the items you refill most get a soft coloured background behind
 * them, wherever they are, so you find them at a glance and get your mouse
 * there faster.
 */
public final class RefillHighlight {
    /** See-through, so it sits behind the item without shouting. */
    private static final int ALPHA = 0x66;

    private RefillHighlight() {}

    /** The background colour for this stack, or 0 for none. */
    public static int colour(ItemStack stack) {
        if (stack.isEmpty() || !CrystalMode.on() || !CrystalConfig.on(Settings.REFILL_ON)) {
            return 0;
        }
        return watched(stack, CrystalConfig.get(Settings.REFILL_ITEMS)) ? fill(CrystalConfig.s(Settings.REFILL_COLOUR)) : 0;
    }

    public static int fill(String colour) {
        int rgb = switch (colour) {
            case "orange" -> 0xFF8A2A;
            case "purple" -> 0x9B5CFF;
            case "white" -> 0xF2F2F7;
            default -> 0xE5484D;
        };
        return ARGB.color(ALPHA, rgb);
    }

    public static boolean watched(ItemStack stack, Set<String> on) {
        Item item = stack.getItem();
        return on.contains("totem") && item == Items.TOTEM_OF_UNDYING
            || on.contains("pearl") && item == Items.ENDER_PEARL
            || on.contains("crystal") && item == Items.END_CRYSTAL
            || on.contains("obsidian") && item == Items.OBSIDIAN
            || on.contains("anchor") && item == Items.RESPAWN_ANCHOR
            || on.contains("glowstone") && item == Items.GLOWSTONE
            || on.contains("gapple") && (item == Items.GOLDEN_APPLE || item == Items.ENCHANTED_GOLDEN_APPLE)
            || on.contains("xp") && item == Items.EXPERIENCE_BOTTLE;
    }

    /** Behind one slot's item: call before the item is drawn. */
    public static void slot(GuiGraphics g, int x, int y, ItemStack stack) {
        int c = colour(stack);
        if (c != 0) {
            g.fill(x, y, x + 16, y + 16, c);
        }
    }
}
