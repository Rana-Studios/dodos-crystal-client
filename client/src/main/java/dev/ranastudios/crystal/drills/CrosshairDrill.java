package dev.ranastudios.crystal.drills;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Crosshair Placement (D-77), in Refill's place. The player stands frozen on a
 * quartz platform facing a polished blackstone wall, with an empty inventory;
 * rings appear on the wall, one every interval, each gone after 1.5 s. Every
 * fresh click of any mouse key is a shot where the crosshair is: inside a ring
 * is a hit. Nothing is placed or broken.
 * Rings start 1 block across and shrink as the player hits faster, growing back
 * on timeouts and misses. Score = 85 × accuracy × efficiency + a size bonus up to 15.
 * The same in both rulesets.
 */
public final class CrosshairDrill implements Drill {
    static final Setting.ChoiceSetting MODE =
        new Setting.ChoiceSetting("mode", "crystal.drill.crosshair_placement.mode", "time", List.of("time", "targets"));
    static final Setting.IntSetting DURATION =
        new Setting.IntSetting("duration", "crystal.drill.crosshair_placement.duration", 30, 10, 120, 5, "s");
    static final Setting.IntSetting TARGETS =
        new Setting.IntSetting("targets", "crystal.drill.crosshair_placement.targets", 50, 10, 200, 10, "");
    static final Setting.IntSetting INTERVAL =
        new Setting.IntSetting("interval", "crystal.drill.crosshair_placement.interval", 500, 200, 2000, 100, "ms");

    /** Target size (across, in blocks): the start and the smallest. */
    static final float MAX_SIZE = 1.0f;
    static final float MIN_SIZE = 0.25f;
    /** Each hit: × 0.90 when instant, up to × 1.00 at the last moment. */
    static final float SHRINK = 0.90f;
    /** Each timeout or shot off every ring. */
    static final float GROW = 1.12f;
    /** Accuracy and efficiency give up to this much; small targets add up to the rest (D-77). */
    static final double BASE = 85.0;
    static final double SIZE_BONUS = 15.0;
    /** Vanilla's block reach is 4.5: every point of a ring stays a little inside it. */
    static final double REACH = 4.4;

    /** The wall: x -3..3, y 1..5 (from the player's feet up), its face toward the player at z 3. */
    static final int WALL_HALF = 3;
    static final int WALL_BOTTOM = 1;
    static final int WALL_TOP = 5;
    static final int WALL_Z = 3;

    @Override
    public String id() {
        return "crosshair_placement";
    }

    @Override
    public Item icon() {
        return Items.TARGET;
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(MODE, DURATION, TARGETS, INTERVAL);
    }

    @Override
    public DrillRun newRun(JsonObject settings) {
        return new Run("targets".equals(MODE.read(settings)), DURATION.read(settings) * 20, TARGETS.read(settings),
            Math.max(1, Math.round(INTERVAL.read(settings) / 50f)));
    }

    /**
     * 0 to 100. Accuracy = hits ÷ targets shown, efficiency = hits ÷ clicks (every fresh click
     * of any mouse key); the size bonus from the average size of the targets hit. Pure: no game state.
     */
    static int score(int hits, int timedOut, int clicks, double averageSize) {
        if (hits <= 0) {
            return 0;
        }
        double accuracy = (double) hits / (hits + timedOut);
        double efficiency = Math.min(1.0, (double) hits / Math.max(hits, clicks));
        double s = BASE * accuracy * efficiency + SIZE_BONUS * sizeBonus(averageSize);
        return (int) Math.round(Math.clamp(s, 0.0, 100.0));
    }

    /** 0 at 1 block, 1 at the smallest size (0.25 block), a straight line between. */
    static double sizeBonus(double averageSize) {
        return (MAX_SIZE - Math.clamp(averageSize, MIN_SIZE, MAX_SIZE)) / (MAX_SIZE - MIN_SIZE);
    }

    static final class Run implements DrillRun {
        private final boolean targetsMode;
        private final int durationTicks;
        private final int targetCount;
        private final int interval;
        private final Arena arena;
        private final RandomSource random = RandomSource.create();
        private final List<CrosshairTargets.Target> up = new ArrayList<>();
        private BlockPos origin = BlockPos.ZERO;
        private Vec3 eye = Vec3.ZERO;
        private Vec3 stand = Vec3.ZERO;
        private float size = MAX_SIZE;
        private int tick;
        private int nextId;
        private int spawned;
        private int hits;
        private int timedOut;
        private int misses;
        private int clicks;
        private double sizeSum;
        private float smallest = MAX_SIZE;
        private int hitTicks;
        private int endTick = -1;

        Run(boolean targetsMode, int durationTicks, int targetCount, int interval) {
            this.targetsMode = targetsMode;
            this.durationTicks = durationTicks;
            this.targetCount = targetCount;
            this.interval = interval;
            this.arena = new Arena()
                .floor(-1, 1, 0, -1, 1, Blocks.SMOOTH_QUARTZ.defaultBlockState());
            for (int y = WALL_BOTTOM; y <= WALL_TOP; y++) {
                arena.floor(-WALL_HALF, WALL_HALF, y, WALL_Z, WALL_Z, Blocks.POLISHED_BLACKSTONE.defaultBlockState());
            }
            // Facing the wall (south), looking at its middle
            arena.spawn(0.5, 1.0, 0.5, 0.0f, -18.0f);
        }

        @Override
        public Arena arena() {
            return arena;
        }

        @Override
        public boolean protectsPlayer() {
            return true;
        }

        @Override
        public void setup(ServerLevel level, ServerPlayer player, BlockPos origin, @Nullable Map<Integer, ItemStack> kit) {
            this.origin = origin;
            stand = arena.spawn().add(Vec3.atLowerCornerOf(origin));
            eye = stand.add(0, player.getEyeHeight(net.minecraft.world.entity.Pose.STANDING), 0);
            // Nothing in hand, nothing to place: the kit isn't used here (D-77)
            player.getInventory().clearContent();
            DrillManager.select(player, 0);
            CrosshairTargets.freeze(true);
            publish();
        }

        @Override
        public void kitLoaded(ServerPlayer player, Map<Integer, ItemStack> kit) {
            player.getInventory().clearContent();
        }

        @Override
        public void start(ServerLevel level, ServerPlayer player, BlockPos origin) {
            CrosshairTargets.clearShots();
        }

        @Override
        public void stop(ServerLevel level) {
            CrosshairTargets.freeze(false);
        }

        private int shown() {
            return hits + timedOut;
        }

        private double seconds() {
            int ticks = endTick >= 0 ? endTick : tick;
            return Math.max(1, ticks) / 20.0;
        }

        @Override
        public boolean tick(ServerLevel level, ServerPlayer player, BlockPos origin, int t) {
            tick = t;
            for (CrosshairTargets.Shot shot; (shot = CrosshairTargets.nextShot()) != null; ) {
                shoot(shot);
            }
            // Frozen: the keys do nothing on the client; this only catches what slips through (a push)
            if (player.position().distanceToSqr(stand) > 0.04) {
                player.teleportTo(level, stand.x, stand.y, stand.z, java.util.Set.of(), player.getYRot(), player.getXRot(), false);
                player.setDeltaMovement(Vec3.ZERO);
            }
            // Timeouts
            for (var it = up.iterator(); it.hasNext(); ) {
                CrosshairTargets.Target g = it.next();
                if (t - g.born() >= CrosshairTargets.LIFE_TICKS) {
                    it.remove();
                    timedOut++;
                    size = Math.min(MAX_SIZE, size * GROW);
                    CrosshairTargets.event(new CrosshairTargets.Event(CrosshairTargets.Kind.TIMEOUT, g.x(), g.y(), g.z(), g.radius()));
                }
            }
            boolean over = targetsMode ? shown() >= targetCount : t >= durationTicks;
            if (over) {
                endTick = t;
                up.clear();
                publish();
                return true;
            }
            if (t % interval == 0 && (!targetsMode || spawned < targetCount)) {
                spawn();
            }
            publish();
            return false;
        }

        /** A new ring on a wall block with none, wholly within reach, at a random spot on that block's face. */
        private void spawn() {
            float r = size / 2f;
            for (int attempt = 0; attempt < 40; attempt++) {
                int bx = -WALL_HALF + random.nextInt(2 * WALL_HALF + 1);
                int by = WALL_BOTTOM + random.nextInt(WALL_TOP - WALL_BOTTOM + 1);
                double x0 = origin.getX() + bx, y0 = origin.getY() + by;
                boolean taken = false;
                for (CrosshairTargets.Target g : up) {
                    if (Math.floor(g.x()) == x0 && Math.floor(g.y()) == y0) {
                        taken = true;
                        break;
                    }
                }
                if (taken) {
                    continue;
                }
                double cx = x0 + r + random.nextDouble() * (1.0 - 2 * r);
                double cy = y0 + r + random.nextDouble() * (1.0 - 2 * r);
                double cz = origin.getZ() + WALL_Z;
                if (eye.distanceTo(new Vec3(cx, cy, cz)) + r > REACH) {
                    continue;
                }
                up.add(new CrosshairTargets.Target(nextId++, cx, cy, cz, r, tick));
                spawned++;
                return;
            }
        }

        private void publish() {
            CrosshairTargets.publish(new CrosshairTargets.Snapshot(List.copyOf(up), tick, System.nanoTime()));
        }

        /** One click: a hit when its point is on the wall's face inside a ring (the nearest, if two). */
        private void shoot(CrosshairTargets.Shot shot) {
            clicks++;
            Vec3 at = shot.at();
            CrosshairTargets.Target target = null;
            if (at != null && shot.face() == Direction.NORTH && shot.block() != null && shot.block().getZ() == origin.getZ() + WALL_Z) {
                double best = Double.MAX_VALUE;
                for (CrosshairTargets.Target g : up) {
                    double dx = at.x - g.x(), dy = at.y - g.y();
                    double d2 = dx * dx + dy * dy;
                    if (d2 <= (double) g.radius() * g.radius() && d2 < best) {
                        best = d2;
                        target = g;
                    }
                }
            }
            if (target != null) {
                up.remove(target);
                hits++;
                int age = tick - target.born();
                hitTicks += age;
                float across = target.radius() * 2f;
                sizeSum += across;
                smallest = Math.min(smallest, across);
                // Faster hits shrink the next targets more
                float shrink = SHRINK + (1f - SHRINK) * Math.min(1f, (float) age / CrosshairTargets.LIFE_TICKS);
                size = Math.max(MIN_SIZE, size * shrink);
                CrosshairTargets.event(new CrosshairTargets.Event(CrosshairTargets.Kind.HIT, target.x(), target.y(), target.z(), target.radius()));
            } else {
                misses++;
                size = Math.min(MAX_SIZE, size * GROW);
                CrosshairTargets.event(at != null
                    ? new CrosshairTargets.Event(CrosshairTargets.Kind.MISS, at.x, at.y, at.z, 0f)
                    : new CrosshairTargets.Event(CrosshairTargets.Kind.MISS, Double.NaN, Double.NaN, Double.NaN, 0f));
            }
        }

        private int clicks() {
            return clicks;
        }

        private double accuracy() {
            return shown() == 0 ? 0.0 : (double) hits / shown();
        }

        private double efficiency() {
            return clicks() == 0 ? 0.0 : Math.min(1.0, (double) hits / clicks());
        }

        @Override
        public int score() {
            return CrosshairDrill.score(hits, timedOut, clicks, hits == 0 ? MAX_SIZE : sizeSum / hits);
        }

        private static String percent(double v) {
            return Math.round(v * 100) + "%";
        }

        private static String blocks(float v) {
            return String.format(Locale.ROOT, "%.2f", v);
        }

        @Override
        public List<Field> hud(int t) {
            String left = targetsMode
                ? Math.min(shown(), targetCount) + "/" + targetCount
                : String.format(Locale.ROOT, "%.1fs", Math.max(0, durationTicks - t) / 20.0);
            return List.of(
                new Field(targetsMode ? "crystal.hud.targets" : "crystal.hud.time", left, false),
                new Field("crystal.hud.target_accuracy", shown() == 0 ? "-" : percent(accuracy()), false),
                new Field("crystal.hud.efficiency", clicks() == 0 ? "-" : percent(efficiency()), false),
                new Field("crystal.hud.target_size", blocks(size), false));
        }

        @Override
        public List<Stat> results() {
            return List.of(
                new Stat("crystal.stat.hits", Integer.toString(hits)),
                new Stat("crystal.stat.timed_out", Integer.toString(timedOut)),
                new Stat("crystal.stat.misses", Integer.toString(misses)),
                new Stat("crystal.stat.clicks", Integer.toString(clicks())),
                new Stat("crystal.stat.accuracy", shown() == 0 ? "-" : percent(accuracy())),
                new Stat("crystal.stat.efficiency", clicks() == 0 ? "-" : percent(efficiency())),
                new Stat("crystal.stat.average_size", hits == 0 ? "-" : blocks((float) (sizeSum / hits)) + " blocks"),
                new Stat("crystal.stat.smallest_size", hits == 0 ? "-" : blocks(smallest) + " blocks"),
                new Stat("crystal.stat.average_hit", hits == 0 ? "-" : Math.round(hitTicks * 50.0 / hits) + " ms"),
                new Stat("crystal.stat.time", String.format(Locale.ROOT, "%.1f s", seconds())));
        }
    }
}
