package dev.ranastudios.crystal.render.compat.sodium;

import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;

/** Touches Sodium's classes: call only when {@code SodiumCompat.usable()}. */
public final class SodiumTerrain {
    private SodiumTerrain() {}

    /** Every chunk in view is built. */
    public static boolean complete() {
        SodiumWorldRenderer sodium = SodiumWorldRenderer.instanceNullable();
        return sodium != null && sodium.isTerrainRenderComplete();
    }
}
