package dev.ranastudios.crystal.compat;

import net.minecraft.client.Minecraft;

/**
 * Small things Minecraft does differently per version (M10, D-68), in one place so the rest of CC calls one name.
 * The //? lines are Stonecutter's: it keeps the code for the version being built and comments out the rest.
 */
public final class Mc {
    private Mc() {
    }

    /** Whether F1 has hidden the HUD. */
    public static boolean guiHidden(Minecraft mc) {
        //? if >=26.1 {
        /*return mc.gui.hud.isHidden();
        *///?} else {
        return mc.options.hideGui;
        //?}
    }

    /** Hides or shows the HUD, like F1 (the self tests' screenshots). */
    public static void hideGui(Minecraft mc, boolean hide) {
        //? if >=26.1 {
        /*if (mc.gui.hud.isHidden() != hide) {
            mc.gui.hud.toggle();
        }
        *///?} else {
        mc.options.hideGui = hide;
        //?}
    }

    /** Whether a keyboard key is held down right now. */
    public static boolean keyDown(Minecraft mc, int key) {
        //? if >=26.1 {
        /*return com.mojang.blaze3d.platform.InputConstants.isKeyDown(key);
        *///?} else {
        return com.mojang.blaze3d.platform.InputConstants.isKeyDown(mc.getWindow(), key);
        //?}
    }

    /** Opens a folder in the system's file manager. */
    public static void openPath(java.nio.file.Path path) {
        //? if >=26.1 {
        /*com.mojang.blaze3d.Blaze3D.openPath(path);
        *///?} else {
        net.minecraft.util.Util.getPlatform().openPath(path);
        //?}
    }

    /** Drops the whole stack in the main hand, like Ctrl+Q. */
    public static void dropStack(Minecraft mc) {
        //? if >=26.1 {
        /*mc.gameMode.dropItem(mc.player, true);
        *///?} else {
        mc.player.drop(true);
        //?}
    }

    /** Swings the main hand, shown to everyone watching (not sent back to the swinger, like vanilla's swing(hand)). */
    public static void swing(net.minecraft.world.entity.LivingEntity e, net.minecraft.world.InteractionHand hand) {
        //? if >=26.1 {
        /*e.swing(hand, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
        *///?} else {
        e.swing(hand);
        //?}
    }

    /**
     * Makes item stacks usable on the title screen. 26.1 attaches the items' data (stack size, damage, ...) only when
     * a world's data loads, so before the first world any new ItemStack crashes. CC's screens that show items call this
     * first: it attaches vanilla's item data, the way a world would, unless a world already has. Crystal mode only.
     */
    public static void bindItems() {
        dev.ranastudios.crystal.kits.KitStacks.registries();
    }

    /** As {@link #bindItems()}, with the registries to read the data with. */
    public static void bindItems(net.minecraft.core.HolderLookup.Provider registries) {
        //? if >=26.1 {
        /*if (!net.minecraft.world.item.Items.AIR.builtInRegistryHolder().areComponentsBound()) {
            net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(registries)
                .forEach(net.minecraft.core.component.DataComponentInitializers.PendingComponents::apply);
        }
        *///?}
    }

    /**
     * Ticks left before an entity can be hurt again (vanilla's 0.5 s hurt window). 26.1 moved it to
     * LivingEntity.damageCooldownTime; Entity's own invulnerableTime no longer guards hurtServer.
     */
    public static int invulnerableTime(net.minecraft.world.entity.Entity e) {
        //? if >=26.1 {
        /*return e instanceof net.minecraft.world.entity.LivingEntity l ? l.damageCooldownTime : e.getInvulnerableTime();
        *///?} else {
        return e.invulnerableTime;
        //?}
    }

    public static void setInvulnerableTime(net.minecraft.world.entity.Entity e, int ticks) {
        //? if >=26.1 {
        /*if (e instanceof net.minecraft.world.entity.LivingEntity l) {
            l.damageCooldownTime = ticks;
        } else {
            e.setInvulnerableTime(ticks);
        }
        *///?} else {
        e.invulnerableTime = ticks;
        //?}
    }

    /** Sends an entity's new velocity to its client this tick (knockback). */
    public static void syncVelocity(net.minecraft.world.entity.Entity e) {
        //? if >=26.1 {
        /*e.syncVelocity = true;
        *///?} else {
        e.hurtMarked = true;
        //?}
    }

    /** Packed block and sky light at a position, for drawing something there. */
    public static int lightAt(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos) {
        //? if >=26.1 {
        /*return net.minecraft.util.LightCoordsUtil.pack(level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, pos),
            level.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos));
        *///?} else {
        return net.minecraft.client.renderer.LevelRenderer.getLightColor(level, pos);
        //?}
    }

    /** Sets the time of day (26.1 moved it to the world's clock). */
    public static void setDayTime(net.minecraft.server.level.ServerLevel level, long time) {
        //? if >=26.1 {
        /*level.dimensionType().defaultClock().ifPresent(c -> level.getServer().clockManager().setTotalTicks(c, time));
        *///?} else {
        level.setDayTime(time);
        //?}
    }

    /** One of CC's shaders: 26.1 compiles shaders with stricter rules, so those have a "_v26" copy next to them. */
    public static net.minecraft.resources.Identifier shader(String path) {
        //? if >=26.1 {
        /*path += "_v26";
        *///?}
        return net.minecraft.resources.Identifier.fromNamespaceAndPath("crystal", path);
    }
}
