package dev.ranastudios.crystal.mp;

import java.util.ArrayDeque;
import java.util.Iterator;

/**
 * One server's recent pings (DESIGN §Ping graph): the last two minutes,
 * with average, lowest, highest and jitter. Jitter is the mean difference
 * between one ping and the next, so a steady 120 ms reads as stable and a
 * 40-to-90 bounce doesn't.
 */
public final class PingStats {
    public static final long WINDOW_MS = 120_000;
    /** At or above this the ping is red ("bad"). */
    public static final long BAD_MS = 150;
    /** At or above this jitter the ping is orange ("jittery"). */
    public static final long JITTERY_MS = 25;

    public enum Quality { GOOD, JITTERY, BAD, UNKNOWN }

    /** A sample: when, and the ping in ms, or -1 when the server didn't answer. */
    public record Sample(long at, long ms) {}

    private final ArrayDeque<Sample> samples = new ArrayDeque<>();

    public void add(long at, long ms) {
        samples.addLast(new Sample(at, ms));
        trim(at);
    }

    public void trim(long now) {
        while (!samples.isEmpty() && now - samples.peekFirst().at() > WINDOW_MS) {
            samples.removeFirst();
        }
    }

    public Iterable<Sample> samples() {
        return samples;
    }

    public int size() {
        return samples.size();
    }

    public long last() {
        return samples.isEmpty() ? -1 : samples.peekLast().ms();
    }

    private long[] answered() {
        return samples.stream().mapToLong(Sample::ms).filter(m -> m >= 0).toArray();
    }

    public long average() {
        long[] a = answered();
        if (a.length == 0) {
            return -1;
        }
        long sum = 0;
        for (long m : a) {
            sum += m;
        }
        return Math.round(sum / (double) a.length);
    }

    public long min() {
        long[] a = answered();
        return a.length == 0 ? -1 : java.util.Arrays.stream(a).min().getAsLong();
    }

    public long max() {
        long[] a = answered();
        return a.length == 0 ? -1 : java.util.Arrays.stream(a).max().getAsLong();
    }

    /** Mean absolute change between answered pings in a row; 0 with fewer than two. */
    public long jitter() {
        long[] a = answered();
        if (a.length < 2) {
            return 0;
        }
        long sum = 0;
        for (int i = 1; i < a.length; i++) {
            sum += Math.abs(a[i] - a[i - 1]);
        }
        return Math.round(sum / (double) (a.length - 1));
    }

    /** Lost pings in the window, out of all. */
    public double loss() {
        if (samples.isEmpty()) {
            return 0;
        }
        long lost = samples.stream().filter(s -> s.ms() < 0).count();
        return lost / (double) samples.size();
    }

    /** Red when the last ping failed or is slow, orange when it jumps around, green otherwise. */
    public Quality quality() {
        long last = last();
        if (samples.isEmpty()) {
            return Quality.UNKNOWN;
        }
        if (last < 0 || last >= BAD_MS) {
            return Quality.BAD;
        }
        return jitter() >= JITTERY_MS ? Quality.JITTERY : Quality.GOOD;
    }

    /** For the sparkline: answered pings oldest first (failed ones as -1). */
    public long[] series() {
        long[] out = new long[samples.size()];
        Iterator<Sample> it = samples.iterator();
        for (int i = 0; it.hasNext(); i++) {
            out[i] = it.next().ms();
        }
        return out;
    }
}
