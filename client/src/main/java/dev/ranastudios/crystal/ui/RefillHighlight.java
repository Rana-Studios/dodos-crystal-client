package dev.ranastudios.crystal.ui;

import com.google.gson.JsonObject;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.kits.KitLoader;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.protocol.kit.Kit;
import dev.ranastudios.crystal.protocol.kit.KitItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Refill highlight (Crystal Options, Aesthetic): in any inventory screen, a
 * slot your selected kit fills and that is now empty, holds something else
 * or holds fewer than the kit gets a coloured outline, so you see at a
 * glance what to refill.
 */
public final class RefillHighlight {
    private RefillHighlight() {}

    private static int colour() {
        if (!CrystalMode.on()) {
            return 0;
        }
        return switch (CrystalConfig.s(Settings.REFILL_HIGHLIGHT)) {
            case "red" -> Style.DANGER;
            case "orange" -> 0xFFFF8A2A;
            case "purple" -> Style.ACCENT;
            case "white" -> 0xFFF2F2F7;
            default -> 0;
        };
    }

    public static void render(GuiGraphics g, List<Slot> slots) {
        int c = colour();
        Minecraft mc = Minecraft.getInstance();
        if (c == 0 || mc.player == null) {
            return;
        }
        Kit kit = KitLoader.store().selected(KitLoader.rulesetHere()).map(e -> e.kit()).orElse(null);
        if (kit == null || kit.items.isEmpty()) {
            return;
        }
        for (Slot slot : slots) {
            if (!slot.isActive() || !(slot.container instanceof Inventory)) {
                continue;
            }
            int index = slot.getContainerSlot();
            JsonObject want = index >= 0 && index < Kit.SLOTS ? kit.items.get(index) : null;
            if (want == null || !missing(want, slot.getItem())) {
                continue;
            }
            g.renderOutline(slot.x - 1, slot.y - 1, 18, 18, c);
        }
    }

    static boolean missing(JsonObject want, ItemStack have) {
        if (have.isEmpty()) {
            return true;
        }
        String id = BuiltInRegistries.ITEM.getKey(have.getItem()).toString();
        return !id.equals(KitItem.id(want)) || have.getCount() < KitItem.count(want);
    }
}
