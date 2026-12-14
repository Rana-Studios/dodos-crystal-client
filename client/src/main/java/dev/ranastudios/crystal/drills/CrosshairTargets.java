package dev.ranastudios.crystal.drills;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Crosshair Placement (D-77): what the drill on the integrated server tells the
 * client's renderer and freeze. Practice worlds are singleplayer, so both sides
 * share this in the same game; the server writes, the client reads.
 */
public final class CrosshairTargets {
    /** How long a target stays up, in ticks (1.5 s, fixed). */
    public static final int LIFE_TICKS = 30;

    /** One target: its centre on the wall's face (z is the face's plane), its radius, the run tick it appeared. */
    public record Target(int id, double x, double y, double z, float radius, int born) {}

    /** The targets up at server tick {@code tick}, published at {@code nanos} (System.nanoTime). */
    public record Snapshot(List<Target> targets, int tick, long nanos) {}

    public enum Kind { HIT, MISS, TIMEOUT }

    /** Something the player should see and hear: a hit or a timed-out target (its ring), or a shot off every ring (where it landed; NaN when at nothing). */
    public record Event(Kind kind, double x, double y, double z, float radius) {}

    /** A fresh click of any mouse key: the exact point the crosshair was on, the face and the block; all null when it was on no block. */
    public record Shot(net.minecraft.world.phys.@Nullable Vec3 at, net.minecraft.core.@Nullable Direction face, net.minecraft.core.@Nullable BlockPos block) {}

    private static final int MAX_EVENTS = 64;
    private static volatile @Nullable Snapshot snapshot;
    private static volatile boolean frozen;
    private static final Queue<Event> EVENTS = new ConcurrentLinkedQueue<>();
    private static final Queue<Shot> SHOTS = new ConcurrentLinkedQueue<>();

    private CrosshairTargets() {}

    /** Client: the targets to draw, or null when no Crosshair Placement run is up. */
    public static @Nullable Snapshot snapshot() {
        return snapshot;
    }

    /** Client: the movement keys do nothing (the player stands still and only looks around). */
    public static boolean frozen() {
        return frozen;
    }

    /** Client: the next event to show, or null. */
    public static @Nullable Event poll() {
        return EVENTS.poll();
    }

    /**
     * Client: a fresh attack, use or pick-block press while the drill is up. The client knows
     * exactly where the crosshair was; the server only hears the block for a left-click.
     */
    public static void click(net.minecraft.world.phys.@Nullable HitResult hit) {
        if (!frozen || SHOTS.size() >= MAX_EVENTS) {
            return;
        }
        if (hit instanceof net.minecraft.world.phys.BlockHitResult b && b.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
            SHOTS.add(new Shot(b.getLocation(), b.getDirection(), b.getBlockPos()));
        } else {
            SHOTS.add(new Shot(null, null, null));
        }
    }

    /** Server: the next shot, or null. */
    static @Nullable Shot nextShot() {
        return SHOTS.poll();
    }

    /** Server: clicks before "go" (or from an earlier run) don't count. */
    static void clearShots() {
        SHOTS.clear();
    }

    static void publish(@Nullable Snapshot s) {
        snapshot = s;
    }

    static void freeze(boolean on) {
        frozen = on;
        if (!on) {
            snapshot = null;
            EVENTS.clear();
            SHOTS.clear();
        }
    }

    static void event(Event e) {
        // Nobody drawing (a frame skipped, the window minimised): never let the queue grow
        while (EVENTS.size() >= MAX_EVENTS) {
            EVENTS.poll();
        }
        EVENTS.add(e);
    }
}
