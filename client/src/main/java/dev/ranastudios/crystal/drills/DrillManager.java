package dev.ranastudios.crystal.drills;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.practice.PracticeSession;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.world.InteractionResult;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.ItemStack;
import dev.ranastudios.crystal.kits.KitStacks;
import dev.ranastudios.crystal.protocol.kit.Kit;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runs the practice world's drill on the integrated server: setup, 3-2-1
 * countdown, running, results; restart resets the arena and counts down again.
 * Pausing the game pauses the integrated server, so the drill timer freezes
 * with it for free. One instance per practice server, server thread only.
 */
public final class DrillManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Arenas sit well above the void preset's stone platform at y 64. */
    public static final BlockPos ORIGIN = new BlockPos(0, 100, 0);
    public static final int COUNTDOWN_TICKS = 60;
    /** The HUD updates at 10 Hz. */
    private static final int HUD_INTERVAL = 2;

    private static volatile @Nullable DrillManager instance;

    private final MinecraftServer server;
    private final Drill drill;
    private JsonObject settings;
    private @Nullable DrillRun run;
    private PracticeSession.Phase state = PracticeSession.Phase.WAITING;
    private int tick;
    private int lastScore = -1;

    private DrillManager(MinecraftServer server, Drill drill, JsonObject settings) {
        this.server = server;
        this.drill = drill;
        this.settings = settings;
    }

    /** The selected kit as it is right now (it can change while the world is open); null = none or unreadable. */
    private @Nullable Map<Integer, ItemStack> selectedKit() {
        String json = PracticeSession.kitJson();
        if (json == null) {
            return null;
        }
        try {
            Kit k = Kit.fromJsonString(json);
            Map<Integer, ItemStack> stacks = KitStacks.stacks(k, server.registryAccess(), k.delve());
            return stacks.isEmpty() ? null : stacks;
        } catch (RuntimeException e) {
            LOGGER.warn("Crystal: selected kit unreadable, drill items instead", e);
            return null;
        }
    }

    public static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            PracticeSession.Snapshot s = PracticeSession.current();
            if (s == null || !server.isSingleplayer()) {
                return;
            }
            // Worlds made before M4 too: no "has made the advancement" lines in a practice world's chat
            server.overworld().getGameRules().set(net.minecraft.world.level.gamerules.GameRules.SHOW_ADVANCEMENT_MESSAGES, false, server);
            // A drill its ruleset doesn't allow (a hand-edited crystal.json) is treated like one not built
            Drills.get(s.preset()).filter(Drill::built).filter(d -> d.allows(s.ruleset())).ifPresentOrElse(
                d -> instance = new DrillManager(server, d, Drills.clean(d, s.settings())),
                () -> LOGGER.warn("Crystal: practice world {} has no built drill '{}' for ruleset {}", s.worldId(), s.preset(), s.ruleset()));
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            DrillManager m = instance;
            if (m != null && m.server == server && m.run != null) {
                m.run.stop(server.overworld());
            }
            instance = null;
            DrillClicks.stop();
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            DrillManager m = instance;
            if (m != null && m.server == server) {
                m.state = PracticeSession.Phase.WAITING;
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            DrillManager m = instance;
            if (m != null && m.server == server) {
                m.tick();
            }
        });
        // A drill that restarts on death: no death screen, no drops, the run starts again
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            DrillManager m = instance;
            if (m == null || m.run == null || !(m.run.restartsOnDeath() || m.run.endsOnDeath()) || !(entity instanceof ServerPlayer p)
                    || p.level().getServer() != m.server || p != m.player()) {
                return true;
            }
            // This fires before Minecraft looks for a totem: with one in hand it's a pop, not a death
            if (p.getMainHandItem().is(net.minecraft.world.item.Items.TOTEM_OF_UNDYING)
                    || p.getOffhandItem().is(net.minecraft.world.item.Items.TOTEM_OF_UNDYING)) {
                return true;
            }
            p.setHealth(p.getMaxHealth());
            if (!m.run.restartsOnDeath()) {
                // A drill that ends on death: the run ends, with its results, and no death screen
                if (m.state == PracticeSession.Phase.RUNNING) {
                    m.run.playerDied();
                }
                LOGGER.info("Crystal drill {}: the player died, the run ends", m.drill.id());
                return false;
            }
            m.server.execute(() -> m.restart(null));
            LOGGER.info("Crystal drill {}: the player died, restarting", m.drill.id());
            return false;
        });
        // Hands still during the 3-2-1: nothing placed, used, hit or broken. Before this, obsidian placed
        // on the spot during the countdown stayed there and the drill could never count a cycle.
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> frozen(player) ? InteractionResult.FAIL : InteractionResult.PASS);
        UseItemCallback.EVENT.register((player, level, hand) -> frozen(player) ? InteractionResult.FAIL : InteractionResult.PASS);
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> frozen(player) ? InteractionResult.FAIL : InteractionResult.PASS);
        // Crosshair Placement (D-77): a left-click is a shot, never the start of breaking the wall
        AttackBlockCallback.EVENT.register((player, level, hand, pos, dir) -> frozen(player) || CrosshairTargets.frozen()
            ? InteractionResult.FAIL : InteractionResult.PASS);
    }

    /** Server thread only. Null when this isn't a practice world. */
    public static @Nullable DrillManager get() {
        return instance;
    }

    public PracticeSession.Phase state() {
        return state;
    }

    public int lastScore() {
        return lastScore;
    }

    private @Nullable ServerPlayer player() {
        var players = server.getPlayerList().getPlayers();
        return players.isEmpty() ? null : players.getFirst();
    }

    /**
     * The drill's player during the countdown. Asked on both sides: the client
     * refuses before sending anything (no block flickering in and out), the
     * server refuses whatever arrives anyway.
     */
    public static boolean frozen(net.minecraft.world.entity.player.Player player) {
        if (player.level().isClientSide()) {
            return PracticeSession.active() && PracticeSession.hud().phase() == PracticeSession.Phase.COUNTDOWN
                && player == net.minecraft.client.Minecraft.getInstance().player;
        }
        DrillManager m = instance;
        return m != null && m.state == PracticeSession.Phase.COUNTDOWN && player.level().getServer() == m.server && player == m.player();
    }

    // ------------------------------------------------------------------ hooks from mixins

    /** The drill's player takes no damage or knockback, for drills that ask for it. */
    public static boolean protects(Entity entity) {
        DrillManager m = instance;
        return m != null && m.run != null && m.run.protectsPlayer() && entity instanceof ServerPlayer p
            && p.level().getServer() == m.server && p == m.player();
    }

    private static @Nullable DrillRun running(Level level) {
        DrillManager m = instance;
        return m != null && m.state == PracticeSession.Phase.RUNNING && level instanceof ServerLevel s
            && s.getServer() == m.server ? m.run : null;
    }

    public static void blockChanged(Level level, BlockPos pos, BlockState state) {
        DrillRun r = running(level);
        if (r != null) {
            r.blockChanged((ServerLevel) level, pos.immutable(), state);
        }
    }

    public static void crystalPlaced(Level level, EndCrystal crystal) {
        DrillRun r = running(level);
        if (r != null) {
            r.crystalPlaced((ServerLevel) level, crystal);
        }
    }

    public static void crystalBroken(Level level, EndCrystal crystal, Entity breaker) {
        DrillRun r = running(level);
        if (r != null) {
            r.crystalBroken((ServerLevel) level, crystal, breaker);
        }
    }

    public static void anchorCharged(Level level, BlockPos pos) {
        DrillRun r = running(level);
        if (r != null) {
            r.anchorCharged((ServerLevel) level, pos.immutable());
        }
    }

    public static void anchorDetonated(Level level, BlockPos pos) {
        DrillRun r = running(level);
        if (r != null) {
            r.anchorDetonated((ServerLevel) level, pos.immutable());
        }
    }

    /**
     * The drill's player was protected from a blow (vanilla rules): the drill hears
     * what it would have taken after armour and enchantments, as vanilla works it out
     * (without wearing the armour down).
     */
    public static void damageBlocked(Entity entity, net.minecraft.world.damagesource.DamageSource source, float amount) {
        DrillRun r = protectedRun(entity);
        if (r == null || !(entity instanceof ServerPlayer p) || !(p.level() instanceof ServerLevel level)) {
            return;
        }
        r.damageBlocked(afterArmour(level, p, source, amount));
    }

    /**
     * What a blow does to {@code p} after difficulty, armour and enchantments, as vanilla works
     * it out (without wearing the armour down).
     */
    public static float afterArmour(ServerLevel level, net.minecraft.world.entity.LivingEntity p,
                                    net.minecraft.world.damagesource.DamageSource source, float amount) {
        float f = amount;
        if (source.scalesWithDifficulty()) {
            switch (level.getDifficulty()) {
                case PEACEFUL -> f = 0.0f;
                case EASY -> f = Math.min(f / 2.0f + 1.0f, f);
                case HARD -> f = f * 3.0f / 2.0f;
                default -> {}
            }
        }
        if (!source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_ARMOR)) {
            f = net.minecraft.world.damagesource.CombatRules.getDamageAfterAbsorb(p, f, source, p.getArmorValue(),
                (float) p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS));
        }
        if (!source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_ENCHANTMENTS)) {
            float protection = net.minecraft.world.item.enchantment.EnchantmentHelper.getDamageProtection(level, p, source);
            if (protection > 0.0f) {
                f = net.minecraft.world.damagesource.CombatRules.getDamageAfterMagicAbsorb(f, protection);
            }
        }
        return Math.max(0.0f, f);
    }

    /** The drill's player was protected from a Delve blow already worked out after Delve's armour. */
    public static void delveDamageBlocked(Entity entity, float afterArmour) {
        DrillRun r = protectedRun(entity);
        if (r != null) {
            r.damageBlocked(Math.max(0.0f, afterArmour));
        }
    }

    private static @Nullable DrillRun protectedRun(Entity entity) {
        DrillManager m = instance;
        return protects(entity) && m != null && m.state == PracticeSession.Phase.RUNNING ? m.run : null;
    }

    /**
     * Puts {@code slot} in the player's hand on the server and on their screen. Setting it on
     * the server alone leaves the screen showing the old slot while the server uses the new
     * one: in Refill (D-52) that killed a player holding a totem the server thought was a sword.
     */
    public static void select(ServerPlayer player, int slot) {
        player.getInventory().setSelectedSlot(slot);
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket(slot));
    }

    /** A kit was loaded on this server (the Kits screen or the hotkey); the running drill hears about it. */
    public static void kitLoaded(ServerPlayer player, Map<Integer, ItemStack> kit) {
        DrillManager m = instance;
        if (m != null && m.run != null && player == m.player()) {
            m.run.kitLoaded(player, kit);
        }
    }

    // ------------------------------------------------------------------ lifecycle

    /** New run from the top. {@code newSettings} = changed in the Drill menu; null keeps the current ones. */
    public void restart(@Nullable JsonObject newSettings) {
        if (newSettings != null) {
            settings = Drills.clean(drill, newSettings);
        }
        DrillClicks.stop();
        ServerPlayer player = player();
        if (player == null) {
            state = PracticeSession.Phase.WAITING;
            return;
        }
        ServerLevel level = server.overworld();
        if (run != null) {
            run.stop(level);
        }
        run = drill.newRun(settings);
        run.arena().reset(level, ORIGIN);
        player.setGameMode(GameType.SURVIVAL);
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(5.0f);
        player.removeAllEffects();
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0;
        Vec3 spawn = run.arena().spawn().add(Vec3.atLowerCornerOf(ORIGIN));
        player.teleportTo(level, spawn.x, spawn.y, spawn.z, Set.<Relative>of(), run.arena().spawnYaw(), run.arena().spawnPitch(), true);
        Map<Integer, ItemStack> kit = selectedKit();
        if (kit != null) {
            KitStacks.apply(player, kit, false);
        }
        run.setup(level, player, ORIGIN, kit);
        tick = 0;
        if (run.countdown()) {
            state = PracticeSession.Phase.COUNTDOWN;
            LOGGER.info("Crystal drill {}: reset, countdown", drill.id());
        } else {
            // No score, no end (Freeplay): straight in
            state = PracticeSession.Phase.RUNNING;
            DrillClicks.start();
            run.start(level, player, ORIGIN);
            LOGGER.info("Crystal drill {}: reset, running (no countdown)", drill.id());
        }
        publish();
    }

    private void tick() {
        ServerPlayer player = player();
        if (player == null) {
            return;
        }
        // Fabric's JOIN fires before the player is in the player list: start on the first tick they are
        if (state == PracticeSession.Phase.WAITING || run == null) {
            restart(null);
            return;
        }
        switch (state) {
            case WAITING, RESULTS -> {}
            case COUNTDOWN -> {
                if (++tick >= COUNTDOWN_TICKS) {
                    state = PracticeSession.Phase.RUNNING;
                    tick = 0;
                    // A clean arena at "go", whatever happened during the countdown
                    run.arena().reset(server.overworld(), ORIGIN);
                    DrillClicks.start();
                    run.start(server.overworld(), player, ORIGIN);
                    LOGGER.info("Crystal drill {}: running", drill.id());
                }
                publish();
            }
            case RUNNING -> {
                boolean over = run.tick(server.overworld(), player, ORIGIN, tick);
                tick++;
                if (over) {
                    DrillClicks.stop();
                    lastScore = Math.clamp(run.score(), 0, 100);
                    state = PracticeSession.Phase.RESULTS;
                    PracticeSession.post(new PracticeSession.Event.Finished(drill.id(), lastScore, run.results(), run.won(), run.headline()));
                    LOGGER.info("Crystal drill {}: finished, score {}", drill.id(), lastScore);
                    publish();
                } else if (tick % HUD_INTERVAL == 0) {
                    publish();
                }
            }
        }
    }

    private void publish() {
        List<DrillRun.Field> fields = run == null || state == PracticeSession.Phase.WAITING ? List.of() : run.hud(tick);
        int countdown = state == PracticeSession.Phase.COUNTDOWN ? COUNTDOWN_TICKS - tick : 0;
        PracticeSession.publish(new PracticeSession.Hud(state, countdown, fields));
    }
}
