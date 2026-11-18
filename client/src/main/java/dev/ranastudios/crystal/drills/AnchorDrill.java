package dev.ranastudios.crystal.drills;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Anchor Drill and Safe Anchor (M7 stage 2, D-51). One anchor: place it,
 * charge it (as many charges as the world's rules allow, one is enough), set it
 * off. Anchor Drill: the player stands below a 9-wide, 1-high stone ledge and
 * places on top of it, so the ledge covers their legs; the stone goes down to
 * the bottom of the world, and anchors anywhere but on the ledge are removed.
 * Safe Anchor: a 16 by 16 obsidian platform, the anchor anywhere on it, a
 * glowstone block as cover first; safe when the blast would have done the
 * (protected) player less than a heart after armour. After every blast the
 * area around it is rebuilt at once. Scored on anchors per second, so extra
 * charges only cost time.
 */
public final class AnchorDrill implements Drill {
    /** Anchor Drill: 10 actions a second with no misses scores 100 (3 actions an anchor). */
    static final double TOP_ANCHOR = 10.0 / 3.0;
    /** Safe Anchor: 8 actions a second (4 an anchor). */
    static final double TOP_SAFE = 8.0 / 4.0;
    static final double CURVE = 0.75;
    /** Safe = the blast would have done less than this, after armour: one heart. */
    static final float SAFE_BELOW = 2.0f;
    /** Anchor Drill's ledge: x -4..4, one block high, the row in front of the player (z 2). */
    static final int LEDGE_HALF = 4;
    static final int LEDGE_Z = 2;
    /** Anchor Drill's stone goes down to the bottom of the world (origin y 100, bottom y -64). */
    static final int DEPTH = 164;
    /** Safe Anchor's platform: 16 by 16, x and z -8..7. */
    static final int PLATFORM_MIN = -8;
    static final int PLATFORM_MAX = 7;
    /** How far around a blast the arena is rebuilt (a vanilla anchor is power 5). */
    static final int REPAIR = 7;

    private final boolean safe;
    private final Setting.ChoiceSetting mode;
    private final Setting.IntSetting duration;
    private final Setting.IntSetting rounds;

    private AnchorDrill(boolean safe) {
        this.safe = safe;
        String key = "crystal.drill." + id();
        this.mode = new Setting.ChoiceSetting("mode", key + ".mode", "time", List.of("time", "rounds"));
        this.duration = new Setting.IntSetting("duration", key + ".duration", 30, 10, 120, 5, "s");
        this.rounds = new Setting.IntSetting("rounds", key + ".rounds", 15, 5, 100, 5, "");
    }

    public static AnchorDrill anchor() {
        return new AnchorDrill(false);
    }

    public static AnchorDrill safeAnchor() {
        return new AnchorDrill(true);
    }

    @Override
    public String id() {
        return safe ? "safe_anchor" : "anchor_drill";
    }

    @Override
    public Item icon() {
        return safe ? Items.GLOWSTONE : Items.RESPAWN_ANCHOR;
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(mode, duration, rounds);
    }

    @Override
    public DrillRun newRun(JsonObject settings) {
        return new Run(safe, "rounds".equals(mode.read(settings)), duration.read(settings) * 20, rounds.read(settings));
    }

    /** 0 to 100 from anchors per second, accuracy and (Safe Anchor) the share of safe anchors. Pure: unit-tested. */
    static int score(boolean safe, double anchorsPerSecond, double accuracy, double safeShare) {
        double top = safe ? TOP_SAFE : TOP_ANCHOR;
        double speed = Math.pow(Math.clamp(anchorsPerSecond / top, 0.0, 1.0), CURVE);
        double s = 100.0 * speed * Math.clamp(accuracy, 0.0, 1.0) * (safe ? Math.clamp(safeShare, 0.0, 1.0) : 1.0);
        return (int) Math.round(Math.clamp(s, 0.0, 100.0));
    }

    private enum Next { ANCHOR, CHARGE, DETONATE }

    static final class Run implements DrillRun {
        private final boolean safe;
        private final boolean roundsMode;
        private final int durationTicks;
        private final int rounds;
        private final Arena arena;
        private BlockPos origin = BlockPos.ZERO;
        /** The anchor in play (placed, not yet set off); null = none. */
        private @Nullable BlockPos anchorPos;
        private Next next = Next.ANCHOR;
        private boolean covered;
        private int tick;
        /** Clicks that did something useful: drill steps, plus extra charges and extra cover. */
        private int useful;
        private int anchors;
        private int safeAnchors;
        private float worstHit;
        private int lastAnchorEnd;
        private int endTick = -1;
        private final List<Integer> anchorTicks = new ArrayList<>();
        private final List<BlockPos> stray = new ArrayList<>();
        private final Map<Integer, ItemStack> refills = new TreeMap<>();
        /** A blast this tick: its would-be damage is summed until the tick ends. */
        private boolean blastThisTick;
        private BlockPos blastAt = BlockPos.ZERO;
        private float blastDamage;
        private double bestRate;

        Run(boolean safe, boolean roundsMode, int durationTicks, int rounds) {
            this.safe = safe;
            this.roundsMode = roundsMode;
            this.durationTicks = durationTicks;
            this.rounds = rounds;
            this.arena = safe ? platform() : ledge();
        }

        /** Stone, a ledge in front of the player, stone down to the bottom of the world (D-51). */
        static Arena ledge() {
            Arena a = new Arena().ground();
            for (int y = 0; y >= -DEPTH; y--) {
                a.floor(-LEDGE_HALF, LEDGE_HALF, y, -3, 6, Blocks.STONE.defaultBlockState());
            }
            a.floor(-LEDGE_HALF, LEDGE_HALF, 1, LEDGE_Z, LEDGE_Z, Blocks.STONE.defaultBlockState());
            // Against the ledge, looking at its top
            return a.spawn(0.5, 1.0, 1.5, 0.0f, 10.0f);
        }

        /** 16 by 16 obsidian, the player in the middle (D-51). */
        static Arena platform() {
            return new Arena()
                .floor(PLATFORM_MIN, PLATFORM_MAX, 0, PLATFORM_MIN, PLATFORM_MAX, Blocks.OBSIDIAN.defaultBlockState())
                .spawn(0.5, 1.0, 0.5, 0.0f, 30.0f);
        }

        /** Where an anchor may go: on top of the ledge (Anchor Drill) or anywhere on the platform (Safe Anchor). */
        private boolean allowed(BlockPos pos) {
            int x = pos.getX() - origin.getX(), y = pos.getY() - origin.getY(), z = pos.getZ() - origin.getZ();
            if (safe) {
                return y == 1 && x >= PLATFORM_MIN && x <= PLATFORM_MAX && z >= PLATFORM_MIN && z <= PLATFORM_MAX;
            }
            return y == 2 && z == LEDGE_Z && Math.abs(x) <= LEDGE_HALF;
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
            anchorPos = null;
            refills.clear();
            if (kit == null) {
                // No world kit: anchors in slot 1, glowstone in slot 2 (an anchor in hand sets a charged one off)
                player.getInventory().clearContent();
                refills.put(0, new ItemStack(Items.RESPAWN_ANCHOR, 64));
                refills.put(1, new ItemStack(Items.GLOWSTONE, 64));
            } else {
                followKit(player, kit);
            }
            refill(player);
            int first = refills.keySet().stream().filter(s -> s < 9 && refills.get(s).is(Items.RESPAWN_ANCHOR)).findFirst().orElse(0);
            player.getInventory().setSelectedSlot(first);
        }

        private void followKit(ServerPlayer player, Map<Integer, ItemStack> kit) {
            refills.clear();
            kit.forEach((slot, stack) -> {
                if (stack.is(Items.RESPAWN_ANCHOR) || stack.is(Items.GLOWSTONE)) {
                    refills.put(slot, stack.copy());
                }
            });
            need(player, Items.RESPAWN_ANCHOR, 0);
            need(player, Items.GLOWSTONE, 1);
        }

        @Override
        public void kitLoaded(ServerPlayer player, Map<Integer, ItemStack> kit) {
            followKit(player, kit);
            refill(player);
        }

        private void need(ServerPlayer player, Item item, int fallback) {
            if (refills.values().stream().anyMatch(s -> s.is(item))) {
                return;
            }
            int slot = fallback;
            for (int i = 0; i < 9; i++) {
                if (player.getInventory().getItem(i).isEmpty() && !refills.containsKey(i)) {
                    slot = i;
                    break;
                }
            }
            refills.put(slot, new ItemStack(item, 64));
        }

        private void refill(ServerPlayer player) {
            var inv = player.getInventory();
            refills.forEach((slot, full) -> {
                ItemStack current = inv.getItem(slot);
                if (!ItemStack.isSameItemSameComponents(current, full) || current.getCount() < full.getCount()) {
                    inv.setItem(slot, full.copy());
                }
            });
        }

        private double seconds() {
            int ticks = endTick >= 0 ? endTick : tick;
            return Math.max(1, ticks) / 20.0;
        }

        private double rate() {
            return anchors / seconds();
        }

        @Override
        public boolean tick(ServerLevel level, ServerPlayer player, BlockPos origin, int t) {
            tick = t + 1;
            refill(player);
            // Vanilla anchor blasts start fires; the player is protected, so no flames over their screen either
            player.clearFire();
            for (BlockPos p : stray) {
                BlockState s = level.getBlockState(p);
                if (s.is(Blocks.RESPAWN_ANCHOR) || s.is(Blocks.GLOWSTONE)) {
                    level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
            stray.clear();
            if (blastThisTick) {
                blastThisTick = false;
                finishAnchor(level, origin, blastAt);
            }
            if (roundsMode ? anchors >= rounds : tick >= durationTicks) {
                endTick = roundsMode ? lastAnchorEnd : durationTicks;
                return true;
            }
            return false;
        }

        /** The anchor on the spot went off: count it, judge it (Safe Anchor), rebuild the arena. */
        private void finishAnchor(ServerLevel level, BlockPos origin, BlockPos at) {
            anchors++;
            anchorTicks.add(tick - lastAnchorEnd);
            lastAnchorEnd = tick;
            if (safe) {
                worstHit = Math.max(worstHit, blastDamage);
                if (blastDamage < SAFE_BELOW) {
                    safeAnchors++;
                }
            }
            blastDamage = 0.0f;
            covered = false;
            next = Next.ANCHOR;
            anchorPos = null;
            // The blast broke stone (or in Delve the obsidian under it), glowstone and the ledge, and may
            // have lit fires and dropped blocks: everything around it goes back at once
            arena.resetAround(level, origin, at, REPAIR);
        }

        @Override
        public void blockChanged(ServerLevel level, BlockPos pos, BlockState state) {
            if (state.is(Blocks.RESPAWN_ANCHOR)) {
                if (pos.equals(anchorPos)) {
                    // Its own state changing (vanilla charging): nothing new
                    return;
                }
                if (next == Next.ANCHOR && anchorPos == null && allowed(pos)) {
                    anchorPos = pos;
                    next = Next.CHARGE;
                    useful++;
                } else {
                    // Off the ledge (or the platform), or a second one while one is in play
                    stray.add(pos);
                }
            } else if (state.is(Blocks.GLOWSTONE)) {
                // Cover: Safe Anchor only, between placing the anchor and setting it off
                if (safe && next != Next.ANCHOR) {
                    useful++;
                    covered = true;
                } else {
                    stray.add(pos);
                }
            }
        }

        @Override
        public void anchorCharged(ServerLevel level, BlockPos pos) {
            if (anchorPos == null || !pos.equals(anchorPos)) {
                return;
            }
            // The first charge is a step; more are allowed (the world's rules) and only cost time
            useful++;
            if (next == Next.CHARGE) {
                next = Next.DETONATE;
            }
        }

        @Override
        public void anchorDetonated(ServerLevel level, BlockPos pos) {
            if (anchorPos == null || !pos.equals(anchorPos) || next != Next.DETONATE) {
                return;
            }
            useful++;
            blastThisTick = true;
            blastAt = pos;
            blastDamage = 0.0f;
        }

        @Override
        public void damageBlocked(float wouldTake) {
            if (blastThisTick) {
                blastDamage += wouldTake;
            }
        }

        private int misses() {
            return Math.max(0, DrillClicks.count() - useful);
        }

        private double accuracyNow() {
            return ObiCycleDrill.accuracy(useful, DrillClicks.count());
        }

        private double safeShare() {
            return anchors == 0 ? 0.0 : (double) safeAnchors / anchors;
        }

        @Override
        public int score() {
            return AnchorDrill.score(safe, rate(), accuracyNow(), safeShare());
        }

        @Override
        public List<Field> hud(int t) {
            String left = roundsMode
                ? Math.min(anchors, rounds) + "/" + rounds
                : String.format(Locale.ROOT, "%.1fs", Math.max(0, durationTicks - t) / 20.0);
            double rate = rate();
            boolean record = t >= 20 && rate > bestRate + 1e-9;
            if (t >= 20) {
                bestRate = Math.max(bestRate, rate);
            }
            Field third = safe
                ? new Field("crystal.hud.safe", anchors == 0 ? "-" : Math.round(safeShare() * 100) + "%", false)
                : new Field("crystal.hud.aps_anchor", String.format(Locale.ROOT, "%.2f", rate), record);
            return List.of(
                new Field(roundsMode ? "crystal.hud.rounds" : "crystal.hud.time", left, false),
                new Field("crystal.hud.anchors", Integer.toString(anchors), false),
                third,
                new Field("crystal.hud.misses", Integer.toString(misses()), false));
        }

        @Override
        public List<Stat> results() {
            int best = anchorTicks.stream().mapToInt(Integer::intValue).min().orElse(0);
            List<Stat> out = new ArrayList<>();
            out.add(new Stat("crystal.stat.anchors", Integer.toString(anchors)));
            out.add(new Stat("crystal.stat.anchors_per_s", String.format(Locale.ROOT, "%.2f", rate())));
            if (safe) {
                out.add(new Stat("crystal.stat.safe", anchors == 0 ? "-" : Math.round(safeShare() * 100) + "%"));
                out.add(new Stat("crystal.stat.worst_hit", anchors == 0 ? "-" : String.format(Locale.ROOT, "%.1f hearts", worstHit / 2.0f)));
            }
            out.add(new Stat("crystal.stat.accuracy", Math.round(accuracyNow() * 100) + "%"));
            out.add(new Stat("crystal.stat.misses", Integer.toString(misses())));
            if (!safe) {
                out.add(new Stat("crystal.stat.consistency", Math.round(ObiCycleDrill.consistency(anchorTicks) * 100) + "%"));
                out.add(new Stat("crystal.stat.best_anchor", anchors == 0 ? "-" : (best * 50) + " ms"));
            }
            out.add(new Stat("crystal.stat.time", String.format(Locale.ROOT, "%.1f s", seconds())));
            return out;
        }

        // For the self test
        int anchorsForTest() {
            return anchors;
        }

        float worstHitForTest() {
            return worstHit;
        }

        boolean coveredForTest() {
            return covered;
        }
    }
}
