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
 * Every anchor takes the whole arena down exactly one layer, keeping its shape:
 * the floor one block lower, the ledge still one block above it (D-51).
 * Safe Anchor: a 32 by 32 obsidian platform; any block anywhere, at any time,
 * and as many anchors at once as the player likes (D-78); an anchor is safe
 * when its blast would have done the (protected) player less than a heart after
 * armour, whatever covered it. After every blast the area around it is rebuilt
 * at once, the player's own blocks included. Scored on anchors per second, so
 * extra charges only cost time.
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
    /** Safe Anchor's platform: 32 by 32, x and z -16..15 (D-78; 16 by 16 before). */
    static final int PLATFORM_MIN = -16;
    static final int PLATFORM_MAX = 15;
    /** How far around a blast the arena is rebuilt (a vanilla anchor is power 5). */
    static final int REPAIR = 7;
    /** Anchor Drill: after this many layers the whole arena and the player go back up as many, unnoticed. */
    static final int REBASE = 100;
    /** Below the floor, how deep a blast can reach (power 5 from the ledge top): reshaped every time. */
    static final int BLAST_DEPTH = 8;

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
        /** Anchor Drill: the anchor in play (placed, not yet set off); null = none. */
        private @Nullable BlockPos anchorPos;
        /** Safe Anchor: every anchor in play, and whether it has been charged (D-78). */
        private final Map<BlockPos, Boolean> safeAnchors = new java.util.HashMap<>();
        /** Safe Anchor: the rebuild after a blast is putting blocks back; those aren't the player's. */
        private boolean rebuilding;
        /** Anchor Drill: layers the arena has gone down (0 at the start, back by REBASE at each rebase). */
        private int sunk;
        private Next next = Next.ANCHOR;
        private boolean covered;
        private int tick;
        /** Clicks that did something useful: drill steps, plus extra charges and extra cover. */
        private int useful;
        private int anchors;
        private int safeCount;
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

        /** 32 by 32 obsidian, the player in the middle (D-51, D-78). */
        static Arena platform() {
            return new Arena()
                .floor(PLATFORM_MIN, PLATFORM_MAX, 0, PLATFORM_MIN, PLATFORM_MAX, Blocks.OBSIDIAN.defaultBlockState())
                .spawn(0.5, 1.0, 0.5, 0.0f, 30.0f);
        }

        /** Anchor Drill: an anchor may only go on top of the ledge. Safe Anchor takes anchors anywhere (D-78). */
        private boolean allowed(BlockPos pos) {
            int x = pos.getX() - origin.getX(), y = pos.getY() - origin.getY(), z = pos.getZ() - origin.getZ();
            return y == 2 - sunk && z == LEDGE_Z && Math.abs(x) <= LEDGE_HALF;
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
            safeAnchors.clear();
            sunk = 0;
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
            DrillManager.select(player, first);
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
                finishAnchor(level, player, origin, blastAt);
            }
            if (roundsMode ? anchors >= rounds : tick >= durationTicks) {
                endTick = roundsMode ? lastAnchorEnd : durationTicks;
                return true;
            }
            return false;
        }

        /** The anchor on the spot went off: count it, judge it (Safe Anchor), rebuild the arena. */
        private void finishAnchor(ServerLevel level, ServerPlayer player, BlockPos origin, BlockPos at) {
            anchors++;
            anchorTicks.add(tick - lastAnchorEnd);
            lastAnchorEnd = tick;
            if (safe) {
                worstHit = Math.max(worstHit, blastDamage);
                if (blastDamage < SAFE_BELOW) {
                    safeCount++;
                }
            }
            blastDamage = 0.0f;
            covered = false;
            next = Next.ANCHOR;
            anchorPos = null;
            if (safe) {
                // The blast broke glowstone (and in Delve obsidian under it), may have lit fires and
                // dropped blocks: everything around it goes back at once, the player's blocks too (D-78)
                safeAnchors.remove(at);
                rebuilding = true;
                try {
                    arena.resetAround(level, origin, at, REPAIR);
                } finally {
                    rebuilding = false;
                }
                // Anchors the rebuild cleared away are out of play
                safeAnchors.keySet().removeIf(p -> !level.getBlockState(p).is(Blocks.RESPAWN_ANCHOR));
            } else {
                sink(level, player, origin);
            }
        }

        /**
         * Anchor Drill: the whole arena one layer down, its shape kept exactly, whatever
         * the blast really broke. The player drops with the floor.
         */
        private void sink(ServerLevel level, ServerPlayer player, BlockPos origin) {
            sunk++;
            if (sunk >= REBASE) {
                rebase(level, player, origin);
                return;
            }
            shape(level, origin, -sunk - BLAST_DEPTH, -sunk + 1 + 14);
        }

        /**
         * Rows {@code fromY..toY} (relative) of the column set to the arena at the current
         * depth: stone up to the floor, the ledge one above it, air above that.
         */
        private void shape(ServerLevel level, BlockPos origin, int fromY, int toY) {
            int floor = -sunk;
            BlockState stone = Blocks.STONE.defaultBlockState(), air = Blocks.AIR.defaultBlockState();
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            for (int x = -LEDGE_HALF; x <= LEDGE_HALF; x++) {
                for (int z = -3; z <= 6; z++) {
                    for (int y = fromY; y <= toY; y++) {
                        boolean solid = y <= floor || (y == floor + 1 && z == LEDGE_Z);
                        BlockState want = solid ? stone : air;
                        p.set(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
                        if (level.getBlockState(p) != want) {
                            level.setBlock(p.immutable(), want, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
                        }
                    }
                }
            }
            var box = new net.minecraft.world.phys.AABB(
                origin.getX() - LEDGE_HALF - 2, origin.getY() + fromY, origin.getZ() - 5,
                origin.getX() + LEDGE_HALF + 3, origin.getY() + toY + 1, origin.getZ() + 9);
            for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.Entity.class, box,
                    e -> !(e instanceof net.minecraft.world.entity.player.Player))) {
                e.discard();
            }
        }

        /**
         * After REBASE layers: the arena goes back up REBASE layers and the player with it,
         * the same blocks around them, so the stone never runs out (the world's bottom is
         * 164 below the start).
         */
        private void rebase(ServerLevel level, ServerPlayer player, BlockPos origin) {
            int old = sunk;
            sunk -= REBASE;
            shape(level, origin, -old - BLAST_DEPTH, 2 + 14);
            player.teleportTo(level, player.getX(), player.getY() + REBASE, player.getZ(),
                java.util.Set.of(), player.getYRot(), player.getXRot(), false);
        }

        /** Anchor Drill: layers gone down since the start or the last rebase; for the self test. */
        int sunkForTest() {
            return sunk;
        }

        @Override
        public void blockChanged(ServerLevel level, BlockPos pos, BlockState state) {
            if (safe) {
                safeBlockChanged(pos, state);
                return;
            }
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
                    // Off the ledge, or a second one while one is in play
                    stray.add(pos);
                }
            } else if (state.is(Blocks.GLOWSTONE)) {
                // No cover in Anchor Drill
                stray.add(pos);
            }
        }

        /**
         * Safe Anchor (D-78): nothing is removed. A new anchor is in play; any other block the
         * player puts down is useful, never a miss. Blasts (air), their fires and the rebuild
         * aren't the player's.
         */
        private void safeBlockChanged(BlockPos pos, BlockState state) {
            if (!state.is(Blocks.RESPAWN_ANCHOR)) {
                // Mined, or replaced: no longer in play
                safeAnchors.remove(pos);
            }
            if (rebuilding || state.isAir() || state.is(net.minecraft.tags.BlockTags.FIRE)) {
                return;
            }
            if (state.is(Blocks.RESPAWN_ANCHOR)) {
                if (safeAnchors.containsKey(pos)) {
                    // Its own state changing (charging): counted in anchorCharged
                    return;
                }
                safeAnchors.put(pos.immutable(), false);
                useful++;
                return;
            }
            useful++;
            if (state.is(Blocks.GLOWSTONE)) {
                covered = true;
            }
        }

        @Override
        public void anchorCharged(ServerLevel level, BlockPos pos) {
            if (safe) {
                // Every charge is useful; the first one readies the anchor
                if (safeAnchors.containsKey(pos)) {
                    useful++;
                    safeAnchors.put(pos, true);
                }
                return;
            }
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
            if (safe) {
                if (Boolean.TRUE.equals(safeAnchors.get(pos))) {
                    useful++;
                    blastThisTick = true;
                    blastAt = pos;
                    blastDamage = 0.0f;
                }
                return;
            }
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
            return anchors == 0 ? 0.0 : (double) safeCount / anchors;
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
