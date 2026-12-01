package dev.ranastudios.crystal.drills.ai;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * The AI Combat bot's way to the player (D-75): an A* search over the blocks around it. A step is a walk
 * (straight or diagonal), a jump up one block, a drop of up to three, a bridge (obsidian placed under the next
 * block, then a walk) or a tower (a jump with obsidian placed under its feet). Walking is cheapest; bridging and
 * towering cost obsidian and time, so they are taken only when walking can't get there. Pure: it only asks a
 * {@link Blocks} what is where, so it is unit-tested without a game.
 */
public final class PathFinder {
    /** What the search needs to know about the world. */
    public interface Blocks {
        /** Something to stand on. */
        boolean solid(int x, int y, int z);

        /** Something a player can be in (air, no block in the way). */
        boolean open(int x, int y, int z);
    }

    public enum Move { START, WALK, UP, DROP, BRIDGE, TOWER }

    /** A place to stand (its feet block) and the move that reaches it. */
    public record Node(int x, int y, int z, Move move) {}

    /** How far the search looks, in blocks from the start, and how many places it may try. */
    static final int RANGE = 24;
    static final int MAX_NODES = 3000;
    static final int MAX_DROP = 3;
    static final float WALK = 1f, DIAGONAL = 1.414f, UP = 2f, BRIDGE = 4f, TOWER = 5f;

    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    /** A place in the search: where, and how many blocks it took to get there. */
    private record Key(int x, int y, int z, int placed) {}

    private record Open(Key key, float f) {}

    private final Blocks b;
    private final int tx, ty, tz;
    private final Map<Key, Float> cost = new HashMap<>();
    private final Map<Key, Key> from = new HashMap<>();
    private final Map<Key, Move> how = new HashMap<>();
    private final PriorityQueue<Open> queue = new PriorityQueue<>((a, c) -> Float.compare(a.f(), c.f()));

    private PathFinder(Blocks b, int tx, int ty, int tz) {
        this.b = b;
        this.tx = tx;
        this.ty = ty;
        this.tz = tz;
    }

    /**
     * The way from the feet block (sx, sy, sz) to within {@code reach} blocks (flat distance) of (tx, ty, tz),
     * no more than a block below it. When the goal can't be reached, the way to the place nearest it; null when
     * the bot can't even get closer. {@code obsidian}: blocks it may place (bridges and towers), 0 = walking only.
     */
    public static @Nullable List<Node> find(Blocks b, int sx, int sy, int sz, int tx, int ty, int tz, double reach, int obsidian) {
        return new PathFinder(b, tx, ty, tz).search(sx, sy, sz, reach, obsidian);
    }

    private @Nullable List<Node> search(int sx, int sy, int sz, double reach, int obsidian) {
        Key start = new Key(sx, sy, sz, 0);
        cost.put(start, 0f);
        how.put(start, Move.START);
        queue.add(new Open(start, h(start)));
        Key best = start;
        double bestScore = score(start);
        int tried = 0;
        while (!queue.isEmpty() && tried < MAX_NODES) {
            Open o = queue.poll();
            Key k = o.key();
            float g = cost.get(k);
            if (o.f() > g + h(k) + 1e-3f) {
                continue; // a cheaper way here was found after this entry was queued
            }
            tried++;
            if (flat(k.x(), k.z()) <= reach && k.y() >= ty - 1) {
                return path(k);
            }
            double s = score(k);
            if (s < bestScore - 1e-6) {
                bestScore = s;
                best = k;
            }
            boolean canPlace = k.placed() < obsidian;
            for (int[] dir : DIRS) {
                int nx = k.x() + dir[0], nz = k.z() + dir[1], y = k.y();
                if (Math.abs(nx - sx) > RANGE || Math.abs(nz - sz) > RANGE) {
                    continue;
                }
                boolean diagonal = dir[0] != 0 && dir[1] != 0;
                if (diagonal && !(clear(k.x() + dir[0], y, k.z()) && clear(k.x(), y, k.z() + dir[1]))) {
                    continue; // no cutting corners
                }
                if (clear(nx, y, nz)) {
                    if (b.solid(nx, y - 1, nz)) {
                        relax(k, new Key(nx, y, nz, k.placed()), g + (diagonal ? DIAGONAL : WALK), Move.WALK);
                        continue;
                    }
                    // Nothing underneath: drop to the first floor below, and/or bridge across at this height
                    for (int fall = 1; fall <= MAX_DROP && b.open(nx, y - fall, nz); fall++) {
                        if (b.solid(nx, y - fall - 1, nz)) {
                            relax(k, new Key(nx, y - fall, nz, k.placed()), g + WALK + 0.5f * fall, Move.DROP);
                            break;
                        }
                    }
                    if (!diagonal && canPlace && b.open(nx, y - 1, nz)) {
                        relax(k, new Key(nx, y, nz, k.placed() + 1), g + BRIDGE, Move.BRIDGE);
                    }
                } else if (!diagonal && b.solid(nx, y, nz) && clear(nx, y + 1, nz) && b.open(k.x(), y + 2, k.z())) {
                    // A one-block step: jump onto it
                    relax(k, new Key(nx, y + 1, nz, k.placed()), g + UP, Move.UP);
                }
            }
            // Tower: jump and place obsidian where its feet were (the jump's head room: 3 blocks of air)
            if (canPlace && b.open(k.x(), k.y() + 2, k.z()) && b.open(k.x(), k.y() + 3, k.z())) {
                relax(k, new Key(k.x(), k.y() + 1, k.z(), k.placed() + 1), g + TOWER, Move.TOWER);
            }
        }
        return best == start ? null : path(best);
    }

    private boolean clear(int x, int y, int z) {
        return b.open(x, y, z) && b.open(x, y + 1, z);
    }

    private void relax(Key at, Key next, float g, Move move) {
        Float old = cost.get(next);
        if (old != null && old <= g) {
            return;
        }
        cost.put(next, g);
        from.put(next, at);
        how.put(next, move);
        queue.add(new Open(next, g + h(next)));
    }

    private List<Node> path(Key end) {
        List<Node> out = new ArrayList<>();
        for (Key k = end; k != null; k = from.get(k)) {
            out.add(new Node(k.x(), k.y(), k.z(), how.get(k)));
        }
        Collections.reverse(out);
        return out;
    }

    /** How far from done: flat distance, plus every block still to climb. */
    private double score(Key k) {
        return flat(k.x(), k.z()) + Math.max(0, ty - k.y());
    }

    private float h(Key k) {
        return (float) (flat(k.x(), k.z()) + Math.abs(ty - k.y()));
    }

    private double flat(int x, int z) {
        return Math.sqrt((double) (x - tx) * (x - tx) + (double) (z - tz) * (z - tz));
    }
}
