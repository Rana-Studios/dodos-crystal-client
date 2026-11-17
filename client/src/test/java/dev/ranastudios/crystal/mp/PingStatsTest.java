package dev.ranastudios.crystal.mp;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PingStatsTest {

    @Test
    void steadyPingIsGoodEvenWhenHigh() {
        PingStats s = new PingStats();
        for (int i = 0; i < 10; i++) {
            s.add(i * 10_000L, 120 + (i % 2));
        }
        assertEquals(PingStats.Quality.GOOD, s.quality());
        assertEquals(121, s.average());
        assertEquals(120, s.min());
        assertEquals(121, s.max());
        assertEquals(1, s.jitter());
    }

    @Test
    void bouncingPingIsJittery() {
        PingStats s = new PingStats();
        long[] pings = {40, 90, 40, 90, 40};
        for (int i = 0; i < pings.length; i++) {
            s.add(i * 2_000L, pings[i]);
        }
        assertEquals(50, s.jitter());
        assertEquals(PingStats.Quality.JITTERY, s.quality());
    }

    @Test
    void slowOrNoAnswerIsBad() {
        PingStats s = new PingStats();
        s.add(0, 30);
        s.add(10_000, 150);
        assertEquals(PingStats.Quality.BAD, s.quality(), "150 ms and up is red");
        s.add(20_000, -1);
        assertEquals(PingStats.Quality.BAD, s.quality());
        assertEquals(1 / 3.0, s.loss(), 1e-9);
        assertEquals(90, s.average(), "a lost ping doesn't count in the average");
    }

    @Test
    void keepsTwoMinutes() {
        PingStats s = new PingStats();
        s.add(0, 10);
        s.add(60_000, 20);
        s.add(125_000, 30);
        assertEquals(2, s.size(), "the first is older than two minutes");
        assertArrayEquals(new long[]{20, 30}, s.series());
        assertEquals(PingStats.Quality.UNKNOWN, new PingStats().quality());
    }

    @Test
    void reconnectDelaysDoubleUpToAMinute() {
        long[] want = {5, 10, 20, 40, 60, 60};
        for (int n = 0; n < want.length; n++) {
            assertEquals(want[n], Reconnect.delaySeconds(n, 5), "try " + (n + 1));
        }
        assertEquals(30, Reconnect.delaySeconds(0, 30));
        assertEquals(60, Reconnect.delaySeconds(1, 30));
    }
}
