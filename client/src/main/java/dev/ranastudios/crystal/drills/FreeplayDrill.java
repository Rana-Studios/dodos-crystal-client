package dev.ranastudios.crystal.drills;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * Freeplay (M7, D-48, D-49): a still dummy in the Tier Test kit, three blocks
 * in front of the player on a 15 by 15 obsidian floor. No score and no end, so
 * no countdown either: live numbers only, restart or leave from the Esc menu.
 * Dead, the dummy comes back on its spot two seconds later with its totems.
 */
public final class FreeplayDrill implements Drill {
    static final Setting.BoolSetting INFINITE =
        new Setting.BoolSetting("infinite_totems", "crystal.drill.freeplay.infinite_totems", true);
    static final Setting.IntSetting TOTEMS =
        new Setting.IntSetting("totems", "crystal.drill.freeplay.totems", 14, 0, 64, 1, "");

    /** Where the dummy stands, relative to the origin: three blocks in front of the player. */
    static final Vec3 DUMMY = new Vec3(0.5, 1.0, 2.5);
    /** Death animation, then gone: back two seconds after dying. */
    static final int RESPAWN_TICKS = 40;

    private static volatile @Nullable Run current;

    @Override
    public String id() {
        return "freeplay";
    }

    @Override
    public Item icon() {
        return Items.ARMOR_STAND;
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(INFINITE, TOTEMS);
    }

    @Override
    public DrillRun newRun(JsonObject settings) {
        return new Run(INFINITE.read(settings) ? -1 : TOTEMS.read(settings));
    }

    /** The running Freeplay's dummy, for the self test; server thread. */
    public static @Nullable Dummy dummy() {
        Run r = current;
        return r == null ? null : r.dummy;
    }

    /** The last kill's time in seconds, -1 = none yet; for the self test. */
    public static float lastKill() {
        Run r = current;
        return r == null ? -1.0f : r.lastKill;
    }

    static final class Run implements DrillRun {
        private final int totems;
        private final Arena arena = new Arena()
            .floor(-7, 7, 0, -7, 7, Blocks.OBSIDIAN.defaultBlockState())
            .spawn(0.5, 1.0, -0.5, 0.0f);
        private @Nullable Dummy dummy;
        private int deadTicks;
        private int pops;
        private float lastKill = -1.0f;

        Run(int totems) {
            this.totems = totems;
        }

        @Override
        public Arena arena() {
            return arena;
        }

        @Override
        public boolean countdown() {
            return false;
        }

        @Override
        public boolean protectsPlayer() {
            return true;
        }

        @Override
        public void setup(ServerLevel level, ServerPlayer player, BlockPos origin, java.util.@Nullable Map<Integer, net.minecraft.world.item.ItemStack> kit) {
            current = this;
            spawnDummy(level, origin);
        }

        private void spawnDummy(ServerLevel level, BlockPos origin) {
            if (dummy != null) {
                dummy.despawn();
            }
            dummy = Dummy.spawn(level, DUMMY.add(Vec3.atLowerCornerOf(origin)), 180.0f, totems);
            deadTicks = 0;
        }

        @Override
        public void stop(ServerLevel level) {
            if (dummy != null) {
                dummy.despawn();
                dummy = null;
            }
            if (current == this) {
                current = null;
            }
        }

        @Override
        public boolean tick(ServerLevel level, ServerPlayer player, BlockPos origin, int tick) {
            Dummy d = dummy;
            if (d == null || d.isRemoved() && !d.isDeadOrDying()) {
                // Gone some other way (fell out of the world): a fresh one
                spawnDummy(level, origin);
                return false;
            }
            if (d.isDeadOrDying()) {
                if (deadTicks++ == 0) {
                    lastKill = d.killSeconds();
                }
                if (deadTicks >= RESPAWN_TICKS) {
                    pops += d.pops();
                    spawnDummy(level, origin);
                }
                return false;
            }
            if (d.getY() < origin.getY() - 20) {
                pops += d.pops();
                spawnDummy(level, origin);
                return false;
            }
            d.follow(player);
            return false;
        }

        @Override
        public int score() {
            return 0;
        }

        @Override
        public List<Field> hud(int tick) {
            Dummy d = dummy;
            float dps = d == null ? -1.0f : d.damagePerSecond();
            int allPops = pops + (d == null ? 0 : d.pops());
            float health = d == null || d.isDeadOrDying() ? 0.0f : d.getHealth() + d.getAbsorptionAmount();
            return List.of(
                new Field("crystal.hud.dps", dps < 0 ? "-" : String.format(Locale.ROOT, "%.1f", dps), false),
                new Field("crystal.hud.pops", Integer.toString(allPops), false),
                new Field("crystal.hud.kill_time", lastKill < 0 ? "-" : String.format(Locale.ROOT, "%.1f s", lastKill), false),
                new Field("crystal.hud.dummy_health", String.format(Locale.ROOT, "%.1f", health), false));
        }

        @Override
        public List<Stat> results() {
            return List.of();
        }
    }
}
