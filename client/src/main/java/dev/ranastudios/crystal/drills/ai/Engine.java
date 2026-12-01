package dev.ranastudios.crystal.drills.ai;

import dev.ranastudios.crystal.drills.Dummy;
import dev.ranastudios.crystal.rules.DelveAnchors;
import dev.ranastudios.crystal.rules.DelveRules;
import dev.ranastudios.crystal.rules.DelveWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * AI Combat v1.5's engine (D-56, D-57). Every tick the bot lists the moves it could make (break a
 * crystal, its own or the opponent's; a crystal on obsidian; obsidian then a crystal; two crystals
 * on one obsidian, a d-tap; an anchor placed, charged and set off; setting off an anchor already
 * there; a sword hit), scores each by the damage it does to its target minus the damage to itself
 * with the trading rule, and works through the best one. It is held to human limits: it sees its
 * target a reaction time late, turns its head at a set speed and only clicks what it is really
 * looking at (the game's own line of sight and reach), and clicks at most a set number of times a
 * second, one action a tick. It never knows the target's health: it estimates it from the damage it
 * dealt and the pops it saw. The target can be the player or another bot (CCC).
 */
public final class Engine {
    /** The human limits; the tiers are presets of these (Stage E tunes them, D-57). */
    public record Limits(int clicks, int reactionMs, int turn, double mistakes, boolean cover) {
        public static final List<String> TIERS = List.of("lt5", "ht5", "lt4", "ht4", "lt3", "ht3", "lt2", "ht2", "lt1", "ht1");

        /** Provisional tiers around the HT4 reference from Edo's recordings (D-57). */
        public static Limits tier(String id) {
            return switch (id) {
                case "lt5" -> new Limits(4, 450, 25, 0.30, false);
                case "ht5" -> new Limits(5, 420, 30, 0.25, false);
                case "lt4" -> new Limits(8, 330, 55, 0.14, false);
                case "lt3" -> new Limits(13, 230, 110, 0.04, true);
                case "ht3" -> new Limits(14, 210, 130, 0.03, true);
                case "lt2" -> new Limits(15, 190, 150, 0.02, true);
                case "ht2" -> new Limits(16, 170, 165, 0.01, true);
                case "lt1" -> new Limits(17, 160, 175, 0.0, true);
                case "ht1" -> new Limits(18, 150, 180, 0.0, true);
                default -> new Limits(12, 250, 90, 0.05, true); // HT4: Edo's recordings
            };
        }
    }

    /** What the engine did, for the self test and CCC. */
    public static final class Stats {
        public int actions, crystalsPlaced, crystalsBroken, stolen, dtaps, obsidian, anchorsPlaced, anchorsCharged, anchorsSetOff, hits;
        public int sameTickChargeSetOff, setOffWithSword, waitedForAim, plansDropped, inventories, swaps, gapples, covers, pearls, xp, saves;
        public final Map<String, Integer> modes = new HashMap<>();
        /** D-75: paths planned, obsidian bridged, pearls thrown because there was no way on foot. */
        public int paths, bridges, pathPearls;
        public int idleMax, disengages, openersBroken, boxes, defensive, switches, litAnchors, towers;
        public int maxClicksInASecond, minStealTicks = -1;
        public float maxTurn;
        public final Set<String> itemsUsed = new HashSet<>();
        public final List<Integer> retotemTicks = new ArrayList<>();
        public double minY = Double.MAX_VALUE;
    }

    private enum Kind { OBSIDIAN, CRYSTAL, ANCHOR, CHARGE, SET_OFF, COVER }

    private sealed interface Step permits Break, Use, Hit, BreakAt, Throw {}

    /** Break the crystal with this id. */
    private record Break(int id) implements Step {}

    /** Break the crystal sitting on {@code base} (the one this plan just placed). */
    private record BreakAt(BlockPos base) implements Step {}

    /** Right-click {@code click}: for OBSIDIAN and ANCHOR the block goes to {@code result}. */
    private record Use(Kind kind, BlockPos click, BlockPos result) implements Step {}

    private record Hit() implements Step {}

    /** Throw a pearl ({@code pearl}) or an XP bottle, looking that way. */
    private record Throw(boolean pearl, float yaw, float pitch) implements Step {}

    /** A move: its steps and what it would do. */
    private record Option(List<Step> steps, float toTarget, float toSelf, int popsTarget, int popsSelf, boolean killsSelf, String label, @Nullable BlockPos spot) {}

    private record Seen(Vec3 pos, boolean air, int tick) {}

    private static final float POP = 10.0f;
    private static final int INVENTORY_TICKS = 12;
    private static final int EAT_BELOW = 16;

    private final Dummy self;
    private final Limits limits;
    private final Map<Integer, ItemStack> kit;
    private final Supplier<@Nullable LivingEntity> target;
    private final int targetKitTotems;
    private final RandomSource random = RandomSource.create();
    public final Stats stats = new Stats();

    private int tick;
    private double tokens;
    private final ArrayDeque<Integer> clicks = new ArrayDeque<>();
    private final ArrayDeque<Seen> seen = new ArrayDeque<>();
    private float yaw, pitch;
    private final ArrayDeque<Step> plan = new ArrayDeque<>();
    private String planLabel = "";
    private int planStarted;
    private int aimWait;
    private final Map<Integer, Integer> crystalSeen = new HashMap<>();
    private final Set<Integer> ownCrystals = new HashSet<>();
    private final Map<BlockPos, Integer> lastBreakOn = new HashMap<>();
    private int lastActionTick = -1;
    /** Spots it couldn't get its aim on: left alone for 2 s. */
    private final Map<BlockPos, Integer> unreachable = new HashMap<>();
    private int lastChargeTick = -100;
    // Defence
    private int inventoryUntil = -1;
    private boolean eating;
    private int gappleCount;
    private int offPopTick = -1;
    private boolean mainPopped;
    private int lastSelected = -1;
    private boolean lastSelectedTotem;
    // What it knows of the target
    private float lifeGuess = 20.0f;
    private int popsSeen;
    // Movement
    private int strafeSign = 1;
    private int strafeFlip;
    private int stuck;
    /** Dev only: no attacks (it still defends itself). */
    public boolean disarmed;

    public Engine(Dummy self, Limits limits, Map<Integer, ItemStack> kit, Supplier<@Nullable LivingEntity> target, int targetKitTotems) {
        this.self = self;
        this.limits = limits;
        this.kit = kit;
        this.target = target;
        this.targetKitTotems = targetKitTotems;
        this.yaw = self.getYRot();
        this.pitch = self.getXRot();
        this.tokens = capacity();
    }

    public Limits limits() {
        return limits;
    }

    private double capacity() {
        return limits.clicks * 0.55;
    }

    private int reactionTicks() {
        return Math.max(1, Math.round(limits.reactionMs / 50.0f));
    }

    /** One tick of the bot. */
    public void tick(ServerLevel level) {
        tick++;
        LivingEntity t = target.get();
        if (self.isDeadOrDying() || self.isRemoved()) {
            return;
        }
        stats.minY = Math.min(stats.minY, self.getY());
        tokens = Math.min(capacity(), tokens + limits.clicks * 0.45 / 20.0);
        while (!clicks.isEmpty() && clicks.peekFirst() <= tick - 20) {
            clicks.removeFirst();
        }
        if (t != null && !t.isRemoved()) {
            seen.addLast(new Seen(t.position(), inAir(level, t), tick));
            while (seen.size() > reactionTicks() + 1) {
                seen.removeFirst();
            }
            int pops = Pops.seen(t.getUUID(), level.getServer().getTickCount() - reactionTicks());
            if (pops > popsSeen) {
                popsSeen = pops;
                lifeGuess = popLife(level);
            }
            lifeGuess = Math.min(20.0f, lifeGuess + 0.05f);
        }
        for (EndCrystal c : level.getEntitiesOfClass(EndCrystal.class, self.getBoundingBox().inflate(8.0))) {
            crystalSeen.putIfAbsent(c.getId(), tick);
        }
        float life = self.getHealth() + self.getAbsorptionAmount();
        if (lastLife >= 0.0f && life < lastLife - 0.01f) {
            lastHurt = tick;
        }
        lastLife = life;
        if (!seen.isEmpty()) {
            Seen first = seen.peekFirst();
            if (first.air() || first.pos().distanceTo(stillAt) > 1.0) {
                stillAt = first.pos();
                stillSince = tick;
            }
        }
        Vec3 mv = self.getDeltaMovement();
        if (mv.x * mv.x + mv.z * mv.z > 0.0025) {
            lastBusy = tick; // walking somewhere isn't idle
        }
        if (t != null && !disengaging && inventoryUntil < tick && !eating && mode != Mode.WALK_IN && self.distanceTo(t) < 6.0) {
            stats.idleMax = Math.max(stats.idleMax, tick - Math.max(Math.max(lastActionTick, lastBusy), 0));
        }
        defend(level);
        if (inventoryUntil >= tick || eating) {
            // An open inventory or eating: no fighting
            look(t == null ? null : t.getEyePosition());
            if (inventoryUntil >= tick) {
                self.setDeltaMovement(0, self.getDeltaMovement().y, 0);
            }
            return;
        }
        if (t == null || t.isRemoved() || t.isDeadOrDying() || disarmed || seen.isEmpty()) {
            look(t == null ? null : t.getEyePosition());
            return;
        }
        Seen s = seen.peekFirst();
        Damage.Body tb = Damage.Body.of(t).at(s.pos());
        if (!plan.isEmpty() && !disengaging && openerStart >= 0) {
            // It rethinks every tick: a ledge or a height change drops what it was doing at once
            boolean heightNow = ground(level, self.blockPosition()).getY() != ground(level, BlockPos.containing(tb.pos())).getY();
            Mode now = phase == Phase.OPENER ? (heightNow ? null : Mode.OPENER) : decide(level, t, tb);
            if (now == null) {
                phase = Phase.MIDGAME;
                stats.openersBroken++;
                drop();
                stats.switches++;
            } else if (now != mode && (ledgeMode(now) || ledgeMode(mode))) {
                drop();
                stats.switches++;
            }
        }
        if (plan.isEmpty() && tokens >= 1.0 && lastActionTick != tick) {
            choose(level, t, tb);
        }
        Vec3 aim = plan.isEmpty() ? s.pos().add(0, t.getEyeHeight(), 0) : aimPoint(level, plan.peekFirst(), t);
        if (aim == null) {
            drop();
            aim = s.pos().add(0, t.getEyeHeight(), 0);
        }
        if (towerFrom != null && plan.isEmpty()) {
            // Mid-jump while towering: already looking down at where the obsidian goes
            aim = Vec3.atCenterOf(towerFrom.below()).add(0, 0.5, 0);
        }
        look(aim);
        move(level, t, s, aim);
        if (!plan.isEmpty() && tokens >= 1.0 && lastActionTick != tick) {
            act(level, t, tb);
        }
    }


    // ------------------------------------------------------------------ the fight script (Edo, D-58)

    /** What the bot is doing, by the fight script. */
    public enum Mode { OPENER, DISENGAGE, RUN_UP, ANCHOR_FEET, SAVE, HIT_CRYSTAL, BLOW_THEIRS, ANCHOR_TRADE, DTAP, SAFE_ANCHOR, WALK_IN, COMBO, ENDGAME }

    private enum Phase { OPENER, MIDGAME, ENDGAME }

    private Phase phase = Phase.OPENER;
    private Mode mode = Mode.OPENER;
    private boolean aggressive;
    private int openerStep;
    private int openerStart = -1;
    private int stepStart;
    private int anchorsAtStep;
    private int totemsAtOpener;
    private boolean followSpam;
    private @Nullable BlockPos theirObsidian, theirAnchor;
    private int theirObsidianAt, theirAnchorAt;
    private final Map<BlockPos, Integer> ownBlocks = new HashMap<>();
    private int pearlTick = -100;
    private boolean wantXp;
    /** Nothing in reach or sight: walk in toward the target, into its hole if it's in one. */
    private boolean reposition;
    private @Nullable BlockPos towerFrom;
    // The way to the target (D-75): the path, the step being walked, and how it steers this tick
    private @Nullable List<PathFinder.Node> path;
    private int pathIndex;
    private int pathPlanned = -100;
    private @Nullable BlockPos pathGoal;
    private @Nullable Vec3 nav;
    private boolean navJump;
    private double navBest = Double.MAX_VALUE;
    private int navProgress;
    private int navFails;
    private int lastBusy;
    /** Where it walks to on its own (a wall to box against); null = it moves by the fight. */
    private @Nullable Vec3 walkTo;
    private int walkUntil;
    private final List<BlockPos> box = new ArrayList<>();
    private int boxFails;
    private int defensiveUntil = -1;
    /** The level the fight started on: where a pearl out has to land. */
    private int surfaceY = Integer.MIN_VALUE;
    private boolean disengaging;
    private int disengageStep;
    private int disengageCooldown;
    private int lastHurt = -100;
    private float lastLife = -1.0f;
    private Vec3 stillAt = Vec3.ZERO;
    private int stillSince;

    /** The tier this bot plays like: the named tier whose clicks are nearest (custom AI Combat settings count as the nearest tier). */
    private int tierIndex() {
        int best = 3;
        int diff = Integer.MAX_VALUE;
        for (int i = 0; i < Limits.TIERS.size(); i++) {
            int d = Math.abs(Limits.tier(Limits.TIERS.get(i)).clicks() - limits.clicks());
            if (d < diff) {
                diff = d;
                best = i;
            }
        }
        return best;
    }

    /** Good = HT4 and up (Edo's line for safe anchors and covers). */
    private boolean good() {
        return tierIndex() >= 3;
    }

    /** The opener by tier (Edo): LT5 to early HT4 aggressive, HT4 50/50, LT3 to LT2 defensive, HT2 and up aggressive. */
    private boolean aggressiveOpener() {
        int i = tierIndex();
        if (i < 3 || i >= 7) {
            return true;
        }
        return i == 3 ? random.nextBoolean() : false;
    }

    /** A block appeared or changed near the fight: the target's obsidian or anchors (their saves) are remembered for 5 s. */
    public void blockChanged(BlockPos pos, BlockState state) {
        LivingEntity t = target.get();
        if (t == null || ownBlocks.containsKey(pos) || pos.distToCenterSqr(t.position()) > 9.0) {
            return;
        }
        if (state.is(Blocks.OBSIDIAN)) {
            theirObsidian = pos.immutable();
            theirObsidianAt = tick;
        } else if (state.is(Blocks.RESPAWN_ANCHOR)) {
            theirAnchor = pos.immutable();
            theirAnchorAt = tick;
        }
    }

    private static boolean nearLedge(ServerLevel level, BlockPos ground) {
        // Within 2 blocks the ground drops by a block or more
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                BlockPos b = ground.offset(dx, -1, dz);
                if (level.getBlockState(b).isAir() && level.getBlockState(b.above()).isAir()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Its worst armour piece: 1 = new, 0 = breaking. */
    private float armour() {
        float worst = 1.0f;
        for (EquipmentSlot s : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack a = self.getItemBySlot(s);
            if (!a.isEmpty() && a.isDamageableItem()) {
                worst = Math.min(worst, 1.0f - (float) a.getDamageValue() / a.getMaxDamage());
            }
        }
        return worst;
    }

    /** The midgame and endgame rules, top to bottom; the first that fits wins (Edo, D-58). */
    private Mode decide(ServerLevel level, LivingEntity t, Damage.Body tb) {
        BlockPos myG = ground(level, self.blockPosition());
        BlockPos tG = ground(level, BlockPos.containing(tb.pos()));
        int height = myG.getY() - tG.getY();
        double dist = Math.sqrt(Math.pow(self.getX() - tb.pos().x, 2) + Math.pow(self.getZ() - tb.pos().z, 2));
        boolean far = dist > 4.5;
        int lead = totems() - Math.max(0, targetKitTotems - popsSeen);
        boolean still = tick - stillSince >= 20;
        if (disengaging || armour() <= 0.3f && tick >= disengageCooldown) {
            return Mode.DISENGAGE;
        }
        if (height <= -1) {
            return nearLedge(level, tG) ? Mode.RUN_UP : Mode.ANCHOR_FEET;
        }
        if (height >= 1) {
            return Mode.SAVE;
        }
        if (tick < defensiveUntil) {
            // Couldn't box in twice: fight defensively, 4 to 5 blocks away
            return good() ? Mode.SAFE_ANCHOR : Mode.DTAP;
        }
        if (phase == Phase.ENDGAME) {
            return nearLedge(level, tG) && dist <= 4.0 ? Mode.ANCHOR_FEET : Mode.ENDGAME;
        }
        if (theirObsidian != null && tick - theirObsidianAt < 100 && level.getBlockState(theirObsidian).is(Blocks.OBSIDIAN)) {
            return Mode.HIT_CRYSTAL;
        }
        if (theirAnchor != null && tick - theirAnchorAt < 100 && level.getBlockState(theirAnchor).is(Blocks.RESPAWN_ANCHOR)) {
            return Mode.BLOW_THEIRS;
        }
        if (lead >= 2) {
            return Mode.ANCHOR_TRADE;
        }
        if (lead <= -2) {
            return good() && far ? Mode.SAFE_ANCHOR : Mode.DTAP;
        }
        if (far) {
            return good() ? Mode.SAFE_ANCHOR : Mode.WALK_IN;
        }
        if (still) {
            return Mode.DTAP;
        }
        return tierIndex() >= 4 ? Mode.COMBO : Mode.ANCHOR_TRADE;
    }

    private static boolean is(Option o, String... labels) {
        for (String l : labels) {
            if (o.label().equals(l)) {
                return true;
            }
        }
        return false;
    }

    /** The moves a mode allows. */
    private List<Option> allowed(List<Option> options, Mode m, ServerLevel level, Damage.Body tb) {
        BlockPos tG = ground(level, BlockPos.containing(tb.pos()));
        List<Option> out = switch (m) {
            case RUN_UP -> options.stream().filter(o -> is(o, "crystal", "dtap", "obsidian", "break", "steal", "hit crystal", "pillar")).toList();
            case ANCHOR_FEET -> options.stream().filter(o -> is(o, "pillar") || is(o, "anchor", "anchor there", "safe anchor") && o.spot() != null
                && Math.abs(o.spot().getX() - tG.getX()) <= 1 && Math.abs(o.spot().getZ() - tG.getZ()) <= 1).toList();
            case SAVE -> {
                List<Option> saves = options.stream().filter(o -> is(o, "save")).toList();
                yield !saves.isEmpty() ? saves : options.stream().filter(o -> is(o, "anchor", "anchor there", "safe anchor")
                    && o.spot() != null && o.spot().getY() == tG.getY()).toList();
            }
            case HIT_CRYSTAL -> options.stream().filter(o -> is(o, "hit crystal", "steal", "break")).toList();
            case BLOW_THEIRS -> options.stream().filter(o -> is(o, "anchor there") && theirAnchor != null && theirAnchor.equals(o.spot())).toList();
            case ANCHOR_TRADE -> options.stream().filter(o -> is(o, "anchor", "anchor there", "break", "steal")).toList();
            case DTAP, ENDGAME -> {
                List<Option> d = options.stream().filter(o -> is(o, "dtap", "break", "steal")).toList();
                yield d.stream().anyMatch(o -> is(o, "dtap")) ? d : options.stream().filter(o -> is(o, "crystal", "obsidian", "break", "steal")).toList();
            }
            case SAFE_ANCHOR -> options.stream().filter(o -> is(o, "safe anchor")).toList();
            case WALK_IN -> options.stream().filter(o -> is(o, "break", "steal")).toList();
            case COMBO -> {
                List<Option> c = options.stream().filter(o -> is(o, "combo")).toList();
                yield !c.isEmpty() ? c : options.stream().filter(o -> is(o, "dtap", "break", "steal")).toList();
            }
            default -> List.of();
        };
        return out;
    }

    /** The fight script: refill comes first (in defend), then the opener, midgame or endgame (Edo, D-58). */
    private @Nullable Option script(ServerLevel level, LivingEntity t, Damage.Body tb, List<Option> options) {
        // Steering along a path holds only while the script keeps choosing to walk it (navigate sets it again)
        nav = null;
        towerFrom = null;
        if (openerStart < 0) {
            surfaceY = ground(level, self.blockPosition()).getY();
            openerStart = tick;
            stepStart = tick;
            aggressive = aggressiveOpener();
            totemsAtOpener = totems();
            anchorsAtStep = stats.anchorsSetOff;
        }
        if (phase == Phase.OPENER && (totemsAtOpener - totems() >= 3 || tick - openerStart > 900)) {
            phase = Phase.MIDGAME;
        }
        if (phase == Phase.OPENER) {
            // A ledge (either of them a block or more above the other) ends the opener at once
            int height = ground(level, self.blockPosition()).getY() - ground(level, BlockPos.containing(tb.pos())).getY();
            if (height != 0) {
                phase = Phase.MIDGAME;
                stats.openersBroken++;
            }
        }
        if (phase != Phase.OPENER && totems() <= 2) {
            phase = Phase.ENDGAME;
        }
        mode = phase == Phase.OPENER ? Mode.OPENER : decide(level, t, tb);
        stats.modes.merge(phase == Phase.OPENER ? "opener " + (aggressive ? "aggressive " : "defensive ") + openerStep : mode.name(), 1, Integer::sum);
        if (mode != Mode.DISENGAGE) {
            // A lit anchor or a crystal in reach that hits hard goes off before anything new is placed (Edo; crystals: D-56)
            int lead = totems() - Math.max(0, targetKitTotems - popsSeen);
            Option lit = pick(options.stream().filter(o -> (is(o, "anchor there") && o.steps().size() == 1 || is(o, "steal", "break"))
                && (o.popsTarget() > 0 || o.toTarget() >= 6.0f) && (o.toSelf() <= o.toTarget() || lead >= 2)).toList(), lead >= 2);
            if (lit != null) {
                stats.litAnchors++;
                return lit;
            }
        }
        if (mode != Mode.DISENGAGE && outOfAmmo()) {
            // No crystals and no anchors left (Edo, D-71): what's already down still goes off, then it walks in and
            // uses the sword. Never stands still (pearls, XP and mending stay with disengage, above)
            Option m = pick(options.stream().filter(o -> is(o, "anchor there", "break", "steal")).toList(), false);
            if (m == null) {
                m = options.stream().filter(o -> is(o, "hit")).findFirst().orElse(null);
            }
            reposition = m == null;
            if (m != null) {
                nav = null;
                return m;
            }
            return navigate(level, tb.pos());
        }
        Option best;
        if (mode == Mode.OPENER) {
            best = opener(level, t, tb, options);
        } else if (mode == Mode.DISENGAGE) {
            return disengage(level, t, tb, options);
        } else {
            best = pick(allowed(options, mode, level, tb), mode == Mode.ANCHOR_TRADE);
        }
        if (best == null && mode != Mode.WALK_IN && !(mode == Mode.OPENER && openerStep == 1)) {
            // Last resort: it can't settle on anything, so it anchors (Edo); never idle
            best = pick(options.stream().filter(o -> is(o, "anchor", "anchor there", "safe anchor")).toList(), true);
        }
        if (best == null && tick - Math.max(lastActionTick, 0) > 10) {
            // Half a second without acting: the best move of any kind
            best = pick(options, false);
        }
        // Nothing it can reach or see: it walks in until something is (never idle)
        reposition = best == null && mode != Mode.WALK_IN && tick - Math.max(lastActionTick, 0) > 10;
        if (best == null && (reposition || mode == Mode.WALK_IN)) {
            // Nothing to do from here: find the way to them (D-75)
            return navigate(level, tb.pos());
        }
        nav = null;
        return best;
    }

    /**
     * The way to the target when nothing is in reach (D-75): plans a path ({@link PathFinder}) and walks it, jumping
     * up single blocks and dropping down; a bridge or a tower step returns the obsidian placement as the move. The
     * path is planned again every 2 s, when the target has moved off its end, and after 1.5 s without getting closer.
     * Twice 1.5 s without getting closer and no way found: a pearl towards them, as a last resort.
     */
    private @Nullable Option navigate(ServerLevel level, Vec3 to) {
        BlockPos goal = ground(level, BlockPos.containing(to));
        BlockPos feet = self.blockPosition();
        double d = Math.hypot(to.x - self.getX(), to.z - self.getZ()) + Math.max(0, goal.getY() - feet.getY());
        if (d < navBest - 0.5) {
            navBest = d;
            navProgress = tick;
            navFails = 0;
        }
        boolean noProgress = tick - navProgress > 30;
        towerFrom = null;
        if (self.onGround() && (path == null || tick - pathPlanned > 40 || pathGoal == null || pathGoal.distManhattan(goal) > 2 || noProgress)) {
            if (noProgress) {
                navFails++;
                navProgress = tick;
                navBest = d;
            }
            path = PathFinder.find(blocks(level), feet.getX(), feet.getY(), feet.getZ(), goal.getX(), goal.getY(), goal.getZ(), 2.5,
                Math.min(count(Items.OBSIDIAN, 0, 9), 16));
            pathIndex = 1;
            pathPlanned = tick;
            pathGoal = goal;
            stats.paths++;
        }
        if (navFails >= 2 && (path == null || path.size() <= 1) && slot(Items.ENDER_PEARL) >= 0 && tick - pearlTick > 60) {
            // Last resort: no way there on foot, so a pearl to where they stand
            Throw th = pearlAt(level, Vec3.atBottomCenterOf(goal));
            if (th != null) {
                navFails = 0;
                stats.pathPearls++;
                nav = null;
                return new Option(List.of(th), 0.0f, 0.0f, 0, 0, false, "path pearl", goal);
            }
        }
        navJump = false;
        if (path == null) {
            // No way found and no closer place: the old walk-in (and circling) takes over
            return null;
        }
        nav = Vec3.ZERO;
        while (pathIndex < path.size()) {
            PathFinder.Node n = path.get(pathIndex);
            double dx = n.x() + 0.5 - self.getX(), dz = n.z() + 0.5 - self.getZ();
            if (n.move() != PathFinder.Move.TOWER && dx * dx + dz * dz < 0.09 && Math.abs(self.getY() - n.y()) < 0.6) {
                pathIndex++;
                continue;
            }
            double l = Math.sqrt(dx * dx + dz * dz);
            Vec3 dir = l > 1.0E-3 ? new Vec3(dx / l, 0, dz / l) : Vec3.ZERO;
            switch (n.move()) {
                case BRIDGE -> {
                    BlockPos spot = new BlockPos(n.x(), n.y() - 1, n.z());
                    if (!level.getBlockState(spot).isSolid()) {
                        // Stand at the edge and place the block it walks on next
                        BlockPos click = support(level, spot);
                        if (click == null || !placeable(level, spot) || slot(Items.OBSIDIAN) < 0) {
                            path = null; // can't place there after all: plan again
                            nav = null;
                            return null;
                        }
                        stats.bridges++;
                        return new Option(List.of(new Use(Kind.OBSIDIAN, click, spot)), 0.0f, 0.0f, 0, 0, false, "bridge", spot);
                    }
                    nav = dir;
                }
                case TOWER -> {
                    BlockPos under = new BlockPos(n.x(), n.y() - 1, n.z());
                    if (level.getBlockState(under).isSolid()) {
                        pathIndex++; // placed: on to the next step
                        continue;
                    }
                    if ((Math.abs(dx) > 0.15 || Math.abs(dz) > 0.15) && self.onGround()) {
                        // Over the spot first, the whole body inside its column (it is 0.6 wide), slowing as it gets there
                        nav = dir.scale(Math.min(1.0, l * 2.0));
                        return null;
                    }
                    // Jump, and place obsidian under its own feet at the top of the jump (looking down at it meanwhile)
                    towerFrom = under;
                    if (self.onGround()) {
                        self.setDeltaMovement(0, 0.42, 0);
                        return null;
                    }
                    if (self.getY() >= under.getY() + 1.0 && placeable(level, under)) {
                        towerFrom = null;
                        stats.towers++;
                        return new Option(List.of(new Use(Kind.OBSIDIAN, under.below(), under)), 0.0f, 0.0f, 0, 0, false, "tower", under);
                    }
                }
                case UP -> {
                    nav = dir;
                    navJump = l < 1.2;
                }
                default -> nav = dir;
            }
            return null;
        }
        // At the end of the way: close enough, the fight takes over
        nav = null;
        return null;
    }

    /** The level as the path finder sees it: solid to stand on, open to stand in. */
    private static PathFinder.Blocks blocks(ServerLevel level) {
        return new PathFinder.Blocks() {
            private final BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();

            @Override
            public boolean solid(int x, int y, int z) {
                BlockState st = level.getBlockState(p.set(x, y, z));
                return st.isFaceSturdy(level, p, Direction.UP);
            }

            @Override
            public boolean open(int x, int y, int z) {
                BlockState st = level.getBlockState(p.set(x, y, z));
                return st.getCollisionShape(level, p).isEmpty() && st.getFluidState().isEmpty() && !st.is(Blocks.FIRE);
            }
        };
    }

    private void nextOpenerStep(int steps) {
        openerStep++;
        stepStart = tick;
        anchorsAtStep = stats.anchorsSetOff;
        if (openerStep >= steps) {
            phase = Phase.MIDGAME;
        }
    }

    /**
     * The opener (Edo, D-58). Aggressive: an anchor trade, a ledge dash (pearl to the deepest point),
     * then obsidian at its feet height and crystal spam until they save themselves or are level, then
     * an anchor; or, with no room for obsidian, an anchor on top of the nearest ledge. Defensive: stay
     * 4 to 5 blocks away, a safe anchor, a pearl anywhere but the deepest point, then save its ledge
     * twice (an anchor at its feet level, set off with a glowstone save).
     */
    private @Nullable Option opener(ServerLevel level, LivingEntity t, Damage.Body tb, List<Option> options) {
        BlockPos myG = ground(level, self.blockPosition());
        BlockPos tG = ground(level, BlockPos.containing(tb.pos()));
        if (aggressive) {
            switch (openerStep) {
                case 0 -> {
                    if (stats.anchorsSetOff > anchorsAtStep || tick - stepStart > 200) {
                        nextOpenerStep(4);
                        return null;
                    }
                    return pick(options.stream().filter(o -> is(o, "anchor", "anchor there")).toList(), true);
                }
                case 1 -> {
                    if (pearlTick >= stepStart && tick - pearlTick > 30 || tick - stepStart > 100) {
                        nextOpenerStep(4);
                        followSpam = placeable(level, self.blockPosition().relative(facing(tb))) && slot(Items.OBSIDIAN) >= 0;
                        return null;
                    }
                    if (pearlTick >= stepStart) {
                        return null;
                    }
                    BlockPos deepest = standable(level, tG, 5, true, 0, 5);
                    Throw th = deepest == null ? null : pearlAt(level, Vec3.atBottomCenterOf(deepest));
                    if (th == null) {
                        nextOpenerStep(4);
                        return null;
                    }
                    return new Option(List.of(th), 0.0f, 0.0f, 0, 0, false, "ledge dash", deepest);
                }
                case 2 -> {
                    boolean level0 = myG.getY() == tG.getY();
                    boolean saved = theirObsidian != null && theirObsidianAt >= stepStart || theirAnchor != null && theirAnchorAt >= stepStart;
                    if (followSpam && (level0 || saved || tick - stepStart > 160) || !followSpam && stats.anchorsSetOff > anchorsAtStep || tick - stepStart > 240) {
                        nextOpenerStep(4);
                        return null;
                    }
                    if (followSpam) {
                        return pick(options.stream().filter(o -> is(o, "crystal", "dtap", "obsidian", "break", "steal")).toList(), false);
                    }
                    // No room for obsidian: an anchor on top of the nearest ledge, its legs behind the ledge
                    return pick(options.stream().filter(o -> is(o, "anchor", "anchor there") && o.spot() != null && o.spot().getY() > myG.getY()).toList(), true);
                }
                default -> {
                    if (stats.anchorsSetOff > anchorsAtStep || tick - stepStart > 200) {
                        nextOpenerStep(4);
                        return null;
                    }
                    return pick(options.stream().filter(o -> is(o, "anchor", "anchor there", "safe anchor")).toList(), true);
                }
            }
        }
        switch (openerStep) {
            case 0 -> {
                if (stats.anchorsSetOff > anchorsAtStep || tick - stepStart > 240) {
                    nextOpenerStep(4);
                    return null;
                }
                return pick(options.stream().filter(o -> is(o, "safe anchor")).toList(), false);
            }
            case 1 -> {
                if (pearlTick >= stepStart && tick - pearlTick > 30 || tick - stepStart > 100) {
                    nextOpenerStep(4);
                    return null;
                }
                if (pearlTick >= stepStart) {
                    return null;
                }
                BlockPos bait = standable(level, tG, 7, false, 4, 7);
                Throw th = bait == null ? null : pearlAt(level, Vec3.atBottomCenterOf(bait));
                if (th == null) {
                    nextOpenerStep(4);
                    return null;
                }
                return new Option(List.of(th), 0.0f, 0.0f, 0, 0, false, "bait pearl", bait);
            }
            default -> {
                // Saving its ledge: an anchor at its own feet level, set off behind a glowstone save, twice
                if (stats.anchorsSetOff > anchorsAtStep || tick - stepStart > 240) {
                    nextOpenerStep(4);
                    return null;
                }
                return pick(options.stream().filter(o -> is(o, "safe anchor") && o.spot() != null && o.spot().getY() == myG.getY()
                    && o.spot().distSqr(self.blockPosition()) <= 9).toList(), false);
            }
        }
    }

    /**
     * Disengaging (Edo, D-58): pearl out only when the throw lands on the surface (the level the fight
     * started on); otherwise box in with obsidian on the player's side and both sides. While it waits
     * and mends it re-boxes whenever a box block is gone or the player is within 2 blocks. Two failed
     * box attempts (nothing could be placed) and it stops disengaging and fights defensively. It mends
     * with XP only after waiting to see what the player does, and ends when the player pushes again
     * (unboxed) or the armour is mended.
     */
    private @Nullable Option disengage(ServerLevel level, LivingEntity t, Damage.Body tb, List<Option> options) {
        if (!disengaging) {
            disengaging = true;
            disengageStep = 0;
            stepStart = tick;
            boxFails = 0;
            box.clear();
            stats.disengages++;
        }
        double dist = self.position().distanceTo(t.position());
        boolean boxed = !box.isEmpty() && box.stream().noneMatch(b -> level.getBlockState(b).isAir());
        if (armour() >= 0.8f || disengageStep > 0 && dist < 3.0 && tick - stepStart > 40
                || slot(Items.EXPERIENCE_BOTTLE) < 0 && count(Items.EXPERIENCE_BOTTLE, 9, 36) == 0) {
            // Mended, or pushed again out in the open: back to the midgame
            endDisengage(false);
            return null;
        }
        // Keep boxing: a box block gone
        if (disengageStep > 0 && !box.isEmpty() && !boxed) {
            disengageStep = 0;
        }
        switch (disengageStep) {
            case 0 -> {
                if (box.isEmpty() && boxFails == 0 && walkTo == null) {
                    BlockPos up = standable(level, self.blockPosition(), 10, false, 3, 10);
                    Throw th = up != null && up.getY() >= surfaceY && slot(Items.ENDER_PEARL) >= 0 ? pearlAt(level, Vec3.atBottomCenterOf(up)) : null;
                    if (th != null) {
                        disengageStep = 1;
                        stepStart = tick;
                        return new Option(List.of(th), 0.0f, 0.0f, 0, 0, false, "pearl out", up);
                    }
                    // No pearl to the surface: a box, against a wall if there is one close by
                    BlockPos wall = wallSpot(level, tb);
                    if (wall != null && !wall.equals(self.blockPosition())) {
                        walkTo = Vec3.atBottomCenterOf(wall);
                        walkUntil = tick + 40;
                        return null;
                    }
                }
                if (walkTo != null) {
                    if (self.position().distanceTo(walkTo) > 0.4 && tick < walkUntil) {
                        return null; // still walking to the wall
                    }
                    walkTo = null;
                }
                // Seal every open side at feet and head height, the player's side first; the top too when they're higher
                BlockPos feet = self.blockPosition();
                Direction f = facing(tb);
                List<BlockPos> open = new ArrayList<>();
                for (Direction d : new Direction[]{f, f.getClockWise(), f.getCounterClockWise(), f.getOpposite()}) {
                    open.add(feet.relative(d));
                    open.add(feet.above().relative(d));
                }
                if (ground(level, BlockPos.containing(tb.pos())).getY() > ground(level, feet).getY()) {
                    open.add(feet.above(2));
                }
                List<Step> steps = new ArrayList<>();
                boolean missing = false;
                for (BlockPos b : open) {
                    if (!level.getBlockState(b).isAir()) {
                        continue; // the wall, or already sealed
                    }
                    missing = true;
                    if (!box.contains(b)) {
                        box.add(b);
                    }
                    BlockPos c = slot(Items.OBSIDIAN) >= 0 ? support(level, b) : null;
                    if (c != null && level.getEntities(null, new AABB(b)).isEmpty()) {
                        steps.add(new Use(Kind.OBSIDIAN, c, b));
                    }
                }
                if (!missing) {
                    // Sealed: wait for the player's answer
                    disengageStep = 1;
                    stepStart = tick;
                    return null;
                }
                if (steps.isEmpty()) {
                    if (++boxFails >= 2) {
                        // Two failed box attempts: keep fighting, defensively
                        endDisengage(true);
                    }
                    return null;
                }
                stats.boxes++;
                // One side at a time; this step runs again until every open side is sealed
                return new Option(List.of(steps.getFirst()), 0.0f, 0.0f, 0, 0, false, "box in", null);
            }
            case 1 -> {
                // Wait for the player's answer: a second with no damage
                if (tick - lastHurt > 20 && tick - stepStart > 20) {
                    disengageStep = 2;
                }
                return null;
            }
            default -> {
                if (slot(Items.EXPERIENCE_BOTTLE) < 0) {
                    // XP lives in the inventory in most kits: one trip there puts a stack in the hotbar
                    if (inventoryUntil < 0 && count(Items.EXPERIENCE_BOTTLE, 9, 36) > 0) {
                        wantXp = true;
                        inventoryUntil = tick + INVENTORY_TICKS;
                        stats.inventories++;
                    }
                    return null;
                }
                return new Option(List.of(new Throw(false, yaw, 90.0f)), 0.0f, 0.0f, 0, 0, false, "mend", null);
            }
        }
    }

    private void endDisengage(boolean defensively) {
        disengaging = false;
        walkTo = null;
        disengageCooldown = tick + 200;
        box.clear();
        if (defensively) {
            defensiveUntil = tick + 600;
            stats.defensive++;
        }
    }

    /**
     * A spot within 4 blocks with a wall at its back (solid at feet and head height on the side away
     * from the player), the most walled-in one, then the closest; its own spot when it already is one.
     */
    private @Nullable BlockPos wallSpot(ServerLevel level, Damage.Body tb) {
        Direction back = facing(tb).getOpposite();
        BlockPos best = null;
        double bestScore = -1.0;
        BlockPos here = self.blockPosition();
        for (BlockPos p0 : BlockPos.betweenClosed(here.offset(-4, -1, -4), here.offset(4, 1, 4))) {
            BlockPos p = p0.immutable();
            if (!level.getBlockState(p).isAir() || !level.getBlockState(p.above()).isAir() || !level.getBlockState(p.below()).isSolid()) {
                continue;
            }
            if (!level.getBlockState(p.relative(back)).isSolid() || !level.getBlockState(p.above().relative(back)).isSolid()) {
                continue;
            }
            int walls = 0;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                if (level.getBlockState(p.relative(d)).isSolid() && level.getBlockState(p.above().relative(d)).isSolid()) {
                    walls++;
                }
            }
            double score = walls * 10.0 - Math.sqrt(p.distSqr(here));
            if (score > bestScore) {
                bestScore = score;
                best = p;
            }
        }
        return best;
    }

    private Direction facing(Damage.Body tb) {
        Vec3 d = tb.pos().subtract(self.position());
        return Direction.getApproximateNearest(d.x, 0, d.z);
    }

    /**
     * A spot to stand on within {@code radius} of {@code around}, {@code min} to {@code max} blocks away
     * horizontally: the deepest one, or the highest one (anywhere but the deepest point).
     */
    private @Nullable BlockPos standable(ServerLevel level, BlockPos around, int radius, boolean deepest, double min, double max) {
        BlockPos best = null;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                double h = Math.sqrt(dx * dx + dz * dz);
                if (h < min || h > max) {
                    continue;
                }
                for (int dy = 3; dy >= -8; dy--) {
                    BlockPos p = around.offset(dx, dy, dz);
                    if (level.getBlockState(p).isAir() && level.getBlockState(p.above()).isAir() && level.getBlockState(p.below()).isSolid()) {
                        if (best == null || (deepest ? p.getY() < best.getY() : p.getY() > best.getY())) {
                            best = p.immutable();
                        }
                        break;
                    }
                }
            }
        }
        return best;
    }

    /** Where to look to land a pearl on {@code land}: its flight simulated (1.5 a tick, gravity 0.03, drag 0.99). */
    private @Nullable Throw pearlAt(ServerLevel level, Vec3 land) {
        if (slot(Items.ENDER_PEARL) < 0 || self.getCooldowns().isOnCooldown(new ItemStack(Items.ENDER_PEARL))) {
            return null;
        }
        Vec3 eye = self.getEyePosition();
        Vec3 d = land.subtract(eye);
        float yawTo = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90.0f;
        float bestPitch = 0.0f;
        double bestErr = Double.MAX_VALUE;
        for (float pt = -80.0f; pt <= 60.0f; pt += 1.0f) {
            Vec3 v = Vec3.directionFromRotation(pt, yawTo).scale(1.5);
            Vec3 pos = eye.subtract(0, 0.1, 0);
            for (int i = 0; i < 120; i++) {
                pos = pos.add(v);
                v = v.scale(0.99).subtract(0, 0.03, 0);
                if (v.y < 0 && pos.y <= land.y) {
                    double err = Math.sqrt(Math.pow(pos.x - land.x, 2) + Math.pow(pos.z - land.z, 2));
                    if (err < bestErr) {
                        bestErr = err;
                        bestPitch = pt;
                    }
                    break;
                }
            }
        }
        return bestErr < 1.5 ? new Throw(true, yawTo, bestPitch) : null;
    }

    /** The block between the bot and an anchor spot, where a glowstone save goes; null = none fits. */
    private @Nullable BlockPos coverSpot(ServerLevel level, BlockPos anchor) {
        Vec3 d = self.position().subtract(Vec3.atCenterOf(anchor));
        BlockPos c = anchor.relative(Direction.getApproximateNearest(d.x, 0, d.z));
        return placeable(level, c) && !self.getBoundingBox().intersects(new AABB(c)) ? c : null;
    }

    private static boolean ledgeMode(Mode m) {
        return m == Mode.RUN_UP || m == Mode.ANCHOR_FEET || m == Mode.SAVE;
    }

    private static boolean places(Kind k) {
        return k == Kind.OBSIDIAN || k == Kind.ANCHOR || k == Kind.COVER;
    }

    /** The mode it's in, for the debug log and the self test. */
    public String mode() {
        return phase == Phase.OPENER ? "opener " + (aggressive ? "aggressive" : "defensive") + " " + openerStep : mode.name().toLowerCase(java.util.Locale.ROOT);
    }

    // ------------------------------------------------------------------ choosing a move

    private void choose(ServerLevel level, LivingEntity t, Damage.Body tb) {
        List<Option> options = new ArrayList<>();
        Damage.Body me = Damage.Body.of(self);
        BlockPos feet = ground(level, BlockPos.containing(tb.pos()));
        boolean delve = DelveWorld.on(level);
        // Crystals already there: its own at once, anyone else's a reaction time after they appear
        for (EndCrystal c : level.getEntitiesOfClass(EndCrystal.class, self.getBoundingBox().inflate(6.0))) {
            if (!ownCrystals.contains(c.getId()) && tick - crystalSeen.getOrDefault(c.getId(), tick) < reactionTicks()) {
                continue;
            }
            if (!self.isWithinEntityInteractionRange(c, 0.0)) {
                continue;
            }
            options.add(option(level, List.of(new Break(c.getId())), Damage.crystal(level, c.position(), tb, 0),
                Damage.crystal(level, c.position(), me, 0), ownCrystals.contains(c.getId()) ? "break" : "steal"));
        }
        // Obsidian (or bedrock) around the target: a crystal, or a d-tap
        float bestBase = 0.0f;
        for (BlockPos b : BlockPos.betweenClosed(feet.offset(-3, -3, -3), feet.offset(3, 1, 3))) {
            BlockState st = level.getBlockState(b);
            if (!(st.is(Blocks.OBSIDIAN) || st.is(Blocks.BEDROCK)) || !crystalFits(level, b) || !self.isWithinBlockInteractionRange(b, 0.0)) {
                continue;
            }
            BlockPos base = b.immutable();
            Vec3 top = top(base);
            Damage.Hit h = Damage.crystal(level, top, tb, 1);
            Damage.Hit hs = Damage.crystal(level, top, me, 1);
            Option single = option(level, List.of(new Use(Kind.CRYSTAL, base, base.above()), new BreakAt(base)), h, hs, "crystal", base);
            options.add(single);
            bestBase = Math.max(bestBase, h.total());
            // A d-tap: the second crystal on the same block; vanilla's hit protection only lets what's above the first through
            Damage.Hit second = delve ? h : new Damage.Hit(0.0f, 0);
            options.add(option(level, List.of(new Use(Kind.CRYSTAL, base, base.above()), new BreakAt(base), new Use(Kind.CRYSTAL, base, base.above()), new BreakAt(base)),
                new Damage.Hit(h.each(), h.blows() + second.blows()), new Damage.Hit(hs.each(), hs.blows() + (delve ? hs.blows() : 0)), "dtap", base));
        }
        // New obsidian beside the target, when nothing there is as good
        if (slot(Items.OBSIDIAN) >= 0) {
            for (BlockPos sp : BlockPos.betweenClosed(feet.offset(-2, -1, -2), feet.offset(2, 0, 2))) {
                BlockPos spot = sp.immutable();
                if (spot.getX() == feet.getX() && spot.getZ() == feet.getZ() || !placeable(level, spot) || !crystalFitsAbove(level, spot)) {
                    continue;
                }
                BlockPos click = support(level, spot);
                if (click == null || !self.isWithinBlockInteractionRange(click, 0.0)) {
                    continue;
                }
                Vec3 top = top(spot);
                Damage.Hit h = Damage.crystal(level, top, tb, 2);
                if (h.total() < bestBase * 1.4f) {
                    continue;
                }
                options.add(option(level, List.of(new Use(Kind.OBSIDIAN, click, spot), new Use(Kind.CRYSTAL, spot, spot.above()), new BreakAt(spot)),
                    h, Damage.crystal(level, top, me, 2), "obsidian", spot));
            }
        }
        // Anchors: ones already there, and new ones beside the target
        int charges = delve ? 2 : 1;
        for (BlockPos ap : BlockPos.betweenClosed(feet.offset(-3, -2, -3), feet.offset(3, 2, 3))) {
            BlockPos a = ap.immutable();
            BlockState st = level.getBlockState(a);
            if (st.is(Blocks.RESPAWN_ANCHOR) && self.isWithinBlockInteractionRange(a, 0.0)) {
                int have = delve ? DelveAnchors.get(level, a) : st.getValue(RespawnAnchorBlock.CHARGE);
                List<Step> steps = have > 0 ? List.of(new Use(Kind.SET_OFF, a, a)) : List.of(new Use(Kind.CHARGE, a, a), new Use(Kind.SET_OFF, a, a));
                int c = Math.max(1, have);
                options.add(option(level, steps, Damage.anchor(level, a, tb, c, steps.size()), Damage.anchor(level, a, me, c, steps.size()), "anchor there", a));
            }
        }
        if (slot(Items.RESPAWN_ANCHOR) >= 0 && slot(Items.GLOWSTONE) >= 0) {
            for (BlockPos ap : BlockPos.betweenClosed(feet.offset(-2, -1, -2), feet.offset(2, 1, 2))) {
                BlockPos a = ap.immutable();
                if (!placeable(level, a)) {
                    continue;
                }
                BlockPos click = support(level, a);
                if (click == null || !self.isWithinBlockInteractionRange(click, 0.0)) {
                    continue;
                }
                List<Step> steps = new ArrayList<>();
                steps.add(new Use(Kind.ANCHOR, click, a));
                for (int i = 0; i < charges; i++) {
                    steps.add(new Use(Kind.CHARGE, a, a));
                }
                steps.add(new Use(Kind.SET_OFF, a, a));
                options.add(option(level, steps, Damage.anchor(level, a, tb, charges, steps.size()), Damage.anchor(level, a, me, charges, steps.size()), "anchor", a));
                // A safe anchor: glowstone between the bot and the anchor before it goes off (the Safe Anchor drill's order)
                BlockPos cover = coverSpot(level, a);
                if (cover != null && limits.cover()) {
                    BlockPos cc = support(level, cover, a);
                    if (cc != null) {
                        List<Step> safe = new ArrayList<>(steps);
                        safe.add(safe.size() - 1, new Use(Kind.COVER, cc, cover));
                        options.add(option(level, safe, Damage.anchor(level, a, tb, charges, safe.size()), new Damage.Hit(0.0f, 0), "safe anchor", a));
                    }
                }
            }
        }
        // The combo (LT3 and up): a d-tap, then an anchor next to them before they land
        List<Option> dtaps = options.stream().filter(o -> o.label().equals("dtap")).toList();
        List<Option> anchors = options.stream().filter(o -> o.label().equals("anchor")).toList();
        if (!dtaps.isEmpty() && !anchors.isEmpty()) {
            Option d = dtaps.stream().max(Comparator.comparingDouble(Option::toTarget)).orElseThrow();
            Option a = anchors.stream().max(Comparator.comparingDouble(Option::toTarget)).orElseThrow();
            List<Step> steps = new ArrayList<>(d.steps());
            steps.addAll(a.steps());
            options.add(new Option(steps, d.toTarget() + a.toTarget(), d.toSelf() + a.toSelf(), d.popsTarget() + a.popsTarget(),
                d.popsSelf() + a.popsSelf(), d.killsSelf() || a.killsSelf(), "combo", a.spot()));
        }
        // Their obsidian: hit them, crystal on it
        if (theirObsidian != null && level.getBlockState(theirObsidian).is(Blocks.OBSIDIAN) && crystalFits(level, theirObsidian)) {
            Vec3 top = top(theirObsidian);
            List<Step> steps = new ArrayList<>();
            if (sword() >= 0 && self.getAttackStrengthScale(0.5f) >= 0.9f && self.isWithinEntityInteractionRange(t, 0.0)) {
                steps.add(new Hit());
            }
            steps.add(new Use(Kind.CRYSTAL, theirObsidian, theirObsidian.above()));
            steps.add(new BreakAt(theirObsidian));
            options.add(option(level, steps, Damage.crystal(level, top, tb, 1), Damage.crystal(level, top, me, 1), "hit crystal", theirObsidian));
        }
        // Saving itself: obsidian at its feet level on the side facing the target
        BlockPos myFeet = self.blockPosition();
        Vec3 toT = tb.pos().subtract(self.position());
        BlockPos guard = myFeet.relative(Direction.getApproximateNearest(toT.x, 0, toT.z));
        if (slot(Items.OBSIDIAN) >= 0 && placeable(level, guard)) {
            BlockPos gc = support(level, guard);
            if (gc != null) {
                options.add(new Option(List.of(new Use(Kind.OBSIDIAN, gc, guard)), 0.0f, 0.0f, 0, 0, false, "save", guard));
            }
        }
        // Two above (Edo): two obsidian against the wall, a crystal on the top one (clicked on its side), broken
        BlockPos myG2 = ground(level, self.blockPosition());
        if (feet.getY() - myG2.getY() == 2 && count(Items.OBSIDIAN, 0, 9) >= 2) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos s0 = myG2.relative(d);
                BlockPos s1 = s0.above();
                if (!placeable(level, s0) || !level.getBlockState(s1).isAir() || !level.getBlockState(s0.below()).isSolid()
                        || !level.getBlockState(s1.above()).isAir() || !self.isWithinBlockInteractionRange(s0.below(), 0.0)) {
                    continue;
                }
                Vec3 top = top(s1);
                Damage.Hit h = Damage.crystal(level, top, tb, 3);
                if (h.total() <= 0.0f) {
                    continue;
                }
                options.add(option(level, List.of(new Use(Kind.OBSIDIAN, s0.below(), s0), new Use(Kind.OBSIDIAN, s0, s1),
                    new Use(Kind.CRYSTAL, s1, s1.above()), new BreakAt(s1)), h, Damage.crystal(level, top, me, 3), "pillar", s1));
            }
        }
        // A sword hit
        int sword = sword();
        if (sword >= 0 && self.getAttackStrengthScale(0.5f) >= 0.9f && self.isWithinEntityInteractionRange(t, 0.0)) {
            options.add(option(level, List.of(new Hit()), Damage.sword(level, self, self.getInventory().getItem(sword), t), new Damage.Hit(0.0f, 0), "hit"));
        }
        java.util.Map<String, Long> before = Boolean.getBoolean("crystal.aiTest") && tick % 100 == 0
            ? options.stream().collect(java.util.stream.Collectors.groupingBy(Option::label, java.util.TreeMap::new, java.util.stream.Collectors.counting())) : null;
        options.removeIf(o -> !reachable(level, o.steps().getFirst(), t));
        Option best = script(level, t, tb, options);
        if (before != null && best == null) {
            // Dev self test only: why it has nothing to do
            java.util.Map<String, Long> after = options.stream().collect(java.util.stream.Collectors.groupingBy(Option::label, java.util.TreeMap::new, java.util.stream.Collectors.counting()));
            org.slf4j.LoggerFactory.getLogger(Engine.class).info(
                "Crystal ai stuck: mode {} bot {} target {} height {} options {} -> reachable {}; hotbar/inventory crystals {}/{} anchors {}/{} obsidian {}/{} glowstone {}/{}; reposition {} tower {}",
                mode(), self.blockPosition().toShortString(), BlockPos.containing(tb.pos()).toShortString(),
                ground(level, self.blockPosition()).getY() - ground(level, BlockPos.containing(tb.pos())).getY(), before, after,
                count(Items.END_CRYSTAL, 0, 9), count(Items.END_CRYSTAL, 9, 36), count(Items.RESPAWN_ANCHOR, 0, 9), count(Items.RESPAWN_ANCHOR, 9, 36),
                count(Items.OBSIDIAN, 0, 9), count(Items.OBSIDIAN, 9, 36), count(Items.GLOWSTONE, 0, 9), count(Items.GLOWSTONE, 9, 36), reposition, towerFrom);
        }
        if (best != null) {
            plan.addAll(best.steps());
            planLabel = best.label();
            planStarted = tick;
            aimWait = 0;
        }
    }

    private Option option(ServerLevel level, List<Step> steps, Damage.Hit toTarget, Damage.Hit toSelf, String label) {
        return option(level, steps, toTarget, toSelf, label, null);
    }

    private Option option(ServerLevel level, List<Step> steps, Damage.Hit toTarget, Damage.Hit toSelf, String label, @Nullable BlockPos spot) {
        int popsT = pops(toTarget, lifeGuess, popLife(level));
        float myLife = self.getHealth() + self.getAbsorptionAmount();
        int popsS = pops(toSelf, myLife, popLife(level));
        int inHand = (self.getOffhandItem().is(Items.TOTEM_OF_UNDYING) ? 1 : 0) + (self.getMainHandItem().is(Items.TOTEM_OF_UNDYING) ? 1 : 0);
        return new Option(steps, toTarget.total(), toSelf.total(), popsT, popsS, popsS > inHand, label, spot);
    }

    /** The trading rule (Edo, D-57): ahead by 2 trades freely, even weighs both, behind by 2 is careful, the last totem never risks death. */
    private @Nullable Option pick(List<Option> options, boolean trade) {
        int mine = totems();
        int theirs = Math.max(0, targetKitTotems - popsSeen);
        int lead = mine - theirs;
        double w = lead >= 2 || trade ? 0.5 : 1.0;
        List<Option> ok = new ArrayList<>();
        for (Option o : options) {
            if (o.killsSelf() || mine <= 1 && o.popsSelf() > 0 || o.toTarget() <= 0.0f) {
                continue;
            }
            ok.add(o);
        }
        if (lead <= -2 && ok.stream().anyMatch(o -> o.popsSelf() == 0 && o.toTarget() > 0.5f)) {
            // Careful: no self-pop while another move still does damage; a trade only when it's the only option
            ok.removeIf(o -> o.popsSelf() > 0);
        }
        Comparator<Option> by = Comparator.comparingDouble(o -> value(o, w, theirs));
        ok.sort(by.reversed());
        if (ok.isEmpty() || value(ok.getFirst(), w, theirs) < 0.5) {
            return null;
        }
        if (ok.size() > 1 && random.nextDouble() < limits.mistakes && value(ok.get(1), w, theirs) > 0.5) {
            return ok.get(1);
        }
        return ok.getFirst();
    }

    private static double value(Option o, double w, int theirTotems) {
        double v = o.toTarget() - w * o.toSelf() + POP * (o.popsTarget() - w * o.popsSelf());
        if (theirTotems <= 0 && o.popsTarget() > 0) {
            v += 100.0; // no totems left that it knows of: this kills
        }
        // Longer moves take longer
        return v * (1.0 - 0.1 * (o.steps().size() - 1));
    }

    private static int pops(Damage.Hit h, float life, float popLife) {
        int n = 0;
        float l = life;
        for (int i = 0; i < h.blows(); i++) {
            l -= h.each();
            if (l <= 0.0f) {
                n++;
                l = popLife;
            }
        }
        return n;
    }

    private static float popLife(ServerLevel level) {
        // Vanilla: 1 health and 4 hearts of absorption; Delve: its Ward Stone health
        return DelveWorld.on(level) ? (float) DelveRules.get().totem.popHealth : 9.0f;
    }

    // ------------------------------------------------------------------ aiming and acting

    private @Nullable Vec3 aimPoint(ServerLevel level, Step step, LivingEntity t) {
        return switch (step) {
            case Break b -> level.getEntity(b.id()) instanceof EndCrystal c ? c.getBoundingBox().getCenter() : null;
            case BreakAt b -> {
                EndCrystal c = crystalOn(level, b.base());
                yield c == null ? (tick - planStarted > 10 ? null : top(b.base()).add(0, 0.6, 0)) : c.getBoundingBox().getCenter();
            }
            case Hit h -> t.getBoundingBox().getCenter();
            case Throw th -> self.getEyePosition().add(Vec3.directionFromRotation(th.pitch(), th.yaw()).scale(10.0));
            case Use u -> {
                Direction face = places(u.kind()) ? faceTo(u.click(), u.result()) : visibleFace(u.click());
                yield Vec3.atCenterOf(u.click()).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
            }
        };
    }

    /** Turns the head toward {@code at}, at most the tier's turn speed a tick, settling like a hand does. */
    private void look(@Nullable Vec3 at) {
        if (at != null) {
            Vec3 d = at.subtract(self.getEyePosition());
            double flat = Math.sqrt(d.x * d.x + d.z * d.z);
            float wantYaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90.0f;
            float wantPitch = (float) -(Mth.atan2(d.y, flat) * Mth.RAD_TO_DEG);
            float dy = Mth.wrapDegrees(wantYaw - yaw);
            float dp = wantPitch - pitch;
            float dist = (float) Math.sqrt(dy * dy + dp * dp);
            float step = Math.min(limits.turn, dist * 0.6f + 1.0f);
            if (dist > step) {
                dy *= step / dist;
                dp *= step / dist;
            }
            float turned = (float) Math.sqrt(dy * dy + dp * dp);
            stats.maxTurn = Math.max(stats.maxTurn, turned);
            yaw += dy;
            pitch = Mth.clamp(pitch + dp, -90.0f, 90.0f);
        }
        self.setYRot(yaw);
        self.setXRot(pitch);
        self.setYHeadRot(yaw);
        self.setYBodyRot(yaw);
    }

    /** What the bot is looking at, as the game would pick it: blocks, then entities before them, within reach. */
    private HitResult ray(ServerLevel level, double reach) {
        return ray(level, reach, Vec3.directionFromRotation(pitch, yaw));
    }

    private HitResult ray(ServerLevel level, double reach, Vec3 dir) {
        Vec3 eye = self.getEyePosition();
        Vec3 end = eye.add(dir.scale(reach));
        BlockHitResult block = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, self));
        Vec3 stop = block.getType() == HitResult.Type.MISS ? end : block.getLocation();
        EntityHitResult entity = ProjectileUtil.getEntityHitResult(self, eye, stop,
            self.getBoundingBox().expandTowards(dir.scale(reach)).inflate(1.0), e -> !e.isSpectator() && e.isPickable() && e != self,
            eye.distanceToSqr(stop));
        return entity != null ? entity : block;
    }

    private void act(ServerLevel level, LivingEntity t, Damage.Body tb) {
        Step step = plan.peekFirst();
        if (!valid(level, step)) {
            drop();
            return;
        }
        boolean entityStep = step instanceof Break || step instanceof BreakAt || step instanceof Hit;
        HitResult hit = step instanceof Throw ? BlockHitResult.miss(self.getEyePosition(), Direction.UP, self.blockPosition())
            : ray(level, entityStep ? self.entityInteractionRange() : self.blockInteractionRange());
        if (!onTarget(level, step, hit, t)) {
            stats.waitedForAim++;
            if (++aimWait > 12) {
                if (step instanceof Use u) {
                    unreachable.put(u.click(), tick + 40);
                }
                drop();
            }
            return;
        }
        if (random.nextDouble() < limits.mistakes * 0.5) {
            return; // a hesitation
        }
        aimWait = 0;
        tokens -= 1.0;
        lastActionTick = tick;
        reposition = false;
        clicks.addLast(tick);
        stats.maxClicksInASecond = Math.max(stats.maxClicksInASecond, clicks.size());
        stats.actions++;
        plan.removeFirst();
        switch (step) {
            case Break b -> breakCrystal(level, (EndCrystal) ((EntityHitResult) hit).getEntity(), tb);
            case BreakAt b -> breakCrystal(level, (EndCrystal) ((EntityHitResult) hit).getEntity(), tb);
            case Hit h -> {
                select(sword());
                use("sword");
                self.attack(t);
                dev.ranastudios.crystal.compat.Mc.swing(self, InteractionHand.MAIN_HAND);
                self.resetAttackStrengthTicker();
                stats.hits++;
            }
            case Use u -> use(level, u, (BlockHitResult) hit, tb);
            case Throw th -> {
                select(slot(th.pearl() ? Items.ENDER_PEARL : Items.EXPERIENCE_BOTTLE));
                use(th.pearl() ? "ender_pearl" : "experience_bottle");
                self.gameMode.useItem(self, level, self.getMainHandItem(), InteractionHand.MAIN_HAND);
                dev.ranastudios.crystal.compat.Mc.swing(self, InteractionHand.MAIN_HAND);
                if (th.pearl()) {
                    stats.pearls++;
                    pearlTick = tick;
                } else {
                    stats.xp++;
                }
            }
        }
    }

    private boolean onTarget(ServerLevel level, Step step, HitResult hit, LivingEntity t) {
        return switch (step) {
            case Break b -> hit instanceof EntityHitResult e && e.getEntity().getId() == b.id();
            case BreakAt b -> hit instanceof EntityHitResult e && e.getEntity() instanceof EndCrystal c && c == crystalOn(level, b.base());
            case Hit h -> hit instanceof EntityHitResult e && e.getEntity() == t;
            case Use u -> hit instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK && bh.getBlockPos().equals(u.click())
                && (!places(u.kind()) || bh.getBlockPos().relative(bh.getDirection()).equals(u.result()));
            case Throw th -> Math.abs(Mth.wrapDegrees(yaw - th.yaw())) < 2.0f && Math.abs(pitch - th.pitch()) < 2.0f;
        };
    }

    /**
     * Before choosing a move: could it get its aim on the first step from where it stands? A straight
     * line from its eyes to the aim point, as the game would pick it, within reach; and not a spot it
     * just failed to reach.
     */
    private boolean reachable(ServerLevel level, Step step, LivingEntity t) {
        if (step instanceof Throw) {
            return true;
        }
        if (step instanceof Use u && unreachable.getOrDefault(u.click(), -1) > tick) {
            return false;
        }
        Vec3 point = aimPoint(level, step, t);
        if (point == null) {
            return false;
        }
        boolean entityStep = step instanceof Break || step instanceof BreakAt || step instanceof Hit;
        Vec3 dir = point.subtract(self.getEyePosition()).normalize();
        return onTarget(level, step, ray(level, entityStep ? self.entityInteractionRange() : self.blockInteractionRange(), dir), t);
    }

    private void breakCrystal(ServerLevel level, EndCrystal c, Damage.Body tb) {
        lifeGuess -= Damage.crystal(level, c.position(), tb, 0).total();
        BlockPos base = BlockPos.containing(c.position()).below();
        if (!ownCrystals.contains(c.getId())) {
            stats.stolen++;
            int took = tick - crystalSeen.getOrDefault(c.getId(), tick);
            stats.minStealTicks = stats.minStealTicks < 0 ? took : Math.min(stats.minStealTicks, took);
        }
        Integer last = lastBreakOn.put(base, tick);
        if (last != null && tick - last <= 10) {
            stats.dtaps++;
        }
        self.attack(c);
        dev.ranastudios.crystal.compat.Mc.swing(self, InteractionHand.MAIN_HAND);
        stats.crystalsBroken++;
    }

    private void use(ServerLevel level, Use u, BlockHitResult hit, Damage.Body tb) {
        int slot = switch (u.kind()) {
            case OBSIDIAN -> slot(Items.OBSIDIAN);
            case CRYSTAL -> slot(Items.END_CRYSTAL);
            case ANCHOR -> slot(Items.RESPAWN_ANCHOR);
            case CHARGE, COVER -> slot(Items.GLOWSTONE);
            case SET_OFF -> setOffSlot();
        };
        if (slot < 0) {
            drop();
            return;
        }
        select(slot);
        ItemStack held = self.getMainHandItem();
        use(held.isEmpty() ? "empty" : net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(held.getItem()).getPath());
        if (u.kind() == Kind.SET_OFF) {
            if (lastChargeTick == tick) {
                stats.sameTickChargeSetOff++;
            }
            if (held.is(ItemTags.SWORDS)) {
                stats.setOffWithSword++;
            }
            lifeGuess -= Damage.anchor(level, u.click(), tb, 1, 0).total();
        }
        if ("save".equals(planLabel)) {
            stats.saves++;
        }
        InteractionResult r = self.gameMode.useItemOn(self, level, held, InteractionHand.MAIN_HAND, hit);
        dev.ranastudios.crystal.compat.Mc.swing(self, InteractionHand.MAIN_HAND);
        if (!r.consumesAction()) {
            drop();
            return;
        }
        switch (u.kind()) {
            case OBSIDIAN -> stats.obsidian++;
            case CRYSTAL -> {
                stats.crystalsPlaced++;
                EndCrystal c = crystalOn(level, u.click());
                if (c != null) {
                    ownCrystals.add(c.getId());
                }
            }
            case ANCHOR -> stats.anchorsPlaced++;
            case CHARGE -> {
                stats.anchorsCharged++;
                lastChargeTick = tick;
            }
            case SET_OFF -> stats.anchorsSetOff++;
            case COVER -> stats.covers++;
        }
        if (u.kind() == Kind.OBSIDIAN || u.kind() == Kind.ANCHOR || u.kind() == Kind.COVER) {
            ownBlocks.put(u.result(), tick);
        }
    }

    private void use(String item) {
        stats.itemsUsed.add(item);
    }

    private boolean valid(ServerLevel level, Step step) {
        return switch (step) {
            case Break b -> level.getEntity(b.id()) instanceof EndCrystal c && c.isAlive();
            case BreakAt b -> crystalOn(level, b.base()) != null || tick - planStarted <= 10;
            case Hit h -> self.getAttackStrengthScale(0.5f) >= 0.9f;
            case Throw th -> slot(th.pearl() ? Items.ENDER_PEARL : Items.EXPERIENCE_BOTTLE) >= 0
                && !self.getCooldowns().isOnCooldown(new ItemStack(th.pearl() ? Items.ENDER_PEARL : Items.EXPERIENCE_BOTTLE));
            case Use u -> switch (u.kind()) {
                case OBSIDIAN, ANCHOR, COVER -> placeable(level, u.result());
                case CRYSTAL -> {
                    BlockState s = level.getBlockState(u.click());
                    yield (s.is(Blocks.OBSIDIAN) || s.is(Blocks.BEDROCK)) && crystalFits(level, u.click());
                }
                case CHARGE, SET_OFF -> level.getBlockState(u.click()).is(Blocks.RESPAWN_ANCHOR);
            };
        };
    }

    private void drop() {
        if (!plan.isEmpty()) {
            stats.plansDropped++;
        }
        plan.clear();
        aimWait = 0;
    }

    // ------------------------------------------------------------------ defence (D-57; Stage C refines)

    private void defend(ServerLevel level) {
        Inventory inv = self.getInventory();
        boolean off = self.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
        int selected = inv.getSelectedSlot();
        boolean mainTotem = inv.getItem(selected).is(Items.TOTEM_OF_UNDYING);
        if (selected == lastSelected && lastSelectedTotem && !mainTotem) {
            mainPopped = true;
        }
        lastSelected = selected;
        lastSelectedTotem = mainTotem;
        if (inventoryUntil >= 0 && tick >= inventoryUntil) {
            refill();
            inventoryUntil = -1;
            return;
        }
        if (inventoryUntil >= tick) {
            return;
        }
        if (!off) {
            if (offPopTick < 0) {
                offPopTick = tick;
            }
            if (tick - offPopTick >= reactionTicks()) {
                int hotbar = -1;
                for (int s = 0; s < 9; s++) {
                    if (inv.getItem(s).is(Items.TOTEM_OF_UNDYING)) {
                        hotbar = s;
                        break;
                    }
                }
                if (eating) {
                    self.stopUsingItem();
                    eating = false;
                }
                if (mainPopped || hotbar < 0) {
                    // Both gone (or none in the hotbar): one trip to the inventory for both
                    if (count(Items.TOTEM_OF_UNDYING, 9, 36) > 0) {
                        drop();
                        inventoryUntil = tick + INVENTORY_TICKS;
                        stats.inventories++;
                    }
                } else {
                    // The off-hand straight away: the hotbar totem swapped in
                    ItemStack t = inv.getItem(hotbar);
                    self.setItemSlot(EquipmentSlot.OFFHAND, t.split(1));
                    stats.swaps++;
                    stats.retotemTicks.add(tick - offPopTick);
                    offPopTick = -1;
                }
            }
        } else {
            offPopTick = -1;
        }
        // Out of anchors, glowstone, crystals or obsidian in the hotbar with more in the inventory: refill between moves
        if (plan.isEmpty() && !eating && inventoryUntil < 0) {
            for (Item item : new Item[]{Items.RESPAWN_ANCHOR, Items.GLOWSTONE, Items.END_CRYSTAL, Items.OBSIDIAN}) {
                if (slot(item) < 0 && count(item, 9, 36) > 0) {
                    inventoryUntil = tick + INVENTORY_TICKS;
                    stats.inventories++;
                    return;
                }
            }
        }
        // Golden apples: under 8 hearts with no absorption left, between moves
        if (!eating && plan.isEmpty() && self.getHealth() < EAT_BELOW && self.getAbsorptionAmount() <= 0.0f
                && !self.hasEffect(net.minecraft.world.effect.MobEffects.REGENERATION) && offPopTick < 0) {
            int g = slot(Items.GOLDEN_APPLE);
            if (g >= 0 && !self.getCooldowns().isOnCooldown(inv.getItem(g))) {
                select(g);
                gappleCount = count(Items.GOLDEN_APPLE, 0, 36);
                self.gameMode.useItem(self, level, self.getMainHandItem(), InteractionHand.MAIN_HAND);
                eating = self.isUsingItem();
            }
        }
        if (eating && !self.isUsingItem()) {
            eating = false;
            if (count(Items.GOLDEN_APPLE, 0, 36) < gappleCount) {
                stats.gapples++;
            }
        }
    }

    /** The end of an open inventory: totems into the off-hand and the kit's hotbar totem slots, low stacks topped up. */
    private void refill() {
        Inventory inv = self.getInventory();
        if (!self.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            int from = find(Items.TOTEM_OF_UNDYING, 9, 36);
            if (from >= 0) {
                self.setItemSlot(EquipmentSlot.OFFHAND, inv.getItem(from).split(1));
                if (offPopTick >= 0) {
                    stats.retotemTicks.add(tick - offPopTick);
                }
                offPopTick = -1;
            }
        }
        for (int s = 0; s < 9; s++) {
            ItemStack want = kit.get(s);
            if (want == null || want.isEmpty() || want.is(ItemTags.SWORDS)) {
                continue;
            }
            ItemStack have = inv.getItem(s);
            while (have.isEmpty() || have.is(want.getItem()) && have.getCount() < want.getCount()) {
                int from = find(want.getItem(), 9, 36);
                if (from < 0) {
                    break;
                }
                ItemStack src = inv.getItem(from);
                if (have.isEmpty()) {
                    inv.setItem(s, src.split(Math.min(src.getCount(), want.getCount())));
                    have = inv.getItem(s);
                } else {
                    int n = Math.min(src.getCount(), want.getCount() - have.getCount());
                    have.grow(n);
                    src.shrink(n);
                }
            }
        }
        mainPopped = false;
        if (wantXp && slot(Items.EXPERIENCE_BOTTLE) < 0) {
            // Onto an empty hotbar slot, else one holding something it never uses
            int to = -1;
            for (int s = 0; s < 9 && to < 0; s++) {
                if (inv.getItem(s).isEmpty()) {
                    to = s;
                }
            }
            for (int s = 0; s < 9 && to < 0; s++) {
                ItemStack st = inv.getItem(s);
                if (st.is(Items.MACE) || st.is(Items.ELYTRA) || st.is(Items.CROSSBOW) || st.is(Items.FIREWORK_ROCKET) || st.is(Items.ARROW)
                        || st.is(Items.SHIELD) || st.is(Items.COBBLESTONE) || st.is(ItemTags.AXES) || st.is(ItemTags.PICKAXES)) {
                    to = s;
                }
            }
            int from = find(Items.EXPERIENCE_BOTTLE, 9, 36);
            if (to >= 0 && from >= 0) {
                ItemStack moved = inv.getItem(to);
                inv.setItem(to, inv.getItem(from));
                inv.setItem(from, moved);
            }
        }
        wantXp = false;
    }

    // ------------------------------------------------------------------ movement (Stage D refines)

    private void move(ServerLevel level, LivingEntity t, Seen s, Vec3 aim) {
        if (nav != null && plan.isEmpty() && walkTo == null && !disengaging) {
            // Following its way to the target (D-75); like holding forward, it keeps steering in the air,
            // so a jump up a block carries it onto the block
            boolean jump = self.onGround() && (navJump || self.horizontalCollision && nav.lengthSqr() > 0);
            double speed = self.onGround() ? 0.2 : 0.12;
            self.setDeltaMovement(nav.x * speed, jump ? 0.42 : self.getDeltaMovement().y, nav.z * speed);
            return;
        }
        if (!self.onGround()) {
            return;
        }
        if (tick >= strafeFlip) {
            strafeSign = -strafeSign;
            strafeFlip = tick + 20 + random.nextInt(21);
        }
        Vec3 to = s.pos().subtract(self.position());
        double dist = Math.sqrt(to.x * to.x + to.z * to.z);
        Vec3 fwd = dist > 1.0E-3 ? new Vec3(to.x / dist, 0, to.z / dist) : Vec3.ZERO;
        double forward;
        double reachNeed = plan.isEmpty() ? 4.0 : self.getEyePosition().distanceTo(aim);
        boolean entityStep = !plan.isEmpty() && (plan.peekFirst() instanceof Break || plan.peekFirst() instanceof BreakAt || plan.peekFirst() instanceof Hit);
        double reach = entityStep ? self.entityInteractionRange() : self.blockInteractionRange();
        if (walkTo != null) {
            Vec3 d = walkTo.subtract(self.position());
            double l = Math.sqrt(d.x * d.x + d.z * d.z);
            fwd = l > 1.0E-3 ? new Vec3(d.x / l, 0, d.z / l) : fwd;
            forward = l > 0.3 ? 1.0 : 0.0;
            boolean jumpUp = self.horizontalCollision;
            self.setDeltaMovement(fwd.x * forward * 0.2, jumpUp ? 0.42 : self.getDeltaMovement().y, fwd.z * forward * 0.2);
            return;
        }
        if (!plan.isEmpty() && !(plan.peekFirst() instanceof Throw) && reachNeed > reach - 0.3) {
            Vec3 d = aim.subtract(self.position());
            double l = Math.sqrt(d.x * d.x + d.z * d.z);
            fwd = l > 1.0E-3 ? new Vec3(d.x / l, 0, d.z / l) : fwd;
            forward = 1.0;
        } else {
            double lo = 3.0, hi = 4.0;
            if (disengaging) {
                // Boxed in (or waiting where the pearl took it): hold still
                self.setDeltaMovement(0, self.getDeltaMovement().y, 0);
                return;
            } else if (mode == Mode.SAFE_ANCHOR || tick < defensiveUntil || mode == Mode.OPENER && !aggressive && openerStep == 0) {
                lo = 4.0;
                hi = 5.0;
            } else if (reposition || mode == Mode.RUN_UP || mode == Mode.WALK_IN || mode == Mode.OPENER && aggressive) {
                lo = 0.0;
                hi = 2.5;
            }
            forward = dist > hi ? 1.0 : dist < lo ? -0.8 : 0.0;
            if (reposition && forward == 0.0) {
                // Close and still nothing worth doing (they're behind cover): circle sideways for an angle
                Vec3 around = new Vec3(-fwd.z, 0, fwd.x).scale(strafeSign * 0.2);
                self.setDeltaMovement(around.x, self.horizontalCollision ? 0.42 : self.getDeltaMovement().y, around.z);
                return;
            }
        }
        Vec3 side = new Vec3(-fwd.z, 0, fwd.x).scale(strafeSign * 0.08);
        double speed = mode == Mode.RUN_UP && forward > 0 ? 0.28 : 0.2;
        Vec3 v = fwd.scale(forward * speed).add(side);
        boolean jump = self.horizontalCollision;
        stuck = jump ? stuck + 1 : 0;
        if (stuck > 30) {
            strafeSign = -strafeSign;
            stuck = 0;
        }
        self.setDeltaMovement(v.x, jump ? 0.42 : self.getDeltaMovement().y, v.z);
    }

    // ------------------------------------------------------------------ helpers

    private static boolean inAir(ServerLevel level, LivingEntity e) {
        return !e.onGround() || level.noCollision(e, e.getBoundingBox().move(0, -0.05, 0));
    }

    private static BlockPos ground(ServerLevel level, BlockPos feet) {
        BlockPos p = feet;
        for (int i = 0; i < 4 && level.getBlockState(p.below()).isAir(); i++) {
            p = p.below();
        }
        return p;
    }

    private static Vec3 top(BlockPos base) {
        return new Vec3(base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 0.5);
    }

    private static boolean crystalFits(ServerLevel level, BlockPos base) {
        return level.getBlockState(base.above()).isAir() && crystalFitsAbove(level, base);
    }

    private static boolean crystalFitsAbove(ServerLevel level, BlockPos base) {
        return level.getEntities(null, new AABB(base.above()).expandTowards(0, 1, 0)).isEmpty();
    }

    /** A block can be placed at {@code p}: air, nobody in it. */
    private static boolean placeable(ServerLevel level, BlockPos p) {
        return level.getBlockState(p).isAir() && level.getEntities(null, new AABB(p)).isEmpty();
    }

    /** The block to click to place at {@code spot}: the one below, else a solid one beside it; null = nothing to click. */
    private @Nullable BlockPos support(ServerLevel level, BlockPos spot) {
        return support(level, spot, null);
    }

    private @Nullable BlockPos support(ServerLevel level, BlockPos spot, @Nullable BlockPos not) {
        Vec3 eye = self.getEyePosition();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (Direction d : Direction.values()) {
            BlockPos n = spot.relative(d);
            if (n.equals(not) || !level.getBlockState(n).isSolid()) {
                continue;
            }
            // The face the click lands on points back at the spot, and must face the bot
            Direction face = d.getOpposite();
            Vec3 fc = Vec3.atCenterOf(n).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
            Vec3 toEye = eye.subtract(fc);
            if (toEye.dot(new Vec3(face.getStepX(), face.getStepY(), face.getStepZ())) <= 0.0) {
                continue;
            }
            double dd = toEye.lengthSqr();
            if (dd < bestD) {
                bestD = dd;
                best = n;
            }
        }
        return best;
    }

    private static Direction faceTo(BlockPos click, BlockPos result) {
        return Direction.getApproximateNearest(result.getX() - click.getX(), result.getY() - click.getY(), result.getZ() - click.getZ());
    }

    private Direction visibleFace(BlockPos b) {
        Vec3 d = self.getEyePosition().subtract(Vec3.atCenterOf(b));
        return Direction.getApproximateNearest(d.x, d.y, d.z);
    }

    private static @Nullable EndCrystal crystalOn(ServerLevel level, BlockPos base) {
        for (EndCrystal c : level.getEntitiesOfClass(EndCrystal.class, new AABB(base.above()).inflate(0.2))) {
            return c;
        }
        return null;
    }

    private int slot(Item item) {
        for (int s = 0; s < 9; s++) {
            if (self.getInventory().getItem(s).is(item)) {
                return s;
            }
        }
        return -1;
    }

    /** Nothing left to crystal or anchor with: no crystal or anchor in the hotbar, inventory or off-hand. */
    private boolean outOfAmmo() {
        return count(Items.END_CRYSTAL, 0, 36) == 0 && count(Items.RESPAWN_ANCHOR, 0, 36) == 0
            && !self.getOffhandItem().is(Items.END_CRYSTAL) && !self.getOffhandItem().is(Items.RESPAWN_ANCHOR);
    }

    private int sword() {
        for (int s = 0; s < 9; s++) {
            if (self.getInventory().getItem(s).is(ItemTags.SWORDS)) {
                return s;
            }
        }
        return -1;
    }

    /** Setting an anchor off: a totem in hand, else an empty hand, else anything but glowstone or a sword (Edo, D-57). */
    private int setOffSlot() {
        int totem = slot(Items.TOTEM_OF_UNDYING);
        if (totem >= 0) {
            return totem;
        }
        for (int s = 0; s < 9; s++) {
            if (self.getInventory().getItem(s).isEmpty()) {
                return s;
            }
        }
        for (int s = 0; s < 9; s++) {
            ItemStack st = self.getInventory().getItem(s);
            if (!st.is(Items.GLOWSTONE) && !st.is(ItemTags.SWORDS)) {
                return s;
            }
        }
        return -1;
    }

    private void select(int s) {
        if (s >= 0 && self.getInventory().getSelectedSlot() != s) {
            if (eating) {
                self.stopUsingItem();
                eating = false;
            }
            self.getInventory().setSelectedSlot(s);
        }
    }

    private int find(Item item, int from, int to) {
        for (int s = from; s < to; s++) {
            if (self.getInventory().getItem(s).is(item)) {
                return s;
            }
        }
        return -1;
    }

    private int count(Item item, int from, int to) {
        int n = 0;
        for (int s = from; s < to; s++) {
            ItemStack st = self.getInventory().getItem(s);
            if (st.is(item)) {
                n += st.getCount();
            }
        }
        return n;
    }

    /** Its totems: inventory and both hands. */
    public int totems() {
        return count(Items.TOTEM_OF_UNDYING, 0, 36) + (self.getOffhandItem().is(Items.TOTEM_OF_UNDYING) ? self.getOffhandItem().getCount() : 0);
    }

    /** What it's doing now, for the debug log. */
    public String doing() {
        return plan.isEmpty() ? (inventoryUntil >= tick ? "inventory" : eating ? "eating" : "watching") : planLabel + " " + plan.size();
    }

    /** Totems in a kit (the opponent's, which a player can eyeball). */
    public static int kitTotems(Map<Integer, ItemStack> kit) {
        int n = 0;
        for (ItemStack s : kit.values()) {
            if (s.is(Items.TOTEM_OF_UNDYING)) {
                n += s.getCount();
            }
        }
        return n;
    }

    /** For the self test: the bot's yaw and pitch (where it looks). */
    public float yaw() {
        return yaw;
    }

}
