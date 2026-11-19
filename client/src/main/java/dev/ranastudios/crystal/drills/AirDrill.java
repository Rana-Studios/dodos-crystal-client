package dev.ranastudios.crystal.drills;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * D-Tap and Hit-Crystal (M7 stage 3, D-53), on endless flat mushroom fields
 * with the infinite-totem dummy, which stays wherever it lands (the player
 * follows it). A try starts when the player's hit sends the dummy up and ends
 * when it lands. D-Tap: two crystals on the same obsidian hit it before it
 * lands, else a miss. Hit-Crystal: every crystal that hits it while it's in
 * the air counts; a try with at least one is a combo. The player is protected
 * from their own crystals. Obsidian and blast holes stay until the player is
 * 16 blocks away, then the ground there goes back to plain mycelium.
 */
public final class AirDrill implements Drill {
    /** D-Tap: one every two seconds, with no misses, scores 100 (Edo). */
    static final double TOP_TAPS = 0.5;
    /** Hit-Crystal: one crystal hitting the airborne dummy a second scores 100 (Edo). */
    static final double TOP_AIR_CRYSTALS = 1.0;
    static final double CURVE = 0.75;
    /** Changed ground goes back once the player is this far away (horizontally). */
    static final double CLEAN_DISTANCE = 16.0;
    /** A hit that hasn't lifted the dummy within this many ticks didn't send it up. */
    static final int LIFT_TICKS = 6;

    private final boolean dtap;
    private final Setting.ChoiceSetting mode;
    private final Setting.IntSetting duration;
    private final Setting.IntSetting rounds;

    private AirDrill(boolean dtap) {
        this.dtap = dtap;
        String key = "crystal.drill." + id();
        this.mode = new Setting.ChoiceSetting("mode", key + ".mode", "time", List.of("time", "rounds"));
        this.duration = new Setting.IntSetting("duration", key + ".duration", 30, 10, 120, 5, "s");
        this.rounds = new Setting.IntSetting("rounds", key + ".rounds", 10, 5, 100, 5, "");
    }

    public static AirDrill dTap() {
        return new AirDrill(true);
    }

    public static AirDrill hitCrystal() {
        return new AirDrill(false);
    }

    @Override
    public String id() {
        return dtap ? "d_tap" : "hit_crystal";
    }

    @Override
    public Item icon() {
        return dtap ? Items.END_CRYSTAL : Items.NETHERITE_SWORD;
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(mode, duration, rounds);
    }

    @Override
    public DrillRun newRun(JsonObject settings) {
        return new Run(dtap, "rounds".equals(mode.read(settings)), duration.read(settings) * 20, rounds.read(settings));
    }

    /** D-Tap: 0 to 100 from D-Taps per second and the share of tries that were D-Taps. Pure: unit-tested. */
    static int dTapScore(double tapsPerSecond, int taps, int misses) {
        if (taps <= 0) {
            return 0;
        }
        double speed = Math.pow(Math.clamp(tapsPerSecond / TOP_TAPS, 0.0, 1.0), CURVE);
        double accuracy = (double) taps / (taps + Math.max(0, misses));
        return (int) Math.round(Math.clamp(100.0 * speed * accuracy, 0.0, 100.0));
    }

    /** Hit-Crystal: 0 to 100 from crystals hitting the airborne dummy per second. Pure: unit-tested. */
    static int hitCrystalScore(double airCrystalsPerSecond) {
        double speed = Math.pow(Math.clamp(airCrystalsPerSecond / TOP_AIR_CRYSTALS, 0.0, 1.0), CURVE);
        return (int) Math.round(Math.clamp(100.0 * speed, 0.0, 100.0));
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

    private enum Air { IDLE, LIFTING, AIRBORNE }

    private record Pending(BlockPos base, int hitsBefore) {}

    static final class Run implements DrillRun {
        private final boolean dtap;
        private final boolean roundsMode;
        private final int durationTicks;
        private final int rounds;
        private final Arena arena = FreeplayDrill.ground();
        private BlockPos origin = BlockPos.ZERO;
        private @Nullable Dummy dummy;
        /** Ground changed during the run, put back once the player is far enough away. */
        private final Set<BlockPos> changed = new HashSet<>();
        private boolean cleaning;
        /** Crystals broken this tick, judged once their blasts are done. */
        private final List<Pending> pending = new ArrayList<>();
        private Air air = Air.IDLE;
        private int liftTick;
        private int seenMelee;
        /** This try: crystals that hit it, by the block they stood on. */
        private final Map<BlockPos, Integer> tryHits = new HashMap<>();
        private int tryCrystals;
        private boolean tryTapped;
        private int tick;
        private int endTick = -1;
        private int taps;
        private int misses;
        private int combos;
        private int airCrystals;
        private int bestCombo;
        /** Pops and damage of dummies already replaced (fell, vanished). */
        private int pastPops;
        private float pastDamage;

        Run(boolean dtap, boolean roundsMode, int durationTicks, int rounds) {
            this.dtap = dtap;
            this.roundsMode = roundsMode;
            this.durationTicks = durationTicks;
            this.rounds = rounds;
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
        public void setup(ServerLevel level, ServerPlayer player, BlockPos origin, java.util.@Nullable Map<Integer, net.minecraft.world.item.ItemStack> kit) {
            this.origin = origin;
            current = this;
            spawnDummy(level);
        }

        private void spawnDummy(ServerLevel level) {
            if (dummy != null) {
                pastPops += dummy.pops();
                pastDamage += dummy.damageTaken();
                dummy.despawn();
            }
            // D-Tap: double blast, Blast Protection IV on leggings and boots (Edo); Hit-Crystal: single blast like Freeplay
            dummy = Dummy.spawn(level, FreeplayDrill.DUMMY.add(Vec3.atLowerCornerOf(origin)), 180.0f, -1, dtap);
            seenMelee = 0;
            air = Air.IDLE;
        }

        @Override
        public void start(ServerLevel level, ServerPlayer player, BlockPos origin) {
            // A fresh dummy on its spot at "go", whatever happened during the countdown
            spawnDummy(level);
            pastPops = 0;
            pastDamage = 0.0f;
        }

        @Override
        public void stop(ServerLevel level) {
            cleanAll(level);
            if (dummy != null) {
                dummy.despawn();
                dummy = null;
            }
            if (current == this) {
                current = null;
            }
        }

        @Override
        public void blockChanged(ServerLevel level, BlockPos pos, BlockState state) {
            if (!cleaning && state != flat(origin, pos.getY())) {
                changed.add(pos);
            }
        }

        @Override
        public void crystalBroken(ServerLevel level, EndCrystal crystal, Entity breaker) {
            Dummy d = dummy;
            if (d != null) {
                pending.add(new Pending(crystal.blockPosition().below(), d.blastHits()));
            }
        }

        private double seconds() {
            int ticks = endTick >= 0 ? endTick : tick;
            return Math.max(1, ticks) / 20.0;
        }

        private int count() {
            return dtap ? taps : combos;
        }

        @Override
        public boolean tick(ServerLevel level, ServerPlayer player, BlockPos origin, int t) {
            tick = t + 1;
            Dummy d = dummy;
            if (d == null || d.isRemoved() || d.getY() < origin.getY() - 20) {
                endTry();
                spawnDummy(level);
                d = dummy;
            }
            d.follow(player);
            // A hit from the player's hand: the start of a try (unless one is going on)
            if (d.meleeHits() > seenMelee) {
                seenMelee = d.meleeHits();
                if (air == Air.IDLE) {
                    air = Air.LIFTING;
                    liftTick = tick;
                    tryHits.clear();
                    tryCrystals = 0;
                    tryTapped = false;
                }
            }
            judgeCrystals(d);
            switch (air) {
                case IDLE -> {}
                case LIFTING -> {
                    if (!d.onGround()) {
                        air = Air.AIRBORNE;
                    } else if (tick - liftTick > LIFT_TICKS && tryCrystals == 0) {
                        // The hit didn't send it up
                        air = Air.IDLE;
                    }
                }
                case AIRBORNE -> {
                    if (d.onGround()) {
                        endTry();
                    }
                }
            }
            if (tick % 10 == 0) {
                clean(level, player);
            }
            boolean over = roundsMode ? count() >= rounds : tick >= durationTicks;
            if (over) {
                endTick = roundsMode ? tick : durationTicks;
            }
            return over;
        }

        /** Each crystal broken this tick: did its blast reach the dummy, and was the dummy up? */
        private void judgeCrystals(Dummy d) {
            for (int i = 0; i < pending.size(); i++) {
                Pending p = pending.get(i);
                int after = i + 1 < pending.size() ? pending.get(i + 1).hitsBefore() : d.blastHits();
                if (after > p.hitsBefore() && air != Air.IDLE) {
                    tryCrystals++;
                    airCrystals++;
                    int onIt = tryHits.merge(p.base(), 1, Integer::sum);
                    if (dtap && onIt >= 2 && !tryTapped) {
                        tryTapped = true;
                        taps++;
                    }
                }
            }
            pending.clear();
        }

        private void endTry() {
            if (air == Air.IDLE) {
                return;
            }
            if (dtap) {
                if (!tryTapped) {
                    misses++;
                }
            } else if (tryCrystals > 0) {
                combos++;
                bestCombo = Math.max(bestCombo, tryCrystals);
            }
            air = Air.IDLE;
        }

        /** Ground the player has left 16 blocks behind goes back to the flat world, with whatever dropped there. */
        private void clean(ServerLevel level, ServerPlayer player) {
            double max = CLEAN_DISTANCE * CLEAN_DISTANCE;
            List<BlockPos> back = new ArrayList<>();
            for (Iterator<BlockPos> it = changed.iterator(); it.hasNext(); ) {
                BlockPos p = it.next();
                double dx = p.getX() + 0.5 - player.getX(), dz = p.getZ() + 0.5 - player.getZ();
                if (dx * dx + dz * dz > max) {
                    back.add(p);
                    it.remove();
                }
            }
            restore(level, back);
        }

        private void cleanAll(ServerLevel level) {
            List<BlockPos> back = new ArrayList<>(changed);
            changed.clear();
            restore(level, back);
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

        private int pops() {
            return pastPops + (dummy == null ? 0 : dummy.pops());
        }

        private float damage() {
            return pastDamage + (dummy == null ? 0.0f : dummy.damageTaken());
        }

        @Override
        public int score() {
            return dtap ? dTapScore(taps / seconds(), taps, misses) : hitCrystalScore(airCrystals / seconds());
        }

        private String left(int t) {
            return roundsMode
                ? Math.min(count(), rounds) + "/" + rounds
                : String.format(Locale.ROOT, "%.1fs", Math.max(0, durationTicks - t) / 20.0);
        }

        private static String rate(double v) {
            return String.format(Locale.ROOT, "%.2f", v);
        }

        @Override
        public List<Field> hud(int t) {
            Field first = new Field(roundsMode ? "crystal.hud.rounds" : "crystal.hud.time", left(t), false);
            if (dtap) {
                return List.of(first,
                    new Field("crystal.hud.d_taps", Integer.toString(taps), false),
                    new Field("crystal.hud.d_taps_per_s", rate(taps / seconds()), false),
                    new Field("crystal.hud.misses", Integer.toString(misses), false));
            }
            return List.of(first,
                new Field("crystal.hud.air_crystals", Integer.toString(airCrystals), false),
                new Field("crystal.hud.dps", String.format(Locale.ROOT, "%.1f", damage() / seconds()), false),
                new Field("crystal.hud.pps", rate(pops() / seconds()), false));
        }

        @Override
        public List<Stat> results() {
            List<Stat> out = new ArrayList<>();
            double s = seconds();
            if (dtap) {
                out.add(new Stat("crystal.stat.d_taps", Integer.toString(taps)));
                out.add(new Stat("crystal.stat.d_taps_per_s", rate(taps / s)));
                out.add(new Stat("crystal.stat.misses", Integer.toString(misses)));
                out.add(new Stat("crystal.stat.accuracy", taps + misses == 0 ? "-" : Math.round(100.0 * taps / (taps + misses)) + "%"));
            } else {
                out.add(new Stat("crystal.stat.air_crystals", Integer.toString(airCrystals)));
                out.add(new Stat("crystal.stat.air_crystals_per_s", rate(airCrystals / s)));
                out.add(new Stat("crystal.stat.combos", Integer.toString(combos)));
                out.add(new Stat("crystal.stat.best_combo", Integer.toString(bestCombo)));
            }
            out.add(new Stat("crystal.stat.dps", String.format(Locale.ROOT, "%.1f", damage() / s)));
            out.add(new Stat("crystal.stat.pps", rate(pops() / s)));
            out.add(new Stat("crystal.stat.time", String.format(Locale.ROOT, "%.1f s", s)));
            return out;
        }

        // For the self test
        int tapsForTest() {
            return taps;
        }

        int missesForTest() {
            return misses;
        }

        int airCrystalsForTest() {
            return airCrystals;
        }

        int combosForTest() {
            return combos;
        }

        int changedForTest() {
            return changed.size();
        }

        String airForTest() {
            return air.name();
        }

        @Nullable Dummy dummyForTest() {
            return dummy;
        }
    }

    private static volatile @Nullable Run current;

    /** The running D-Tap or Hit-Crystal, for the self test; server thread. */
    static @Nullable Run current() {
        return current;
    }
}
