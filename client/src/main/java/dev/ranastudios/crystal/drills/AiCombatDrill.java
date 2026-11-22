package dev.ranastudios.crystal.drills;

import com.google.gson.JsonObject;
import dev.ranastudios.crystal.drills.ai.Engine;
import dev.ranastudios.crystal.drills.ai.Pops;
import dev.ranastudios.crystal.kits.KitStacks;
import dev.ranastudios.crystal.protocol.kit.DefaultKits;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * AI Combat (M7 stage 4; v1.5 engine, D-56, D-57): a fight against a bot on the endless flat
 * mushroom fields, the ground free to dig. The bot is the dummy as a fighter with the player's
 * selected kit in a real inventory, driven by the {@link Engine}: it scores every move by damage
 * and is held to human limits (clicks a second, reaction time, turn speed). Whoever dies first
 * loses; no score, a win or a loss (D-48).
 */
public final class AiCombatDrill implements Drill {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    /** The bot's tier (D-56, D-58): LT5 to HT1 (provisional, HT4 from Edo's recordings), or Custom with the sliders. */
    static final Setting.ChoiceSetting TIER = new Setting.ChoiceSetting("tier", "crystal.drill.ai_combat.tier", "ht4", tiers());

    private static List<String> tiers() {
        List<String> t = new java.util.ArrayList<>(Engine.Limits.TIERS);
        t.add("custom");
        return t;
    }

    /** Clicks in its busiest second (HT4: 12, Edo's recordings). */
    static final Setting.IntSetting CLICKS =
        new Setting.IntSetting("clicks", "crystal.drill.ai_combat.clicks", 12, 2, 20, 1, "/s");
    /** How late it sees what the player does. */
    static final Setting.IntSetting REACTION =
        new Setting.IntSetting("reaction", "crystal.drill.ai_combat.reaction", 250, 100, 500, 50, "ms");
    /** How fast it can turn its head, at most, in degrees a tick. */
    static final Setting.IntSetting TURN =
        new Setting.IntSetting("turn", "crystal.drill.ai_combat.turn", 90, 10, 180, 10, "°/t");
    /** Where the bot starts, relative to the origin: 8 blocks in front of the player. */
    static final Vec3 BOT = new Vec3(0.5, 1.0, 7.5);

    @Override
    public String id() {
        return "ai_combat";
    }

    @Override
    public Item icon() {
        return Items.NETHERITE_HELMET;
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(TIER, new Setting.Conditional<>(CLICKS, "tier", "custom"), new Setting.Conditional<>(REACTION, "tier", "custom"),
            new Setting.Conditional<>(TURN, "tier", "custom"));
    }

    @Override
    public DrillRun newRun(JsonObject settings) {
        String tier = TIER.read(settings);
        if (!tier.equals("custom")) {
            return new Run(Engine.Limits.tier(tier));
        }
        Engine.Limits ht4 = Engine.Limits.tier("ht4");
        return new Run(new Engine.Limits(CLICKS.read(settings), REACTION.read(settings), TURN.read(settings), ht4.mistakes(), ht4.cover()));
    }

    static final class Run implements DrillRun {
        private final Engine.Limits limits;
        private final Arena arena = FreeplayDrill.ground();
        private final GroundCleaner ground = new GroundCleaner();
        private BlockPos origin = BlockPos.ZERO;
        private Map<Integer, ItemStack> kit = Map.of();
        private @Nullable Dummy bot;
        private @Nullable Engine engine;
        private @Nullable ServerPlayer player;
        private int tick;
        private int endTick = -1;
        /** null while the fight goes on. */
        private @Nullable Boolean won;
        private boolean playerDied;
        private int playerPopsAtStart;
        private float playerLife;
        private int playerPopsSeen;
        private float damageTaken;

        Run(Engine.Limits limits) {
            this.limits = limits;
        }

        @Override
        public Arena arena() {
            return arena;
        }

        @Override
        public boolean endsOnDeath() {
            return true;
        }

        @Override
        public void playerDied() {
            playerDied = true;
        }

        @Override
        public void setup(ServerLevel level, ServerPlayer player, BlockPos origin, @Nullable Map<Integer, ItemStack> kit) {
            this.origin = origin;
            this.player = player;
            ground.origin(origin);
            this.kit = kit != null ? kit : KitStacks.stacks(DefaultKits.get("tt"), level.registryAccess(), dev.ranastudios.crystal.rules.DelveWorld.on(level));
            current = this;
            spawnBot(level);
        }

        private void spawnBot(ServerLevel level) {
            if (bot != null) {
                bot.despawn();
            }
            Dummy d = Dummy.fighter(level, BOT.add(Vec3.atLowerCornerOf(origin)), 180.0f, kit);
            bot = d;
            // The player's kit is the bot's too: the totems it can eyeball are the kit's
            engine = new Engine(d, limits, kit, () -> player, Engine.kitTotems(kit));
        }

        @Override
        public void start(ServerLevel level, ServerPlayer player, BlockPos origin) {
            // A fresh bot on its spot at "go"
            this.player = player;
            Pops.reset();
            spawnBot(level);
            playerPopsAtStart = pops(player);
            playerPopsSeen = 0;
            playerLife = life(player);
        }

        @Override
        public void stop(ServerLevel level) {
            ground.cleanAll(level);
            if (bot != null) {
                bot.despawn();
                bot = null;
            }
            if (current == this) {
                current = null;
            }
        }

        @Override
        public void blockChanged(ServerLevel level, BlockPos pos, BlockState state) {
            ground.blockChanged(pos, state);
            if (engine != null) {
                engine.blockChanged(pos, state);
            }
        }

        private static int pops(ServerPlayer player) {
            return player.getStats().getValue(Stats.ITEM_USED.get(Items.TOTEM_OF_UNDYING));
        }

        private static float life(ServerPlayer player) {
            return player.getHealth() + player.getAbsorptionAmount();
        }

        @Override
        public boolean tick(ServerLevel level, ServerPlayer player, BlockPos origin, int t) {
            tick = t + 1;
            this.player = player;
            // What the player lost: a pop counts what they had left, like the dummy's count
            int popsNow = pops(player) - playerPopsAtStart;
            float lifeNow = life(player);
            damageTaken += popsNow > playerPopsSeen ? playerLife : Math.max(0.0f, playerLife - lifeNow);
            playerPopsSeen = popsNow;
            playerLife = lifeNow;
            if (playerDied) {
                won = false;
                endTick = tick;
                return true;
            }
            Dummy d = bot;
            if (d == null || d.isRemoved() && !d.isDeadOrDying()) {
                spawnBot(level);
                return false;
            }
            if (d.isDeadOrDying()) {
                won = true;
                endTick = tick;
                return true;
            }
            if (engine != null) {
                engine.tick(level);
                if (Boolean.getBoolean("crystal.aiTest") && tick % 100 == 0) {
                    Engine.Stats s = engine.stats;
                    LOGGER.info("Crystal ai debug: tick {} [{}] {} placed {} broken {} stolen {} anchors {} hits {} player pops {} bot health {} totems {}",
                        tick, engine.mode(), engine.doing(), s.crystalsPlaced, s.crystalsBroken, s.stolen, s.anchorsSetOff, s.hits, playerPopsSeen,
                        String.format(Locale.ROOT, "%.1f", d.getHealth()), engine.totems());
                }
            }
            if (tick % 10 == 0) {
                ground.clean(level, player.getX(), player.getZ());
            }
            return false;
        }

        @Override
        public int score() {
            return 0;
        }

        @Override
        public @Nullable Boolean won() {
            return won;
        }

        private double seconds() {
            return Math.max(1, endTick >= 0 ? endTick : tick) / 20.0;
        }

        static String time(double s) {
            return String.format(Locale.ROOT, "%d:%04.1f", (int) s / 60, s % 60);
        }

        @Override
        public List<Field> hud(int t) {
            Dummy d = bot;
            float health = d == null || d.isDeadOrDying() ? 0.0f : d.getHealth() + d.getAbsorptionAmount();
            return List.of(
                new Field("crystal.hud.time", time(t / 20.0), false),
                new Field("crystal.hud.your_pops", Integer.toString(playerPopsSeen), false),
                new Field("crystal.hud.bot_pops", Integer.toString(d == null ? 0 : d.pops()), false),
                new Field("crystal.hud.bot_health", String.format(Locale.ROOT, "%.1f", health), false));
        }

        @Override
        public List<Stat> results() {
            Dummy d = bot;
            return List.of(
                new Stat("crystal.stat.pops_dealt", Integer.toString(d == null ? 0 : d.pops())),
                new Stat("crystal.stat.pops_taken", Integer.toString(playerPopsSeen)),
                new Stat("crystal.stat.damage_dealt", String.format(Locale.ROOT, "%.1f", d == null ? 0.0f : d.damageTaken())),
                new Stat("crystal.stat.damage_taken", String.format(Locale.ROOT, "%.1f", damageTaken)),
                new Stat("crystal.stat.fight_time", time(seconds())));
        }

        // For the self test
        @Nullable Dummy botForTest() {
            return bot;
        }

        @Nullable Engine engineForTest() {
            return engine;
        }

        int tickForTest() {
            return tick;
        }

        /** Dev only: the bot stops fighting (it still re-totems), a totem in hand and one in the hotbar, none in its inventory, 4 health. */
        void weakenForTest() {
            Dummy d = bot;
            if (d == null || engine == null) {
                return;
            }
            engine.disarmed = true;
            var inv = d.getInventory();
            boolean kept = false;
            for (int s = 0; s < 36; s++) {
                if (inv.getItem(s).is(Items.TOTEM_OF_UNDYING)) {
                    if (s < 9 && !kept) {
                        inv.getItem(s).setCount(1);
                        kept = true;
                    } else {
                        inv.setItem(s, ItemStack.EMPTY);
                    }
                }
            }
            if (!kept) {
                inv.setItem(8, new ItemStack(Items.TOTEM_OF_UNDYING));
            }
            d.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            d.setHealth(4.0f);
        }
    }

    private static volatile @Nullable Run current;

    static @Nullable Run current() {
        return current;
    }
}
