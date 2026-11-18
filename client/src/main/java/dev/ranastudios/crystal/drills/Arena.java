package dev.ranastudios.crystal.drills;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * A drill's arena, built from code. Reset clears the whole box and places every
 * block again in one tick, so whatever the last run blew up or left behind is gone.
 */
public final class Arena {
    /** Blocks are placed without neighbour updates, drops or light-order effects: it's a rebuild, not gameplay. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    private record Placed(BlockPos pos, BlockState state) {}

    private final List<Placed> blocks = new ArrayList<>();
    /** Spawn point relative to the origin, standing on the block below it. */
    private Vec3 spawn = new Vec3(0.5, 1.0, 0.5);
    private float spawnYaw;
    private float spawnPitch;
    private int minX, minY, minZ, maxX, maxY, maxZ;
    /** A patch of ground in a world that goes on around it: the box is the blocks' own bounds, no margin. */
    private boolean ground;
    private java.util.Map<Long, BlockState> wanted;

    /** Marks this arena as a patch of endless ground (Freeplay): reset never touches anything beside or below it. */
    public Arena ground() {
        ground = true;
        return this;
    }

    public Arena set(int x, int y, int z, BlockState state) {
        blocks.add(new Placed(new BlockPos(x, y, z), state));
        if (blocks.size() == 1) {
            minX = maxX = x;
            minY = maxY = y;
            minZ = maxZ = z;
        } else {
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
        }
        return this;
    }

    /** Fills x0..x1, y, z0..z1 inclusive. */
    public Arena floor(int x0, int x1, int y, int z0, int z1, BlockState state) {
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                set(x, y, z, state);
            }
        }
        return this;
    }

    public Arena spawn(double x, double y, double z, float yaw) {
        return spawn(x, y, z, yaw, 0.0f);
    }

    public Arena spawn(double x, double y, double z, float yaw, float pitch) {
        spawn = new Vec3(x, y, z);
        spawnYaw = yaw;
        spawnPitch = pitch;
        return this;
    }

    public float spawnPitch() {
        return spawnPitch;
    }

    public Vec3 spawn() {
        return spawn;
    }

    public float spawnYaw() {
        return spawnYaw;
    }

    /** The cleared volume: the blocks' bounds plus headroom for what runs build or knock loose. */
    public AABB box(BlockPos origin) {
        if (ground) {
            return new AABB(
                origin.getX() + minX, origin.getY() + minY, origin.getZ() + minZ,
                origin.getX() + maxX + 1, origin.getY() + maxY + 13, origin.getZ() + maxZ + 1);
        }
        return new AABB(
            origin.getX() + minX - 4, origin.getY() + minY - 2, origin.getZ() + minZ - 4,
            origin.getX() + maxX + 5, origin.getY() + maxY + 12, origin.getZ() + maxZ + 5);
    }

    /**
     * Puts the box back to the arena: removes non-player entities and sets
     * only the blocks that differ from the arena. Blocks that are already
     * right are never touched, so the floor never vanishes for a moment
     * under a player standing on it (D-33).
     */
    public void reset(ServerLevel level, BlockPos origin) {
        resetIn(level, origin, box(origin));
    }

    /**
     * Puts back only what's within {@code radius} blocks of {@code center}: after a
     * blast, so a deep arena (Anchor Drill's stone goes down to the bottom of the
     * world) isn't walked block by block every time.
     */
    public void resetAround(ServerLevel level, BlockPos origin, BlockPos center, int radius) {
        AABB near = new AABB(center).inflate(radius);
        AABB box = box(origin);
        if (!near.intersects(box)) {
            return;
        }
        resetIn(level, origin, near.intersect(box));
    }

    /** Relative position (as a long) → state, built once: arenas don't change after they're made. */
    private java.util.Map<Long, BlockState> wanted() {
        if (wanted == null || wanted.size() != blocks.size()) {
            java.util.Map<Long, BlockState> m = new java.util.HashMap<>(blocks.size() * 2);
            for (Placed b : blocks) {
                m.put(b.pos().asLong(), b.state());
            }
            wanted = m;
        }
        return wanted;
    }

    private void resetIn(ServerLevel level, BlockPos origin, AABB region) {
        java.util.Map<Long, BlockState> want = wanted();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos rel = new BlockPos.MutableBlockPos();
        for (BlockPos p : BlockPos.betweenClosed((int) Math.floor(region.minX), (int) Math.floor(region.minY), (int) Math.floor(region.minZ),
                (int) Math.ceil(region.maxX) - 1, (int) Math.ceil(region.maxY) - 1, (int) Math.ceil(region.maxZ) - 1)) {
            rel.set(p.getX() - origin.getX(), p.getY() - origin.getY(), p.getZ() - origin.getZ());
            BlockState target = want.getOrDefault(rel.asLong(), air);
            if (level.getBlockState(p) != target) {
                level.setBlock(p.immutable(), target, FLAGS);
            }
        }
        for (Entity e : level.getEntitiesOfClass(Entity.class, region, e -> !(e instanceof Player))) {
            e.discard();
        }
    }
}
