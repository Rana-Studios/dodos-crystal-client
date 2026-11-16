package dev.ranastudios.crystal.drills;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Real mouse clicks (attack and use, fresh presses only) while a drill runs.
 * Counted on the client, read by the drill on the integrated server: misses =
 * clicks that didn't do a drill step. Hotbar switches and held-down repeats
 * aren't clicks.
 */
public final class DrillClicks {
    private static final AtomicInteger clicks = new AtomicInteger();
    private static volatile boolean counting;

    private DrillClicks() {}

    /** Client: a fresh attack or use press. */
    public static void click() {
        if (counting) {
            clicks.incrementAndGet();
        }
    }

    /** Server: the run starts counting from zero. */
    static void start() {
        clicks.set(0);
        counting = true;
    }

    static void stop() {
        counting = false;
    }

    public static int count() {
        return clicks.get();
    }
}
