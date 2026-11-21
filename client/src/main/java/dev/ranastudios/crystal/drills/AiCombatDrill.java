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
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * AI Combat (M7 stage 4, D-54, bot redesigned in D-55): a fight against a bot on the endless
 * flat mushroom fields. The bot is the dummy as a fighter, carrying the player's selected kit in
 * a real inventory. It strafes around the player, lands a sprint (KB) hit when its sword is
 * charged, and crystals them while they are in the air: the nearest obsidian, or new obsidian
 * when there is none. A player standing still gets an anchor. After a pop it swaps its hotbar
 * totem into the off-hand a reaction time later and refills from its inventory when it's safe,
 * and it eats a golden apple when low. It never uses a spot that would hurt it more than the
 * player. Whoever dies first loses; no score, a win or a loss (D-48).
 */
public final class AiCombatDrill implements Drill {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    /** Crystals a second in a combo: twice as many actions (place and break). */
    static final Setting.IntSetting SPEED =
        new Setting.IntSetting("crystal_speed", "crystal.drill.ai_combat.crystal_speed", 3, 1, 6, 1, "/s");
    /** How late the bot sees what the player does (Edo: 0.2 to 0.4 s). */
    static final Setting.IntSetting REACTION =
        new Setting.IntSetting("reaction", "crystal.drill.ai_combat.reaction", 300, 200, 400, 50, "ms");
    /** Where the bot starts, relative to the origin: 8 blocks in front of the player. */
    static final Vec3 BOT = new Vec3(0.5, 1.0, 7.5);
    /** It strafes in this band around the player, closing in when its sword is charged. */
    static final double NEAR = 3.0;
    static final double FAR = 4.0;
    static final double WALK = 0.22;
    /** Standing still: under 1 block moved in 1 s, on the ground (Edo: "no much movement"). */
    static final double STILL_MOVE = 1.0;
    static final int STILL_TICKS = 20;
    /** Safe to refill the hotbar: the player over 6 blocks away, or no fighting for 2 s. */
    static final double SAFE_DISTANCE = 6.0;
    static final int SAFE_IDLE = 40;
    /** An open inventory: 0.5 s, no fighting and no walking. */
    static final int INVENTORY_TICKS = 10;
    /** It eats a golden apple under 8 hearts (Edo). */
    static final float EAT_BELOW = 16.0f;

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
        return List.of(SPEED, REACTION);
    }

    @Override
    public DrillRun newRun(JsonObject settings) {
        return new Run(SPEED.read(settings), REACTION.read(settings));
    }

    static final class Run implements DrillRun {
        private final int speed;
        private final int reactionMs;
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
        private int botCrystals;
        private int playerPopsAtStart;
        private float playerLife;
        private int playerPopsSeen;
        private float damageTaken;

        Run(int speed, int reactionMs) {
            this.speed = speed;
            this.reactionMs = reactionMs;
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
            bot = Dummy.fighter(level, BOT.add(Vec3.atLowerCornerOf(origin)), 180.0f, kit);
            state = State.NEUTRAL;
            pendingSwap = -1;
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
            fight(level, player, d);
            if (tick % 10 == 0) {
                ground.clean(level, player.getX(), player.getZ());
            }
            return false;
        }

        // ------------------------------------------------------------------ the bot (D-55)

        private enum State { NEUTRAL, COMBO, ANCHOR, INVENTORY, EAT }

        /** What the bot saw of the player, a reaction time ago: where, and whether in the air. */
        private record Seen(Vec3 pos, boolean air) {}

        private final ArrayDeque<Seen> history = new ArrayDeque<>();
        private final net.minecraft.util.RandomSource random = net.minecraft.util.RandomSource.create();
        private State state = State.NEUTRAL;
        private int stateTick;
        private int nextAction;
        private int strafeSign = 1;
        private int strafeFlip;
        /** Ticks the player has been out of reach while it wants to hit, and the end of a go-around. */
        private int unreachable;
        private int aroundUntil = -100;
        private int hitTick = -100;
        private boolean sawAir;
        private int stillSince;
        private Vec3 stillAt = Vec3.ZERO;
        /** The last tick it hit, crystalled or anchored: refilling waits for a quiet moment. */
        private int lastFight;
        /** A totem swap into the off-hand is due at this tick; -1 = none. */
        private int pendingSwap = -1;
        private int popTick = -1;
        private int anchorStep;
        private @Nullable BlockPos anchorAt;
        private int anchorReady;
        private int playerGroundSince;
        private int comboCrystalsNow;
        private int gapplesBefore;
        // For the self test
        private int hitsLanded;
        private int sprintHits;
        private int combos;
        private int airCombos;
        private int airComboCrystals;
        private int comboCrystals;
        private int groundCrystals;
        private int badCrystals;
        private int firstAction = -1;
        private int lastCrystalTick = -1;
        private int minCrystalGap = Integer.MAX_VALUE;
        private int obsidianPlaced;
        private int wastedObsidian;
        private int anchors;
        private int lastRetotem = -1;
        private int gapples;
        private int inventories;

        /** The reaction time in ticks, varied 15% either way each time. */
        private int reaction() {
            return Math.max(1, (int) Math.round(reactionMs / 50.0 * (0.85 + 0.3 * random.nextDouble())));
        }

        /** Ticks to the next action at the set speed (place and break are one each), varied 25% either way. */
        private int actionGap() {
            double gap = 20.0 / (speed * 2.0);
            return Math.max(1, (int) Math.round(gap * (0.75 + 0.5 * random.nextDouble())));
        }

        private void enter(State s) {
            if (state == State.COMBO && s != State.COMBO && sawAir) {
                airCombos++;
                airComboCrystals += comboCrystalsNow;
            }
            state = s;
            stateTick = tick;
        }

        private void fight(ServerLevel level, ServerPlayer player, Dummy d) {
            history.addLast(new Seen(player.position(), inAir(level, player)));
            int delay = reactionMs / 50;
            while (history.size() > delay + 1) {
                history.removeFirst();
            }
            Seen seen = history.peekFirst();
            boolean airNow = inAir(level, player);
            if (airNow) {
                playerGroundSince = tick;
            }
            d.follow(seen.pos().add(0, player.getEyeHeight(), 0), 30.0f);
            totems(d);
            if (disarmed) {
                return;
            }
            if (Boolean.getBoolean("crystal.aiTest") && tick % 100 == 0) {
                LOGGER.info("Crystal ai debug: tick {} state {} combos {} air combos {} crystals {} anchors {} player pops {} distance {} health {}",
                    tick, state, combos, airCombos, comboCrystals, anchors, playerPopsSeen,
                    String.format(Locale.ROOT, "%.1f", d.position().distanceTo(player.position())), d.getHealth());
            }
            Vec3 to = seen.pos().subtract(d.position());
            double dist = Math.sqrt(to.x * to.x + to.z * to.z);
            Vec3 fwd = dist > 1.0E-3 ? new Vec3(to.x / dist, 0, to.z / dist) : Vec3.ZERO;
            if (tick >= strafeFlip) {
                strafeSign = -strafeSign;
                strafeFlip = tick + 20 + random.nextInt(21);
            }
            // Standing still, as it sees it: under a block moved in a second, on the ground
            if (seen.air() || seen.pos().distanceTo(stillAt) > STILL_MOVE) {
                stillAt = seen.pos();
                stillSince = tick;
            }
            boolean still = tick - stillSince >= STILL_TICKS;
            switch (state) {
                case INVENTORY -> {
                    // An open inventory: no walking, no fighting
                    d.setDeltaMovement(0, d.getDeltaMovement().y, 0);
                    if (tick - stateTick >= INVENTORY_TICKS) {
                        refillFromInventory(d);
                        enter(State.NEUTRAL);
                    }
                    return;
                }
                case EAT -> {
                    walk(d, fwd, dist < NEAR ? -0.5 : 0.0, 0.5);
                    if (!d.isUsingItem()) {
                        // Eaten, not cut short by a totem swap
                        if (countIn(d, Items.GOLDEN_APPLE, 0, 36) < gapplesBefore) {
                            gapples++;
                        }
                        enter(State.NEUTRAL);
                    }
                    return;
                }
                case ANCHOR -> {
                    walk(d, fwd, 0.0, 0.0);
                    anchor(level, player, d);
                    return;
                }
                case COMBO -> {
                    walk(d, fwd, dist > FAR ? 1.0 : dist < NEAR - 0.5 ? -1.0 : 0.0, 0.3);
                    // It knows the player goes up after its own hit (the game shows it a tick or two
                    // later); that they landed it sees a reaction time late
                    boolean up = tick - hitTick <= delay + 3 || seen.air();
                    sawAir |= airNow;
                    if (up && tick >= nextAction) {
                        nextAction = tick + actionGap();
                        if (firstAction < 0) {
                            firstAction = tick - hitTick;
                        }
                        crystalAction(level, player, d, true);
                    }
                    if (!up || tick - stateTick > 60) {
                        enter(State.NEUTRAL);
                    }
                    return;
                }
                case NEUTRAL -> {}
            }
            // Neutral: eat, refill, anchor, or strafe and go for the KB hit
            int gapple = slot(d, Items.GOLDEN_APPLE);
            if (d.getHealth() < EAT_BELOW && gapple >= 0 && !d.getCooldowns().isOnCooldown(d.getInventory().getItem(gapple))) {
                select(d, gapple);
                gapplesBefore = countIn(d, Items.GOLDEN_APPLE, 0, 36);
                d.gameMode.useItem(d, level, d.getMainHandItem(), InteractionHand.MAIN_HAND);
                if (d.isUsingItem()) {
                    enter(State.EAT);
                    return;
                }
            }
            if (needsRefill(d) && (dist > SAFE_DISTANCE || tick - lastFight >= SAFE_IDLE)) {
                inventories++;
                enter(State.INVENTORY);
                return;
            }
            if (still && !seen.air() && tick >= anchorReady && tick >= nextAction
                    && slot(d, Items.RESPAWN_ANCHOR) >= 0 && slot(d, Items.GLOWSTONE) >= 0) {
                BlockPos spot = anchorSpot(level, player, d);
                if (spot != null) {
                    anchorAt = spot;
                    anchorStep = 0;
                    enter(State.ANCHOR);
                    anchor(level, player, d);
                    return;
                }
            }
            boolean charged = d.getAttackStrengthScale(0.5f) >= 0.95f;
            boolean reach = d.isWithinEntityInteractionRange(player, 0.0);
            unreachable = charged && !reach ? unreachable + 1 : 0;
            if (unreachable > 40) {
                // Blocked (obsidian, a crater's edge): go around for a second, sideways, jumping over
                // what's in the way, then try again
                if (aroundUntil < tick - 1) {
                    aroundUntil = tick + 20;
                    strafeSign = -strafeSign;
                }
                walk(d, fwd, 0.4, 2.5);
                if (tick >= aroundUntil) {
                    unreachable = 0;
                }
                return;
            }
            if (!charged) {
                // Strafe in the band while the sword charges
                walk(d, fwd, dist > FAR ? 1.0 : dist < NEAR ? -1.0 : 0.0, 1.0);
                return;
            }
            walk(d, fwd, reach && dist < 2.5 ? 0.0 : 1.0, 0.5);
            if (!reach || seen.air() || tick < nextAction) {
                return;
            }
            // In reach: obsidian first if there's none near them, then the hit
            if (nearestObsidian(level, player, d) == null && slot(d, Items.OBSIDIAN) >= 0) {
                BlockPos o = newObsidian(level, player, d);
                if (o != null) {
                    placeObsidian(level, player, d, o);
                    nextAction = tick + actionGap();
                    return;
                }
            }
            kbHit(player, d);
        }

        /** A sprint hit: the push that sends the player up and back (D-55). */
        private void kbHit(ServerPlayer player, Dummy d) {
            int sword = sword(d);
            if (sword >= 0) {
                select(d, sword);
            }
            d.setSprinting(true);
            boolean sprint = d.isSprinting();
            d.attack(player);
            d.swing(InteractionHand.MAIN_HAND);
            d.resetAttackStrengthTicker();
            d.setSprinting(false);
            if (player.getLastHurtByMob() == d && player.getLastHurtByMobTimestamp() == player.tickCount) {
                hitsLanded++;
                if (sprint) {
                    sprintHits++;
                }
            }
            hitTick = tick;
            lastFight = tick;
            combos++;
            comboCrystalsNow = 0;
            sawAir = false;
            nextAction = tick + actionGap();
            enter(State.COMBO);
        }

        /** After a pop: the hotbar totem into the off-hand a reaction time later; none there = the inventory. */
        private void totems(Dummy d) {
            Inventory inv = d.getInventory();
            if (d.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
                pendingSwap = -1;
                return;
            }
            if (pendingSwap < 0) {
                pendingSwap = tick + reaction();
                popTick = tick;
                return;
            }
            if (tick < pendingSwap || state == State.INVENTORY) {
                return;
            }
            int t = hotbarTotem(d);
            if (t >= 0) {
                if (d.isUsingItem()) {
                    d.stopUsingItem();
                }
                // Like the F key: the hotbar totem and the empty off-hand change places
                ItemStack off = d.getOffhandItem();
                d.setItemSlot(EquipmentSlot.OFFHAND, inv.getItem(t));
                inv.setItem(t, off);
                lastRetotem = tick - popTick;
                popTick = -1;
                pendingSwap = -1;
                if (state == State.EAT) {
                    enter(State.NEUTRAL);
                }
            } else if (countIn(d, Items.TOTEM_OF_UNDYING, 9, 36) > 0 && !disarmed) {
                // None in the hotbar: open the inventory now, safe or not
                if (d.isUsingItem()) {
                    d.stopUsingItem();
                }
                inventories++;
                enter(State.INVENTORY);
                pendingSwap = -1;
            }
        }

        /** The kit's hotbar slots that hold something the inventory still has, now empty or short; or an empty off-hand. */
        private boolean needsRefill(Dummy d) {
            Inventory inv = d.getInventory();
            if (!d.getOffhandItem().is(Items.TOTEM_OF_UNDYING) && countIn(d, Items.TOTEM_OF_UNDYING, 9, 36) > 0) {
                return true;
            }
            for (int s = 0; s < 9; s++) {
                ItemStack want = kit.get(s);
                if (want == null || want.isEmpty() || want.is(net.minecraft.tags.ItemTags.SWORDS)) {
                    continue;
                }
                ItemStack have = inv.getItem(s);
                boolean empty = have.isEmpty();
                // A stack under a quarter of the kit's, or an empty slot
                boolean low = empty || have.is(want.getItem()) && have.getCount() * 4 < want.getCount();
                if (low && countIn(d, want.getItem(), 9, 36) > 0) {
                    return true;
                }
            }
            return false;
        }

        /** The end of an open inventory: totems into the off-hand and the kit's hotbar slots, the rest topped up. */
        private void refillFromInventory(Dummy d) {
            Inventory inv = d.getInventory();
            if (!d.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
                int from = find(d, Items.TOTEM_OF_UNDYING, 9, 36);
                if (from >= 0) {
                    d.setItemSlot(EquipmentSlot.OFFHAND, inv.getItem(from).split(1));
                    if (popTick >= 0) {
                        lastRetotem = tick - popTick;
                        popTick = -1;
                    }
                    pendingSwap = -1;
                }
            }
            for (int s = 0; s < 9; s++) {
                ItemStack want = kit.get(s);
                if (want == null || want.isEmpty() || want.is(net.minecraft.tags.ItemTags.SWORDS)) {
                    continue;
                }
                ItemStack have = inv.getItem(s);
                while (have.isEmpty() || have.is(want.getItem()) && have.getCount() < want.getCount()) {
                    int from = find(d, want.getItem(), 9, 36);
                    if (from < 0) {
                        break;
                    }
                    ItemStack src = inv.getItem(from);
                    if (have.isEmpty()) {
                        int n = Math.min(src.getCount(), want.getCount());
                        inv.setItem(s, src.split(n));
                        have = inv.getItem(s);
                    } else {
                        int n = Math.min(src.getCount(), want.getCount() - have.getCount());
                        have.grow(n);
                        src.shrink(n);
                    }
                }
            }
        }

        /** The anchor: placed beside the player on their far side, charged once, set off; one action each (D-55). */
        private void anchor(ServerLevel level, ServerPlayer player, Dummy d) {
            BlockPos at = anchorAt;
            if (tick < nextAction || at == null) {
                return;
            }
            nextAction = tick + actionGap();
            lastFight = tick;
            BlockState s = level.getBlockState(at);
            switch (anchorStep) {
                case 0 -> {
                    int slot = slot(d, Items.RESPAWN_ANCHOR);
                    if (slot < 0 || !use(d, level, slot, at.below())) {
                        endAnchor();
                        return;
                    }
                    anchorStep = 1;
                }
                case 1 -> {
                    int slot = slot(d, Items.GLOWSTONE);
                    if (slot < 0 || !s.is(Blocks.RESPAWN_ANCHOR) || !use(d, level, slot, at)) {
                        endAnchor();
                        return;
                    }
                    anchorStep = 2;
                }
                default -> {
                    // Set off with the sword in hand: anything but glowstone
                    if (s.is(Blocks.RESPAWN_ANCHOR) && player.position().distanceTo(Vec3.atCenterOf(at)) < 4.0
                            && player.distanceToSqr(Vec3.atCenterOf(at)) < d.distanceToSqr(Vec3.atCenterOf(at))) {
                        int sword = sword(d);
                        select(d, sword >= 0 ? sword : d.getInventory().getSelectedSlot());
                        d.gameMode.useItemOn(d, level, d.getMainHandItem(), InteractionHand.MAIN_HAND,
                            new BlockHitResult(Vec3.atCenterOf(at).add(0, 0.5, 0), Direction.UP, at, false));
                        anchors++;
                    }
                    endAnchor();
                }
            }
        }

        private void endAnchor() {
            anchorAt = null;
            anchorReady = tick + 20;
            stillSince = tick;
            enter(State.NEUTRAL);
        }

        /** Beside the player at their feet, closer to them than to the bot, in its reach. */
        private @Nullable BlockPos anchorSpot(ServerLevel level, ServerPlayer player, Dummy d) {
            BlockPos feet = player.blockPosition();
            BlockPos best = null;
            double bestMargin = 0.0;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    BlockPos spot = feet.offset(dx, 0, dz);
                    if (!level.getBlockState(spot).isAir() || !level.getBlockState(spot.below()).isSolid()
                            || !level.getEntities(null, new AABB(spot)).isEmpty() || !d.isWithinBlockInteractionRange(spot, 0.0)) {
                        continue;
                    }
                    Vec3 c = Vec3.atCenterOf(spot);
                    double margin = Math.sqrt(d.distanceToSqr(c)) - Math.sqrt(player.distanceToSqr(c));
                    if (margin > bestMargin) {
                        bestMargin = margin;
                        best = spot;
                    }
                }
            }
            return best;
        }

        /**
         * In the air: off the ground as the game has it, or with their feet clearly above the block
         * below (the game's on-ground flag comes from the player's own game, a tick or two late).
         */
        private static boolean inAir(ServerLevel level, ServerPlayer player) {
            // Nothing under any part of their hitbox (an edge of a crater block counts as ground)
            return !player.onGround() || level.noCollision(player, player.getBoundingBox().move(0, -0.05, 0));
        }

        /** The ground under the player: their feet, or the first solid block below them in the air. */
        private static BlockPos ground(ServerLevel level, ServerPlayer player) {
            BlockPos feet = player.blockPosition();
            for (int i = 0; i < 4 && level.getBlockState(feet.below()).isAir(); i++) {
                feet = feet.below();
            }
            return feet;
        }

        /** A crystal can go on {@code base}: obsidian or bedrock, air above, no one in the way. */
        private static boolean crystalFits(ServerLevel level, BlockPos base) {
            BlockState s = level.getBlockState(base);
            return (s.is(Blocks.OBSIDIAN) || s.is(Blocks.BEDROCK)) && level.getBlockState(base.above()).isAir()
                && level.getEntities(null, new AABB(base.above()).expandTowards(0, 1, 0)).isEmpty();
        }

        private static Vec3 top(BlockPos base) {
            return new Vec3(base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 0.5);
        }

        /** Not a spot that would hurt the bot more than the player (Edo). */
        private static boolean fair(ServerLevel level, Vec3 at, ServerPlayer player, Dummy d) {
            float toPlayer = blast(level, at, player);
            return toPlayer > 0.0f && blast(level, at, d) <= toPlayer;
        }

        /** The obsidian nearest the player that takes a crystal, in the bot's reach; null = none. */
        private @Nullable BlockPos nearestObsidian(ServerLevel level, ServerPlayer player, Dummy d) {
            BlockPos feet = ground(level, player);
            BlockPos best = null;
            double bestDist = Double.MAX_VALUE;
            for (int dy = -2; dy <= 1; dy++) {
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        BlockPos base = feet.offset(dx, dy, dz);
                        if (!crystalFits(level, base) || !d.isWithinBlockInteractionRange(base, 0.0)) {
                            continue;
                        }
                        Vec3 at = top(base);
                        double dist = player.distanceToSqr(at);
                        if (dist < bestDist && fair(level, at, player, d)) {
                            bestDist = dist;
                            best = base;
                        }
                    }
                }
            }
            return best;
        }

        /** Where new obsidian goes: on the ground right around the player, nearest them, a fair spot; null = nowhere. */
        private @Nullable BlockPos newObsidian(ServerLevel level, ServerPlayer player, Dummy d) {
            BlockPos feet = ground(level, player);
            BlockPos best = null;
            double bestScore = Double.MAX_VALUE;
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (dx == 0 && dz == 0 || Math.abs(dx) + Math.abs(dz) > 3) {
                        continue;
                    }
                    BlockPos spot = feet.offset(dx, 0, dz);
                    if (!level.getBlockState(spot).isAir() || !level.getBlockState(spot.below()).isSolid()
                            || !level.getBlockState(spot.above()).isAir()
                            || !level.getEntities(null, new AABB(spot).expandTowards(0, 2, 0)).isEmpty()
                            || !d.isWithinBlockInteractionRange(spot, 0.0)) {
                        continue;
                    }
                    Vec3 at = top(spot);
                    if (!fair(level, at, player, d)) {
                        continue;
                    }
                    // Nearest the player; between equals, the one further from the bot
                    double score = player.distanceToSqr(at) - 0.01 * d.distanceToSqr(at);
                    if (score < bestScore) {
                        bestScore = score;
                        best = spot;
                    }
                }
            }
            return best;
        }

        private void placeObsidian(ServerLevel level, ServerPlayer player, Dummy d, BlockPos spot) {
            if (nearestObsidian(level, player, d) != null) {
                wastedObsidian++;
            }
            int slot = slot(d, Items.OBSIDIAN);
            if (slot >= 0 && use(d, level, slot, spot.below())) {
                obsidianPlaced++;
            }
        }

        /**
         * One action in a combo: break a crystal by the player (not one that would hurt the bot more);
         * else a crystal on the obsidian nearest them; else new obsidian when there is none.
         */
        private void crystalAction(ServerLevel level, ServerPlayer player, Dummy d, boolean combo) {
            lastFight = tick;
            EndCrystal target = null;
            float most = 0.0f;
            for (EndCrystal c : level.getEntitiesOfClass(EndCrystal.class, player.getBoundingBox().inflate(5.0))) {
                if (!d.isWithinEntityInteractionRange(c, 0.0)) {
                    continue;
                }
                float toPlayer = blast(level, c.position(), player);
                if (toPlayer > most && blast(level, c.position(), d) <= toPlayer) {
                    most = toPlayer;
                    target = c;
                }
            }
            if (target != null) {
                if (blast(level, target.position(), d) > blast(level, target.position(), player)) {
                    badCrystals++;
                }
                int sword = sword(d);
                if (sword >= 0) {
                    select(d, sword);
                }
                d.attack(target);
                d.swing(InteractionHand.MAIN_HAND);
                botCrystals++;
                if (combo) {
                    comboCrystals++;
                    comboCrystalsNow++;
                }
                // On a player on the ground for longer than its reaction allows: a crystal it shouldn't have
                if (tick - playerGroundSince > reactionMs / 50.0 * 1.15 + 2) {
                    groundCrystals++;
                }
                if (lastCrystalTick >= 0) {
                    minCrystalGap = Math.min(minCrystalGap, tick - lastCrystalTick);
                }
                lastCrystalTick = tick;
                return;
            }
            BlockPos base = nearestObsidian(level, player, d);
            int crystals = slot(d, Items.END_CRYSTAL);
            if (base != null && crystals >= 0) {
                use(d, level, crystals, base);
            } else if (base == null && slot(d, Items.OBSIDIAN) >= 0) {
                BlockPos o = newObsidian(level, player, d);
                if (o != null) {
                    placeObsidian(level, player, d, o);
                }
            }
        }

        /** Walks along {@code fwd} (forward 1, back -1), strafing sideways by {@code strafe}. */
        private void walk(Dummy d, Vec3 fwd, double forward, double strafe) {
            if (!d.onGround()) {
                return;
            }
            Vec3 side = new Vec3(-fwd.z, 0, fwd.x).scale(strafeSign * strafe * 0.15);
            Vec3 v = fwd.scale(forward * WALK).add(side);
            boolean moving = forward != 0.0 || strafe != 0.0;
            d.setDeltaMovement(v.x, d.horizontalCollision && moving ? 0.42 : d.getDeltaMovement().y, v.z);
        }

        /** The hotbar slot holding {@code item}, -1 = none. */
        private static int slot(Dummy d, Item item) {
            for (int s = 0; s < 9; s++) {
                if (d.getInventory().getItem(s).is(item)) {
                    return s;
                }
            }
            return -1;
        }

        private static int sword(Dummy d) {
            for (int s = 0; s < 9; s++) {
                if (d.getInventory().getItem(s).is(net.minecraft.tags.ItemTags.SWORDS)) {
                    return s;
                }
            }
            return -1;
        }

        private static int hotbarTotem(Dummy d) {
            return slot(d, Items.TOTEM_OF_UNDYING);
        }

        private static int find(Dummy d, Item item, int from, int to) {
            for (int s = from; s < to; s++) {
                if (d.getInventory().getItem(s).is(item)) {
                    return s;
                }
            }
            return -1;
        }

        private static int countIn(Dummy d, Item item, int from, int to) {
            int n = 0;
            for (int s = from; s < to; s++) {
                ItemStack st = d.getInventory().getItem(s);
                if (st.is(item)) {
                    n += st.getCount();
                }
            }
            return n;
        }

        private static void select(Dummy d, int slot) {
            if (d.getInventory().getSelectedSlot() != slot) {
                if (d.isUsingItem()) {
                    d.stopUsingItem();
                }
                d.getInventory().setSelectedSlot(slot);
            }
        }

        /** Right-clicks the top of {@code on} with the hotbar slot's item, as a player would; true if it did something. */
        private static boolean use(Dummy d, ServerLevel level, int slot, BlockPos on) {
            select(d, slot);
            InteractionResult r = d.gameMode.useItemOn(d, level, d.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(on).add(0, 0.5, 0), Direction.UP, on, false));
            return r.consumesAction();
        }

        /** What a crystal at {@code at} would do to {@code who}, after armour, in either ruleset. */
        static float blast(ServerLevel level, Vec3 at, net.minecraft.world.entity.player.Player who) {
            if (dev.ranastudios.crystal.rules.DelveWorld.on(level)) {
                return dev.ranastudios.crystal.rules.DelveCombat.crystalEstimate(level, at, who);
            }
            double radius = 12.0;
            double dist = Math.sqrt(who.distanceToSqr(at)) / radius;
            if (dist > 1.0) {
                return 0.0f;
            }
            double seen = net.minecraft.world.level.ServerExplosion.getSeenPercent(at, who);
            double impact = (1.0 - dist) * seen;
            float raw = (float) ((impact * impact + impact) / 2.0 * 7.0 * radius + 1.0);
            return DrillManager.afterArmour(level, who, level.damageSources().explosion(null, null), raw);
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

        /** Dev only: the bot stops fighting (it still re-totems). */
        boolean disarmed;

        /** Dev only: the weakened bot keeps one totem in hand and one in the hotbar, nothing in its inventory. */
        void weakenForTest() {
            Dummy d = bot;
            if (d == null) {
                return;
            }
            disarmed = true;
            Inventory inv = d.getInventory();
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
            d.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            d.setHealth(4.0f);
        }

        /**
         * hits landed, sprint hits, combos, combos that lifted the player, crystals in those, all combo
         * crystals, crystals on a player on the ground, crystals that hurt the bot more, first action after
         * a hit (ticks), shortest gap between crystals (ticks), obsidian placed, obsidian placed with some
         * already there, anchors set off, last re-totem (ticks), gapples eaten, inventories opened.
         */
        int[] botStatsForTest() {
            return new int[]{hitsLanded, sprintHits, combos, airCombos, airComboCrystals, comboCrystals, groundCrystals,
                badCrystals, firstAction, minCrystalGap == Integer.MAX_VALUE ? -1 : minCrystalGap, obsidianPlaced,
                wastedObsidian, anchors, lastRetotem, gapples, inventories};
        }
    }

    private static volatile @Nullable Run current;

    static @Nullable Run current() {
        return current;
    }
}
