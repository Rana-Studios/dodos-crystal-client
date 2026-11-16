package dev.ranastudios.crystal.rules;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Package internals the dev self test needs. Not used by the game itself. */
public final class DelveTestHooks {
    private DelveTestHooks() {}

    public static double exposure(ServerLevel level, Vec3 origin, Player p) {
        return DelveCombat.exposure(level, origin, p);
    }

    public static void setCharges(ServerLevel level, BlockPos pos, int charges) {
        DelveAnchors.set(level, pos, charges);
    }
}
