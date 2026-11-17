package dev.ranastudios.crystal.dev;

import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;

import java.util.ArrayDeque;

/**
 * GPU time of whole frames (world, hand and GUI), from GL_TIME_ELAPSED queries around
 * GameRenderer.render. Results are read a few frames late without stalling,
 * so CPU-side noise (chunk generation, GC) doesn't show up. Bench only.
 */
public final class FrameGpuTimer {
    private static final ArrayDeque<Integer> pending = new ArrayDeque<>();
    private static final ArrayDeque<Integer> free = new ArrayDeque<>();
    private static int open;
    public static volatile boolean enabled;
    private static long sumNanos;
    private static int draws;

    private FrameGpuTimer() {}

    public static void begin() {
        if (!enabled || open != 0) {
            return;
        }
        open = free.isEmpty() ? GL15.glGenQueries() : free.pop();
        GL15.glBeginQuery(GL33.GL_TIME_ELAPSED, open);
    }

    public static void end() {
        if (open == 0) {
            return;
        }
        GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
        pending.add(open);
        open = 0;
    }

    /** Collects finished queries; call once per frame. */
    public static void poll() {
        while (!pending.isEmpty() && GL15.glGetQueryObjecti(pending.peek(), GL15.GL_QUERY_RESULT_AVAILABLE) != 0) {
            int q = pending.pop();
            sumNanos += GL33.glGetQueryObjecti64(q, GL15.GL_QUERY_RESULT);
            draws++;
            free.push(q);
        }
    }

    /** Total GPU nanoseconds collected since the last reset. */
    public static int frames() {
        return draws;
    }

    public static long takeNanos() {
        long s = sumNanos;
        sumNanos = 0;
        draws = 0;
        return s;
    }
}
