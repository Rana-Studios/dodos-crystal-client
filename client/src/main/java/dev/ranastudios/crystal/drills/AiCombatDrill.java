package dev.ranastudios.crystal.drills;

import com.google.gson.JsonObject;
import dev.ranastudios.crystal.kits.KitStacks;
import dev.ranastudios.crystal.protocol.kit.DefaultKits;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * AI Combat v1 (M7 stage 4, D-54): a fight against a bot on the endless flat
 * mushroom fields. The bot is the dummy as a fighter: the player's selected
 * kit, CC's skin, its own totems back in its off-hand 0.25 s after each pop.
 * It walks to fighting range, hits with its sword when the player is close,
 * and crystals at the set speed: obsidian next to the player on the side away
 * from itself, a crystal on it, broken. Its own crystals hurt it like any
 * player. Whoever dies first loses; no score, a win or a loss (D-48).
 */
public final class AiCombatDrill implements Drill {
    static final Setting.IntSetting SPEED =
        new Setting.IntSetting("crystal_speed", "crystal.drill.ai_combat.crystal_speed", 3, 1, 6, 1, "/s");
    /** The bot's totem comes back 0.25 s after a pop (Edo). */
    static final int RETOTEM_TICKS = 5;
    /** Where the bot starts, relative to the origin: 8 blocks in front of the player. */
    static final Vec3 BOT = new Vec3(0.5, 1.0, 7.5);
    /** The bot keeps to this distance band: in reach to place, far enough from its own blasts. */
    static final double NEAR = 3.5;
    static final double FAR = 4.5;
    /** A sword hit needs the player this close. */
    static final double SWORD_REACH = 3.0;
    static final double WALK = 0.22;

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
        return List.of(SPEED);
    }

    @Override
    public DrillRun newRun(JsonObject settings) {
        return new Run(SPEED.read(settings));
    }

    static final class Run implements DrillRun {
        private final int speed;
        private final Arena arena = FreeplayDrill.ground();
        private final GroundCleaner ground = new GroundCleaner();
        private BlockPos origin = BlockPos.ZERO;
        private Map<Integer, ItemStack> kit = Map.of();
        private @Nullable Dummy bot;
        private int tick;
        private int endTick = -1;
        /** null while the fight goes on. */
        private @Nullable Boolean won;
        private boolean playerDied;
        /** Crystal actions owed: speed × 2 a second (place and break). */
        private double actions;
        private int botCrystals;
        private int playerPopsAtStart;
        private float playerLife;
        private int playerPopsSeen;
        private float damageTaken;

        Run(int speed) {
            this.speed = speed;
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
            ground.origin(origin);
            this.kit = kit != null ? kit : KitStacks.stacks(DefaultKits.get("tt"), level.registryAccess(), false);
            current = this;
            spawnBot(level);
        }

        private void spawnBot(ServerLevel level) {
            if (bot != null) {
                bot.despawn();
            }
            bot = Dummy.fighter(level, BOT.add(Vec3.atLowerCornerOf(origin)), 180.0f, kit, RETOTEM_TICKS);
        }

        @Override
        public void start(ServerLevel level, ServerPlayer player, BlockPos origin) {
            // A fresh bot on its spot at "go"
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
            d.follow(player);
            fight(level, player, d);
            if (tick % 10 == 0) {
                ground.clean(level, player.getX(), player.getZ());
            }
            return false;
        }

        /** One tick of the bot: keep its distance, hit when close, crystal at the set speed. */
        private void fight(ServerLevel level, ServerPlayer player, Dummy d) {
            if (disarmed) {
                return;
            }
            Vec3 to = player.position().subtract(d.position());
            double dist = Math.sqrt(to.x * to.x + to.z * to.z);
            if (d.onGround()) {
                Vec3 dir = dist > 1.0E-3 ? new Vec3(to.x / dist, 0, to.z / dist) : Vec3.ZERO;
                Vec3 v = d.getDeltaMovement();
                if (dist > FAR) {
                    d.setDeltaMovement(dir.x * WALK, d.horizontalCollision ? 0.42 : v.y, dir.z * WALK);
                } else if (dist < NEAR - 1.0) {
                    d.setDeltaMovement(-dir.x * WALK, v.y, -dir.z * WALK);
                }
            }
            if (dist <= SWORD_REACH && d.getAttackStrengthScale(0.5f) >= 1.0f) {
                hold(d, sword());
                d.attack(player);
                d.swing(InteractionHand.MAIN_HAND);
                d.resetAttackStrengthTicker();
                return;
            }
            if (dist > FAR + 1.5) {
                return;
            }
            actions += speed * 2.0 / 20.0;
            while (actions >= 1.0) {
                actions -= 1.0;
                crystalAction(level, player, d);
            }
        }

        private ItemStack sword() {
            for (int s = 0; s < 9; s++) {
                ItemStack k = kit.get(s);
                if (k != null && k.is(net.minecraft.tags.ItemTags.SWORDS)) {
                    return k.copy();
                }
            }
            return ItemStack.EMPTY;
        }

        private static void hold(Dummy d, ItemStack stack) {
            d.setItemSlot(EquipmentSlot.MAINHAND, stack);
        }

        private static void use(Dummy d, ServerLevel level, Item item, BlockPos on) {
            hold(d, new ItemStack(item, 64));
            d.gameMode.useItemOn(d, level, d.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(on).add(0, 0.5, 0), Direction.UP, on, false));
        }

        /**
         * Break a crystal by the player if there is one; else a crystal on obsidian next to
         * them; else obsidian there. The spot is on the player's far side from the bot, so the
         * bot's own blasts reach it weaker than the player's.
         */
        private void crystalAction(ServerLevel level, ServerPlayer player, Dummy d) {
            List<EndCrystal> near = level.getEntitiesOfClass(EndCrystal.class, player.getBoundingBox().inflate(3.0));
            if (!near.isEmpty()) {
                EndCrystal c = near.stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(player))).orElseThrow();
                hold(d, sword());
                d.attack(c);
                d.swing(InteractionHand.MAIN_HAND);
                botCrystals++;
                return;
            }
            BlockPos feet = player.blockPosition();
            Vec3 away = player.position().subtract(d.position());
            Direction first = Direction.getApproximateNearest(away.x, 0, away.z);
            List<Direction> order = new ArrayList<>(List.of(first, first.getClockWise(), first.getCounterClockWise(), first.getOpposite()));
            for (Direction dir : order) {
                BlockPos spot = feet.relative(dir);
                BlockState s = level.getBlockState(spot);
                if ((s.is(Blocks.OBSIDIAN) || s.is(Blocks.BEDROCK)) && level.getBlockState(spot.above()).isAir()
                        && level.getEntities(null, new AABB(spot.above()).expandTowards(0, 1, 0)).isEmpty()) {
                    use(d, level, Items.END_CRYSTAL, spot);
                    return;
                }
            }
            for (Direction dir : order) {
                BlockPos spot = feet.relative(dir);
                if (level.getBlockState(spot).isAir() && level.getBlockState(spot.below()).isSolid()
                        && level.getEntities(null, new AABB(spot)).isEmpty()) {
                    use(d, level, Items.OBSIDIAN, spot.below());
                    return;
                }
            }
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

        private static String time(double s) {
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

        int botCrystalsForTest() {
            return botCrystals;
        }

        int tickForTest() {
            return tick;
        }

        /** Dev only: the bot stops crystalling. */
        boolean disarmed;
    }

    private static volatile @Nullable Run current;

    static @Nullable Run current() {
        return current;
    }
}
