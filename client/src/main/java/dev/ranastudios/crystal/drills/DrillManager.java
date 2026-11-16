package dev.ranastudios.crystal.drills;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.practice.PracticeSession;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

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
    private static final int COUNTDOWN_TICKS = 60;

    public enum State { WAITING, COUNTDOWN, RUNNING, RESULTS }

    private static @Nullable DrillManager instance;

    private final MinecraftServer server;
    private final Drill drill;
    private JsonObject settings;
    private @Nullable DrillRun run;
    private State state = State.WAITING;
    private int tick;
    private int lastScore = -1;

    private DrillManager(MinecraftServer server, Drill drill, JsonObject settings) {
        this.server = server;
        this.drill = drill;
        this.settings = settings;
    }

    public static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            PracticeSession.Snapshot s = PracticeSession.current();
            if (s == null || !server.isSingleplayer()) {
                return;
            }
            Drills.get(s.preset()).filter(Drill::built).ifPresentOrElse(
                d -> instance = new DrillManager(server, d, Drills.clean(d, s.settings())),
                () -> LOGGER.warn("Crystal: practice world {} has no built drill '{}'", s.worldId(), s.preset()));
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> instance = null);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (instance != null && instance.server == server) {
                instance.state = State.WAITING;
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (instance != null && instance.server == server) {
                instance.tick();
            }
        });
    }

    /** Server thread only. Null when this isn't a practice world. */
    public static @Nullable DrillManager get() {
        return instance;
    }

    public State state() {
        return state;
    }

    public int lastScore() {
        return lastScore;
    }

    private @Nullable ServerPlayer player() {
        var players = server.getPlayerList().getPlayers();
        return players.isEmpty() ? null : players.getFirst();
    }

    /** New run from the top. {@code newSettings} = changed in the Drill menu; null keeps the current ones. */
    public void restart(@Nullable JsonObject newSettings) {
        if (newSettings != null) {
            settings = Drills.clean(drill, newSettings);
        }
        ServerPlayer player = player();
        if (player == null) {
            state = State.WAITING;
            return;
        }
        ServerLevel level = server.overworld();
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
        player.teleportTo(level, spawn.x, spawn.y, spawn.z, Set.<Relative>of(), run.arena().spawnYaw(), 0.0f, true);
        state = State.COUNTDOWN;
        tick = 0;
        LOGGER.info("Crystal drill {}: reset, countdown", drill.id());
    }

    private void tick() {
        ServerPlayer player = player();
        if (player == null) {
            return;
        }
        // Fabric's JOIN fires before the player is in the player list: start on the first tick they are
        if (state == State.WAITING || run == null) {
            restart(null);
            return;
        }
        switch (state) {
            case WAITING, RESULTS -> {}
            case COUNTDOWN -> {
                int left = (COUNTDOWN_TICKS - tick + 19) / 20;
                if (tick % 20 == 0) {
                    player.displayClientMessage(Component.literal(Integer.toString(left)), true);
                }
                if (++tick >= COUNTDOWN_TICKS) {
                    state = State.RUNNING;
                    tick = 0;
                    run.start(server.overworld(), player, ORIGIN);
                    LOGGER.info("Crystal drill {}: running", drill.id());
                }
            }
            case RUNNING -> {
                boolean over = run.tick(server.overworld(), player, ORIGIN, tick);
                if (tick % 2 == 0) {
                    player.displayClientMessage(run.status(tick), true);
                }
                tick++;
                if (over) {
                    lastScore = Math.clamp(run.score(), 0, 100);
                    state = State.RESULTS;
                    player.displayClientMessage(Component.translatable("crystal.drill.finished", lastScore), true);
                    PracticeSession.post(new PracticeSession.Event.Finished(lastScore));
                    LOGGER.info("Crystal drill {}: finished, score {}", drill.id(), lastScore);
                }
            }
        }
    }
}
