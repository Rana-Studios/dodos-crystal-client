package dev.ranastudios.crystal.drills;

import com.google.gson.JsonObject;
import dev.ranastudios.crystal.drills.ai.Engine;
import dev.ranastudios.crystal.drills.ai.Pops;
import dev.ranastudios.crystal.kits.KitStacks;
import dev.ranastudios.crystal.protocol.kit.DefaultKits;
import dev.ranastudios.crystal.rules.DelveWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * CCC, Computer Crystal Championship (D-57; in release builds since D-76): two AI Combat bots fight each other on the
 * flat mushroom fields, each with a tier and a kit, for a set number of fights, optionally fast
 * forwarded (the server's tick rate). The player watches as a spectator; the bots ignore them.
 * The results say how many each side won. WIN/LOSS on the results screen is Bot A's side of it.
 */
public final class CccDrill implements Drill {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    static final List<String> KITS = List.of("tt", "ht3", "excrystal", "meta", "smp");
    static final Setting.ChoiceSetting TIER_A = new Setting.ChoiceSetting("tier_a", "crystal.drill.ccc.tier_a", "ht4", Engine.Limits.TIERS);
    static final Setting.ChoiceSetting KIT_A = new Setting.ChoiceSetting("kit_a", "crystal.drill.ccc.kit_a", "tt", KITS);
    static final Setting.ChoiceSetting TIER_B = new Setting.ChoiceSetting("tier_b", "crystal.drill.ccc.tier_b", "ht4", Engine.Limits.TIERS);
    static final Setting.ChoiceSetting KIT_B = new Setting.ChoiceSetting("kit_b", "crystal.drill.ccc.kit_b", "tt", KITS);
    static final Setting.IntSetting FIGHTS = new Setting.IntSetting("fights", "crystal.drill.ccc.fights", 1, 1, 100, 1, "");
    static final Setting.BoolSetting FAST = new Setting.BoolSetting("fast", "crystal.drill.ccc.fast", false);
    /** A fight with no winner after 3 minutes is a draw. */
    static final int LIMIT = 3600;
    /** Between fights: 2 s to see who fell. */
    static final int GAP = 40;
    /** Fast-forward: as many ticks a second as the computer manages, up to this. */
    static final float FAST_RATE = 400.0f;
    static final Vec3 A = new Vec3(-3.5, 1.0, 5.5);
    static final Vec3 B = new Vec3(4.5, 1.0, 5.5);

    @Override
    public String id() {
        return "ccc";
    }

    @Override
    public Item icon() {
        return Items.COMPARATOR;
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(TIER_A, KIT_A, TIER_B, KIT_B, FIGHTS, FAST);
    }

    @Override
    public DrillRun newRun(JsonObject s) {
        return new Run(TIER_A.read(s), KIT_A.read(s), TIER_B.read(s), KIT_B.read(s), FIGHTS.read(s), FAST.read(s));
    }

    static final class Run implements DrillRun {
        private final String tierA, kitA, tierB, kitB;
        private final int fights;
        private final boolean fast;
        private final Arena arena = FreeplayDrill.ground();
        private final GroundCleaner ground = new GroundCleaner();
        private BlockPos origin = BlockPos.ZERO;
        private @Nullable Dummy a, b;
        private @Nullable Engine ea, eb;
        private int tick, fightStart, pauseUntil = -1;
        private int winsA, winsB, draws, done;
        private int popsA, popsB;
        private float damageA, damageB;
        private long fightTicks;
        private @Nullable ServerLevel level;

        Run(String tierA, String kitA, String tierB, String kitB, int fights, boolean fast) {
            this.tierA = tierA;
            this.kitA = kitA;
            this.tierB = tierB;
            this.kitB = kitB;
            this.fights = fights;
            this.fast = fast;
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
            this.level = level;
            ground.origin(origin);
            current = this;
            player.setGameMode(GameType.SPECTATOR);
            player.teleportTo(level, origin.getX() + 0.5, origin.getY() + 4.0, origin.getZ() - 2.5, java.util.Set.of(), 0.0f, 30.0f, false);
        }

        @Override
        public void start(ServerLevel level, ServerPlayer player, BlockPos origin) {
            if (fast) {
                level.getServer().tickRateManager().setTickRate(FAST_RATE);
            }
            fight(level);
        }

        private Map<Integer, ItemStack> kit(ServerLevel level, String id) {
            return KitStacks.stacks(DefaultKits.get(id), level.registryAccess(), DelveWorld.on(level));
        }

        /** A new fight: fresh bots on their spots, the ground as it was. */
        private void fight(ServerLevel level) {
            despawn();
            ground.cleanAll(level);
            arena.reset(level, origin);
            Pops.reset();
            Map<Integer, ItemStack> ka = kit(level, kitA), kb = kit(level, kitB);
            Dummy da = Dummy.fighter(level, A.add(Vec3.atLowerCornerOf(origin)), -90.0f, ka, false);
            Dummy db = Dummy.fighter(level, B.add(Vec3.atLowerCornerOf(origin)), 90.0f, kb, true);
            a = da;
            b = db;
            ea = new Engine(da, Engine.Limits.tier(tierA), ka, () -> b, Engine.kitTotems(kb));
            eb = new Engine(db, Engine.Limits.tier(tierB), kb, () -> a, Engine.kitTotems(ka));
            fightStart = tick;
        }

        private void despawn() {
            if (a != null) {
                a.despawn();
            }
            if (b != null) {
                b.despawn();
            }
            a = null;
            b = null;
        }

        @Override
        public void stop(ServerLevel level) {
            level.getServer().tickRateManager().setTickRate(20.0f);
            despawn();
            ground.cleanAll(level);
            if (current == this) {
                current = null;
            }
        }

        @Override
        public void blockChanged(ServerLevel level, BlockPos pos, BlockState state) {
            ground.blockChanged(pos, state);
            if (ea != null) {
                ea.blockChanged(pos, state);
            }
            if (eb != null) {
                eb.blockChanged(pos, state);
            }
        }

        @Override
        public boolean tick(ServerLevel level, ServerPlayer player, BlockPos origin, int t) {
            tick = t + 1;
            if (pauseUntil >= 0) {
                if (tick < pauseUntil) {
                    return false;
                }
                pauseUntil = -1;
                if (done >= fights) {
                    level.getServer().tickRateManager().setTickRate(20.0f);
                    return true;
                }
                fight(level);
                return false;
            }
            Dummy da = a, db = b;
            if (da == null || db == null || ea == null || eb == null) {
                fight(level);
                return false;
            }
            ea.tick(level);
            eb.tick(level);
            boolean deadA = da.isDeadOrDying(), deadB = db.isDeadOrDying();
            boolean timeUp = tick - fightStart >= LIMIT;
            if (deadA || deadB || timeUp) {
                if (deadA && !deadB) {
                    winsB++;
                } else if (deadB && !deadA) {
                    winsA++;
                } else {
                    draws++;
                }
                done++;
                popsA += da.pops();
                popsB += db.pops();
                damageA += da.damageTaken();
                damageB += db.damageTaken();
                fightTicks += tick - fightStart;
                LOGGER.info("Crystal ccc: fight {} of {}: {}, A ({} {}) vs B ({} {}), {} s; A {} B {} draws {}", done, fights,
                    deadB && !deadA ? "A wins" : deadA && !deadB ? "B wins" : "draw", tierA, kitA, tierB, kitB,
                    (tick - fightStart) / 20, winsA, winsB, draws);
                pauseUntil = tick + GAP;
            }
            return false;
        }

        @Override
        public int score() {
            return 0;
        }

        /** The winner, big: BOT A WINS, BOT B WINS or DRAW (not WIN/LOSS, which read as the player's). */
        @Override
        public @Nullable String headline() {
            return winsA > winsB ? "crystal.results.ccc_a" : winsB > winsA ? "crystal.results.ccc_b" : "crystal.results.ccc_draw";
        }

        /** Bot A's side: WIN when A won more fights than B. */
        @Override
        public @Nullable Boolean won() {
            return winsA > winsB;
        }

        @Override
        public List<Field> hud(int t) {
            return List.of(
                new Field("crystal.hud.ccc_fight", Math.min(done + 1, fights) + "/" + fights, false),
                new Field("crystal.hud.ccc_score", winsA + " - " + winsB + (draws > 0 ? " (" + draws + ")" : ""), false),
                new Field("crystal.hud.ccc_a", health(a), false),
                new Field("crystal.hud.ccc_b", health(b), false));
        }

        private static String health(@Nullable Dummy d) {
            return d == null || d.isDeadOrDying() ? "-" : String.format(Locale.ROOT, "%.1f, %d pops", d.getHealth() + d.getAbsorptionAmount(), d.pops());
        }

        @Override
        public List<Stat> results() {
            return List.of(
                new Stat("crystal.stat.ccc_a_wins", winsA + " (" + tierA.toUpperCase(Locale.ROOT) + ", " + kitA + ")"),
                new Stat("crystal.stat.ccc_b_wins", winsB + " (" + tierB.toUpperCase(Locale.ROOT) + ", " + kitB + ")"),
                new Stat("crystal.stat.ccc_draws", Integer.toString(draws)),
                new Stat("crystal.stat.ccc_average", AiCombatDrill.Run.time(done == 0 ? 0.0 : fightTicks / 20.0 / done)),
                new Stat("crystal.stat.ccc_pops", popsA + " / " + popsB),
                new Stat("crystal.stat.ccc_damage", String.format(Locale.ROOT, "%.0f / %.0f", damageA, damageB)));
        }

        /** wins A, wins B, draws, fights done, fights asked. */
        int[] scoreForTest() {
            return new int[]{winsA, winsB, draws, done, fights};
        }
    }

    private static volatile @Nullable Run current;

    static @Nullable Run current() {
        return current;
    }
}
