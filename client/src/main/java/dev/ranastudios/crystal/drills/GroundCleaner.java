package dev.ranastudios.crystal.drills;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * Ground on the flat mushroom fields that a drill changed (obsidian, blast holes): it stays
 * until the player is 16 blocks away, then goes back to the flat world with whatever dropped
 * there; the rest goes back when the run stops (D-53, D-54).
 */
final class GroundCleaner {
    /** Changed ground goes back once the player is this far away (horizontally). */
    static final double DISTANCE = 16.0;

    private final Set<BlockPos> changed = new HashSet<>();
    private BlockPos origin = BlockPos.ZERO;
    private boolean cleaning;

    void origin(BlockPos origin) {
        this.origin = origin;
    }

    /** The flat world's block at {@code y}: matches PracticeWorlds.freeplayWorld (surface at the origin's y). */
    static BlockState flat(BlockPos origin, int y) {
        int rel = y - origin.getY();
        if (rel > 0) {
            return Blocks.AIR.defaultBlockState();
        } else if (rel == 0) {
            return Blocks.MYCELIUM.defaultBlockState();
        } else if (rel >= -3) {
            return Blocks.DIRT.defaultBlockState();
        } else if (rel >= -163) {
            return Blocks.STONE.defaultBlockState();
        }
        return Blocks.BEDROCK.defaultBlockState();
    }

    void blockChanged(BlockPos pos, BlockState state) {
        if (!cleaning && state != flat(origin, pos.getY())) {
            changed.add(pos);
        }
    }

    /** Every 10 ticks or so: what the player has left 16 blocks behind. */
    void clean(ServerLevel level, double x, double z) {
        double max = DISTANCE * DISTANCE;
        List<BlockPos> back = new ArrayList<>();
        for (Iterator<BlockPos> it = changed.iterator(); it.hasNext(); ) {
            BlockPos p = it.next();
            double dx = p.getX() + 0.5 - x, dz = p.getZ() + 0.5 - z;
            if (dx * dx + dz * dz > max) {
                back.add(p);
                it.remove();
            }
        }
        restore(level, back);
    }

    void cleanAll(ServerLevel level) {
        List<BlockPos> back = new ArrayList<>(changed);
        changed.clear();
        restore(level, back);
    }

    int pending() {
        return changed.size();
    }

    private void restore(ServerLevel level, List<BlockPos> back) {
        if (back.isEmpty()) {
            return;
        }
        cleaning = true;
        try {
            for (BlockPos p : back) {
                BlockState want = flat(origin, p.getY());
                if (level.getBlockState(p) != want) {
                    level.setBlock(p, want, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
                }
                for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, new AABB(p).inflate(3.0))) {
                    item.discard();
                }
            }
        } finally {
            cleaning = false;
        }
    }
}
