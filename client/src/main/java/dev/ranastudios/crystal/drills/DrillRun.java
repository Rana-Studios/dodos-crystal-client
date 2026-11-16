package dev.ranastudios.crystal.drills;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * One attempt at a drill. The {@link DrillManager} owns the lifecycle
 * (setup, countdown, running, results, reset); a run only says what happens
 * while running and when it's over. Only the run decides that a drill has
 * ended: the HUD never does.
 */
public interface DrillRun {
    /** Built at setup and rebuilt on every reset. */
    Arena arena();

    /** First running tick, right after the countdown. */
    default void start(ServerLevel level, ServerPlayer player, BlockPos origin) {}

    /** Every running tick; {@code tick} counts from 0. True = the drill is over. */
    boolean tick(ServerLevel level, ServerPlayer player, BlockPos origin, int tick);

    /** Normalised result, 0 to 100. Read once, after {@link #tick} returned true. */
    int score();

    /** One line while running. Temporary: the drill HUD (M3) replaces it. */
    Component status(int tick);
}
