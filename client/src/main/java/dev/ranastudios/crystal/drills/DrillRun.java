package dev.ranastudios.crystal.drills;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * One attempt at a drill. The {@link DrillManager} owns the lifecycle
 * (setup, countdown, running, results, reset); a run says what happens while
 * running and when it's over. Only the run decides that a drill has ended:
 * the HUD never does.
 */
public interface DrillRun {
    /** One HUD or results line: a translation key and a formatted value. */
    record Stat(String label, String value) {}

    /** A HUD field; {@code record} = it just reached a new high for this run, so it flashes. */
    record Field(String label, String value, boolean record) {}

    /** Built at setup and rebuilt on every reset. */
    Arena arena();

    /**
     * False for drills with no score and no end (Freeplay, D-48): no 3-2-1, the
     * run starts at once and only stops when the player restarts or leaves.
     */
    default boolean countdown() {
        return true;
    }

    /**
     * The drill's player was about to die (no totem left): instead of dying, the
     * drill restarts (Freeplay with Take damage on). False = they die normally.
     */
    default boolean restartsOnDeath() {
        return false;
    }

    /**
     * The drill's player was about to die (no totem left): instead of dying, the
     * run ends and shows its results (no drill since Refill went, D-77). Asked after {@link #restartsOnDeath}.
     */
    default boolean endsOnDeath() {
        return false;
    }

    /** With {@link #endsOnDeath}: the player would have died; the next tick should end the run. */
    default void playerDied() {}

    /** The run is replaced (restart) or the world closes: remove what it added outside the arena (dummies). */
    default void stop(ServerLevel level) {}

    /** The player takes no damage and no knockback for the whole drill. */
    default boolean protectsPlayer() {
        return false;
    }

    /** Right after the arena reset and teleport: loadout, effects. */
    /**
     * After the arena reset and the teleport. {@code kit} is the world kit,
     * already in the player's inventory (slot → stack), or null when the world
     * has none and the drill should hand out its own items.
     */
    default void setup(ServerLevel level, ServerPlayer player, BlockPos origin, java.util.@org.jspecify.annotations.Nullable Map<Integer, net.minecraft.world.item.ItemStack> kit) {}

    /** The player loaded a kit mid-drill (already in the inventory): a drill that refills kit slots follows the new kit. */
    default void kitLoaded(ServerPlayer player, java.util.Map<Integer, net.minecraft.world.item.ItemStack> kit) {}

    /** First running tick, right after the countdown. */
    default void start(ServerLevel level, ServerPlayer player, BlockPos origin) {}

    /** Every running tick; {@code tick} counts from 0. True = the drill is over. */
    boolean tick(ServerLevel level, ServerPlayer player, BlockPos origin, int tick);

    /** CCC: a translation key shown big in place of WIN/LOSS (the winner), or null. */
    default java.lang.@org.jspecify.annotations.Nullable String headline() {
        return null;
    }

    /** AI Combat: true = the player won, false = lost, null = a drill with a score (D-48). */
    default java.lang.@org.jspecify.annotations.Nullable Boolean won() {
        return null;
    }

    /** Normalised result, 0 to 100. Read once, after {@link #tick} returned true. */
    int score();

    /** What the HUD pill shows; at most four fields. */
    List<Field> hud(int tick);

    /** The results screen's stats, in order. */
    List<Stat> results();

    // Events while running (server thread), from CC's hooks into Minecraft

    default void blockChanged(ServerLevel level, BlockPos pos, BlockState state) {}

    default void crystalPlaced(ServerLevel level, EndCrystal crystal) {}

    default void crystalBroken(ServerLevel level, EndCrystal crystal, Entity breaker) {}

    /** A respawn anchor took a charge (glowstone), in either ruleset. */
    default void anchorCharged(ServerLevel level, BlockPos pos) {}

    /** A respawn anchor is about to go off; its blast follows in the same tick. */
    default void anchorDetonated(ServerLevel level, BlockPos pos) {}

    /**
     * The drill protected its player from a blow: what it would have taken,
     * after armour (Delve's or vanilla's armour and enchantments), in health.
     */
    default void damageBlocked(float wouldTake) {}
}
