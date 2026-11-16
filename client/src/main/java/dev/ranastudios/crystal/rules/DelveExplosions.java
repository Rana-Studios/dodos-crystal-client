package dev.ranastudios.crystal.rules;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Delve's "blocks only" explosions: Minecraft's explosion breaks blocks and hits
 * non-player entities (so crystals chain), but never touches a player; players
 * take the Delve blast instead. Anchor explosions also get Delve's crater: a
 * smaller radius, an obsidian cube, and no drops.
 */
public final class DelveExplosions {
    /** How an explosion in progress is shaped; null for every other explosion. */
    record Shape(BlockPos anchor, double radiusMultiplier, boolean noDrops) {}

    private static final ThreadLocal<Shape> shaping = new ThreadLocal<>();
    private static int blocksOnly;

    private DelveExplosions() {}

    /** Players are left out entirely: no damage, no push. */
    static final ExplosionDamageCalculator PLAYERS_EXCLUDED = new ExplosionDamageCalculator() {
        @Override
        public boolean shouldDamageEntity(Explosion explosion, Entity entity) {
            return !(entity instanceof Player);
        }

        @Override
        public float getKnockbackMultiplier(Entity entity) {
            return entity instanceof Player ? 0.0f : 1.0f;
        }
    };

    /** True while a Delve blocks-only explosion runs: explosion damage to players is dropped. */
    public static boolean blocksOnly() {
        return blocksOnly > 0;
    }

    static void crystal(ServerLevel level, Vec3 at, @Nullable Entity source) {
        DelveRules.Crystal c = DelveRules.get().crystal;
        run(() -> level.explode(source, null, PLAYERS_EXCLUDED, at.x, at.y, at.z, (float) c.explosionPower, c.fire,
            c.breakBlocks ? Level.ExplosionInteraction.BLOCK : Level.ExplosionInteraction.NONE));
    }

    static void anchor(ServerLevel level, BlockPos anchor, int explosions) {
        DelveRules.Anchor a = DelveRules.get().anchor;
        Vec3 at = Vec3.atCenterOf(anchor);
        shaping.set(new Shape(anchor, a.blockRadiusMultiplier, a.dropChance <= 0.0));
        try {
            run(() -> {
                for (int i = 0; i < Math.max(1, explosions); i++) {
                    level.explode(null, null, PLAYERS_EXCLUDED, at.x, at.y, at.z, (float) a.explosionPower, false,
                        Level.ExplosionInteraction.BLOCK);
                }
            });
        } finally {
            shaping.remove();
        }
    }

    private static void run(Runnable explosion) {
        blocksOnly++;
        try {
            explosion.run();
        } finally {
            blocksOnly--;
        }
    }

    /** Whether the explosion now running drops nothing. */
    public static boolean noDrops() {
        Shape s = shaping.get();
        return s != null && s.noDrops();
    }

    /**
     * The anchor crater (live AnchorListener.shape): everything beyond the
     * multiplier times the furthest block is spared, then the obsidian cube
     * around the anchor is added.
     */
    public static List<BlockPos> shape(Level level, Vec3 center, List<BlockPos> blocks) {
        Shape s = shaping.get();
        if (s == null) {
            return blocks;
        }
        List<BlockPos> out = new ArrayList<>(blocks);
        if (s.radiusMultiplier() < 1.0) {
            double furthest = 0.0;
            for (BlockPos p : out) {
                furthest = Math.max(furthest, Vec3.atCenterOf(p).distanceToSqr(center));
            }
            if (furthest > 0.0) {
                double limit = Math.sqrt(furthest) * s.radiusMultiplier();
                double limitSq = limit * limit;
                out.removeIf(p -> Vec3.atCenterOf(p).distanceToSqr(center) > limitSq);
            }
        }
        DelveRules.Anchor a = DelveRules.get().anchor;
        Set<BlockPos> seen = new HashSet<>(out);
        for (int x = -a.obsidianRadius; x <= a.obsidianRadius; x++) {
            for (int z = -a.obsidianRadius; z <= a.obsidianRadius; z++) {
                for (int y = -a.obsidianVerticalRadius; y <= a.obsidianVerticalRadius; y++) {
                    BlockPos p = s.anchor().offset(x, y + a.obsidianYOffset, z);
                    String id = BuiltInRegistries.BLOCK.getKey(level.getBlockState(p).getBlock()).getPath();
                    if (a.obsidianMaterials.contains(id.toUpperCase(java.util.Locale.ROOT)) && seen.add(p)) {
                        out.add(p);
                    }
                }
            }
        }
        return out;
    }
}
