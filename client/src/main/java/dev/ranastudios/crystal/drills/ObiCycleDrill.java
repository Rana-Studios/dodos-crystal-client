package dev.ranastudios.crystal.drills;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Obi Cycle (DESIGN §Presets): obsidian on the spot, a crystal on it, break
 * it; the drill takes the obsidian away and the loop starts again. Score =
 * 100 × min(1, actions per second ÷ 10)^0.6 × accuracy: 10 a second with no
 * misses is 100 (D-75; was D-18, then D-24).
 */
public final class ObiCycleDrill implements Drill {
    static final Setting.ChoiceSetting MODE =
        new Setting.ChoiceSetting("mode", "crystal.drill.obi_cycle.mode", "time", List.of("time", "rounds"));
    static final Setting.IntSetting DURATION =
        new Setting.IntSetting("duration", "crystal.drill.obi_cycle.duration", 30, 10, 120, 5, "s");
    static final Setting.IntSetting ROUNDS =
        new Setting.IntSetting("rounds", "crystal.drill.obi_cycle.rounds", 20, 5, 100, 5, "");

    /**
     * Actions per second that score 100 (D-75, was 13 in D-24): 10 a second
     * with no misses is a perfect run.
     */
    static final double TOP_APS = 10.0;
    /** Below 1 the curve gives normal speeds more room than a straight line (D-75: 0.6, was 0.75). */
    static final double CURVE = 0.6;
    /** The spot: bedrock two blocks in front of the spawn, obsidian goes on top. */
    static final BlockPos SPOT = new BlockPos(0, 0, 2);

    @Override
    public String id() {
        return "obi_cycle";
    }

    @Override
    public Item icon() {
        return Items.OBSIDIAN;
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(MODE, DURATION, ROUNDS);
    }

    @Override
    public DrillRun newRun(JsonObject settings) {
        boolean rounds = "rounds".equals(MODE.read(settings));
        return new Run(rounds, DURATION.read(settings) * 20, ROUNDS.read(settings));
    }

    /** Score from actions per second and accuracy, 0 to 100. Pure: unit-tested. */
    static int score(double actionsPerSecond, double accuracy) {
        double speed = Math.pow(Math.clamp(actionsPerSecond / TOP_APS, 0.0, 1.0), CURVE);
        double s = 100.0 * speed * Math.clamp(accuracy, 0.0, 1.0);
        return (int) Math.round(Math.clamp(s, 0.0, 100.0));
    }

    /** Steps over clicks; a run with no counted clicks (e.g. scripted) counts as accurate. */
    static double accuracy(int steps, int clicks) {
        if (clicks <= 0) {
            return steps > 0 ? 1.0 : 0.0;
        }
        return Math.min(1.0, (double) steps / clicks);
    }

    /** 1 − (standard deviation ÷ mean) of the cycle times, clamped; needs two cycles. */
    static double consistency(List<Integer> cycleTicks) {
        if (cycleTicks.size() < 2) {
            return 1.0;
        }
        double mean = cycleTicks.stream().mapToInt(Integer::intValue).average().orElse(0);
        if (mean <= 0) {
            return 1.0;
        }
        double var = cycleTicks.stream().mapToDouble(t -> (t - mean) * (t - mean)).sum() / cycleTicks.size();
        return Math.clamp(1.0 - Math.sqrt(var) / mean, 0.0, 1.0);
    }

    private enum Next { OBSIDIAN, CRYSTAL, BREAK }

    static final class Run implements DrillRun {
        private final boolean roundsMode;
        private final int durationTicks;
        private final int rounds;
        private final Arena arena;
        private Next next = Next.OBSIDIAN;
        private BlockPos spotAbove = BlockPos.ZERO;
        private UUID crystal;
        private int tick;
        private int steps;
        private int cycles;
        private int lastCycleEnd;
        private int endTick = -1;
        private final List<Integer> cycleTicks = new ArrayList<>();
        private final List<BlockPos> stray = new ArrayList<>();
        /** Slot → the stack it's kept full with: obsidian and crystals, where the world kit has them (D-28). */
        private final java.util.Map<Integer, ItemStack> refills = new java.util.TreeMap<>();
        private double bestRate;

        Run(boolean roundsMode, int durationTicks, int rounds) {
            this.roundsMode = roundsMode;
            this.durationTicks = durationTicks;
            this.rounds = rounds;
            this.arena = new Arena()
                .floor(-4, 4, 0, -3, 6, Blocks.OBSIDIAN.defaultBlockState())
                .set(SPOT.getX(), SPOT.getY(), SPOT.getZ(), Blocks.BEDROCK.defaultBlockState())
                // Facing the spot: south, looking down at it
                .spawn(0.5, 1.0, 0.5, 0.0f, 40.0f);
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
        public void setup(ServerLevel level, ServerPlayer player, BlockPos origin, java.util.Map<Integer, ItemStack> kit) {
            spotAbove = origin.offset(SPOT).above();
            refills.clear();
            if (kit == null) {
                // No world kit: obsidian in slot 1, crystals in slot 2 (D-22)
                player.getInventory().clearContent();
                refills.put(0, new ItemStack(Items.OBSIDIAN, 64));
                refills.put(1, new ItemStack(Items.END_CRYSTAL, 64));
            } else {
                followKit(player, kit);
            }
            refill(player);
            int first = refills.keySet().stream().filter(slot -> slot < 9 && refills.get(slot).is(Items.OBSIDIAN))
                .findFirst().orElse(0);
            DrillManager.select(player, first);
        }

        /** The kit is already in the inventory: keep its own obsidian and crystal slots full (D-28). */
        private void followKit(ServerPlayer player, java.util.Map<Integer, ItemStack> kit) {
            refills.clear();
            kit.forEach((slot, stack) -> {
                if (stack.is(Items.OBSIDIAN) || stack.is(Items.END_CRYSTAL)) {
                    refills.put(slot, stack.copy());
                }
            });
            need(player, Items.OBSIDIAN, 0);
            need(player, Items.END_CRYSTAL, 1);
        }

        @Override
        public void kitLoaded(ServerPlayer player, java.util.Map<Integer, ItemStack> kit) {
            followKit(player, kit);
            refill(player);
        }

        /** A kit without obsidian or crystals still gets them: in the first empty hotbar slot, else {@code fallback}. */
        private void need(ServerPlayer player, net.minecraft.world.item.Item item, int fallback) {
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

        /** Every refill slot back to full, every tick. */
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

        private double cyclesPerSecond() {
            return cycles / seconds();
        }

        @Override
        public boolean tick(ServerLevel level, ServerPlayer player, BlockPos origin, int t) {
            tick = t + 1;
            refill(player);
            for (BlockPos p : stray) {
                if (level.getBlockState(p).is(Blocks.OBSIDIAN)) {
                    level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
            stray.clear();
            if (roundsMode ? cycles >= rounds : tick >= durationTicks) {
                endTick = roundsMode ? lastCycleEnd : durationTicks;
                return true;
            }
            return false;
        }

        @Override
        public void blockChanged(ServerLevel level, BlockPos pos, BlockState state) {
            if (!state.is(Blocks.OBSIDIAN)) {
                return;
            }
            if (pos.equals(spotAbove) && next == Next.OBSIDIAN) {
                steps++;
                next = Next.CRYSTAL;
            } else if (!pos.equals(spotAbove)) {
                // Not in the drill: gone at the end of the tick (the click already counts as a miss)
                stray.add(pos);
            }
        }

        @Override
        public void crystalPlaced(ServerLevel level, EndCrystal c) {
            if (next == Next.CRYSTAL && c.blockPosition().below().equals(spotAbove)) {
                steps++;
                next = Next.BREAK;
                crystal = c.getUUID();
            } else {
                c.discard();
            }
        }

        @Override
        public void crystalBroken(ServerLevel level, EndCrystal c, Entity breaker) {
            if (next != Next.BREAK || !c.getUUID().equals(crystal)) {
                return;
            }
            steps++;
            cycles++;
            cycleTicks.add(tick - lastCycleEnd);
            lastCycleEnd = tick;
            next = Next.OBSIDIAN;
            crystal = null;
            // The blast doesn't break obsidian: the drill takes it away so the next cycle can place it
            level.setBlock(spotAbove, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }

        private int misses() {
            return Math.max(0, DrillClicks.count() - steps);
        }

        private double accuracyNow() {
            return accuracy(steps, DrillClicks.count());
        }

        @Override
        public int score() {
            return ObiCycleDrill.score(steps / seconds(), accuracyNow());
        }

        @Override
        public List<Field> hud(int t) {
            String left = roundsMode
                ? Math.min(cycles, rounds) + "/" + rounds
                : String.format("%.1fs", Math.max(0, durationTicks - t) / 20.0);
            double rate = cyclesPerSecond();
            // A new high only counts once the rate means something
            boolean record = t >= 20 && rate > bestRate + 1e-9;
            if (t >= 20) {
                bestRate = Math.max(bestRate, rate);
            }
            return List.of(
                new Field(roundsMode ? "crystal.hud.rounds" : "crystal.hud.time", left, false),
                new Field("crystal.hud.cycles", Integer.toString(cycles), false),
                new Field("crystal.hud.cps", String.format("%.2f", rate), record),
                new Field("crystal.hud.misses", Integer.toString(misses()), false));
        }

        @Override
        public List<Stat> results() {
            int best = cycleTicks.stream().mapToInt(Integer::intValue).min().orElse(0);
            return List.of(
                new Stat("crystal.stat.cycles", Integer.toString(cycles)),
                new Stat("crystal.stat.cps", String.format("%.2f", cyclesPerSecond())),
                new Stat("crystal.stat.aps", String.format("%.1f", steps / seconds())),
                new Stat("crystal.stat.accuracy", Math.round(accuracyNow() * 100) + "%"),
                new Stat("crystal.stat.misses", Integer.toString(misses())),
                new Stat("crystal.stat.consistency", Math.round(consistency(cycleTicks) * 100) + "%"),
                new Stat("crystal.stat.best_cycle", cycles == 0 ? "-" : (best * 50) + " ms"),
                new Stat("crystal.stat.time", String.format("%.1f s", seconds())));
        }
    }
}
