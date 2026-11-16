package dev.ranastudios.crystal.drills;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ObiCycleScoreTest {

    @Test
    void oneActionPerTickWithNoMissesIs100() {
        assertEquals(100, ObiCycleDrill.score(20.0, 1.0));
        assertEquals(Rank.UNREAL, Rank.of(100));
    }

    @Test
    void scoreIsLinearInSpeedAndAccuracy() {
        // 12 actions/s (4 cycles/s) at 95% accuracy: Good
        assertEquals(57, ObiCycleDrill.score(12.0, 0.95));
        assertEquals(Rank.GOOD, Rank.of(57));
        assertEquals(50, ObiCycleDrill.score(10.0, 1.0));
        assertEquals(0, ObiCycleDrill.score(0.0, 1.0));
    }

    @Test
    void unrealNeedsNineteenActionsPerSecondWithoutMisses() {
        assertEquals(95, ObiCycleDrill.score(19.0, 1.0));
        assertEquals(94, ObiCycleDrill.score(19.0, 0.99));
        assertTrue(ObiCycleDrill.score(20.0, 0.94) < 95);
    }

    @Test
    void cannotBeatTheCap() {
        assertEquals(100, ObiCycleDrill.score(35.0, 1.0));
        assertEquals(100, ObiCycleDrill.score(20.0, 1.7));
    }

    @Test
    void accuracyIsStepsOverClicks() {
        assertEquals(1.0, ObiCycleDrill.accuracy(30, 30));
        assertEquals(0.6, ObiCycleDrill.accuracy(15, 25), 1e-9);
        // A scripted run with no real clicks isn't punished
        assertEquals(1.0, ObiCycleDrill.accuracy(30, 0));
        assertEquals(0.0, ObiCycleDrill.accuracy(0, 0));
        // More steps than clicks can't happen by hand; never above 100%
        assertEquals(1.0, ObiCycleDrill.accuracy(30, 10));
    }

    @Test
    void consistencyIsOneMinusTheSpread() {
        assertEquals(1.0, ObiCycleDrill.consistency(List.of(6, 6, 6, 6)));
        assertEquals(1.0, ObiCycleDrill.consistency(List.of(9)));
        // mean 6, standard deviation 2
        assertEquals(1.0 - 2.0 / 6.0, ObiCycleDrill.consistency(List.of(4, 8, 4, 8)), 1e-9);
        // Spread wider than the average clamps to 0
        assertEquals(0.0, ObiCycleDrill.consistency(List.of(1, 1, 1, 100)), 1e-9);
    }

    @Test
    void ranksIncludeTheirLowerBound() {
        assertEquals(Rank.BAD, Rank.of(29));
        assertEquals(Rank.OKAY, Rank.of(30));
        assertEquals(Rank.GOOD, Rank.of(50));
        assertEquals(Rank.GREAT, Rank.of(70));
        assertEquals(Rank.INSANE, Rank.of(85));
        assertEquals(Rank.UNREAL, Rank.of(95));
    }
}
