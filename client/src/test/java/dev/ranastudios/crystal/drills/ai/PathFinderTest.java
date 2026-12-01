package dev.ranastudios.crystal.drills.ai;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** D-75: the bot's way to the player, on small hand-built worlds. Floor at y = 63, feet at y = 64. */
class PathFinderTest {
    /** A world of solid blocks; everything else is air. */
    private static final class World implements PathFinder.Blocks {
        private final Set<Long> solid = new HashSet<>();

        World floor(int x0, int x1, int z0, int z1, int y) {
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    put(x, y, z);
                }
            }
            return this;
        }

        World put(int x, int y, int z) {
            solid.add(key(x, y, z));
            return this;
        }

        private static long key(int x, int y, int z) {
            return ((long) x & 0xFFFFF) << 40 | ((long) y & 0xFFF) << 28 | (long) z & 0xFFFFFFF;
        }

        @Override
        public boolean solid(int x, int y, int z) {
            return solid.contains(key(x, y, z));
        }

        @Override
        public boolean open(int x, int y, int z) {
            return !solid(x, y, z);
        }
    }

    private static boolean uses(List<PathFinder.Node> p, PathFinder.Move m) {
        return p.stream().anyMatch(n -> n.move() == m);
    }

    private static PathFinder.Node last(List<PathFinder.Node> p) {
        return p.getLast();
    }

    @Test
    void walksAcrossFlatGround() {
        World w = new World().floor(-5, 15, -5, 5, 63);
        List<PathFinder.Node> p = PathFinder.find(w, 0, 64, 0, 10, 64, 0, 2.5, 16);
        assertNotNull(p);
        assertEquals(PathFinder.Move.START, p.getFirst().move());
        assertTrue(p.stream().skip(1).allMatch(n -> n.move() == PathFinder.Move.WALK), p.toString());
        assertTrue(Math.abs(last(p).x() - 10) <= 2.5);
    }

    @Test
    void jumpsUpAOneBlockStep() {
        World w = new World().floor(-5, 15, -5, 5, 63).floor(5, 15, -5, 5, 64);
        List<PathFinder.Node> p = PathFinder.find(w, 0, 64, 0, 10, 65, 0, 2.5, 0);
        assertNotNull(p);
        assertTrue(uses(p, PathFinder.Move.UP), p.toString());
        assertEquals(65, last(p).y());
    }

    @Test
    void walksAroundAWallWhenThereIsAWay() {
        World w = new World().floor(-5, 15, -8, 8, 63);
        for (int z = -4; z <= 4; z++) {
            w.put(5, 64, z).put(5, 65, z).put(5, 66, z);
        }
        List<PathFinder.Node> p = PathFinder.find(w, 0, 64, 0, 10, 64, 0, 2.5, 16);
        assertNotNull(p);
        assertFalse(uses(p, PathFinder.Move.TOWER), p.toString());
        assertFalse(uses(p, PathFinder.Move.BRIDGE), p.toString());
        assertTrue(last(p).x() >= 8);
    }

    @Test
    void towersOutOfAPitWithObsidian() {
        // A 3-deep, 1-wide pit; the target stands on the ground above
        World w = new World().floor(-5, 10, -5, 5, 63);
        w.put(0, 60, 0);
        for (int y = 61; y <= 63; y++) {
            w.solid.remove(World.key(0, y, 0));
        }
        List<PathFinder.Node> p = PathFinder.find(w, 0, 61, 0, 6, 64, 0, 2.5, 16);
        assertNotNull(p);
        assertTrue(uses(p, PathFinder.Move.TOWER), p.toString());
        assertTrue(last(p).y() >= 63);
    }

    @Test
    void bridgesAGap() {
        World w = new World().floor(-5, 2, -2, 2, 63).floor(7, 15, -2, 2, 63);
        List<PathFinder.Node> p = PathFinder.find(w, 0, 64, 0, 10, 64, 0, 2.5, 16);
        assertNotNull(p);
        assertEquals(4, p.stream().filter(n -> n.move() == PathFinder.Move.BRIDGE).count(), p.toString());
        assertTrue(last(p).x() >= 8);
    }

    @Test
    void dropsDownALedge() {
        World w = new World().floor(-5, 4, -2, 2, 63).floor(5, 15, -2, 2, 61);
        List<PathFinder.Node> p = PathFinder.find(w, 0, 64, 0, 10, 62, 0, 2.5, 0);
        assertNotNull(p);
        assertTrue(uses(p, PathFinder.Move.DROP), p.toString());
        assertEquals(62, last(p).y());
    }

    @Test
    void walledInWithoutObsidianHasNoWay() {
        World w = new World().floor(-5, 15, -5, 5, 63);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx != 0 || dz != 0) {
                    w.put(dx, 64, dz).put(dx, 65, dz).put(dx, 66, dz);
                }
            }
        }
        assertNull(PathFinder.find(w, 0, 64, 0, 10, 64, 0, 2.5, 0));
        // With obsidian it climbs out
        List<PathFinder.Node> p = PathFinder.find(w, 0, 64, 0, 10, 64, 0, 2.5, 16);
        assertNotNull(p);
        assertTrue(uses(p, PathFinder.Move.TOWER), p.toString());
    }

    @Test
    void unreachableGoalGivesTheWayToTheNearestPlace() {
        // The target is on an island with no obsidian to bridge: it goes to the edge
        World w = new World().floor(-5, 3, -2, 2, 63).floor(12, 15, -2, 2, 63);
        List<PathFinder.Node> p = PathFinder.find(w, 0, 64, 0, 14, 64, 0, 2.5, 0);
        assertNotNull(p);
        assertEquals(3, last(p).x());
    }
}
