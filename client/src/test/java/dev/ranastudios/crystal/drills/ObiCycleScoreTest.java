package dev.ranastudios.crystal.drills;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ObiCycleScoreTest {

    @Test
    void thirteenActionsPerSecondWithNoMissesIs100() {
        assertEquals(100, ObiCycleDrill.score(13.0, 1.0));
        assertEquals(Rank.UNREAL, Rank.of(100));
    }

    @Test
    void scoreFollowsTheCurve() {
        // Edo's first real run (D-24): 4.3 actions/s at 89% is Okay, not Bad
        assertEquals(39, ObiCycleDrill.score(4.3, 0.89));
        assertEquals(Rank.OKAY, Rank.of(39));
        assertEquals(56, ObiCycleDrill.score(6.0, 1.0));
        assertEquals(82, ObiCycleDrill.score(10.0, 1.0));
        // The sloppy self-test run: an action every 3 ticks, 60% accuracy
        assertEquals(36, ObiCycleDrill.score(20.0 / 3.0, 0.6));
        assertEquals(0, ObiCycleDrill.score(0.0, 1.0));
    }

    @Test
    void unrealNeedsAboutTwelveActionsPerSecondWithoutMisses() {
        assertEquals(95, ObiCycleDrill.score(12.2, 1.0));
        assertEquals(94, ObiCycleDrill.score(12.2, 0.99));
        assertTrue(ObiCycleDrill.score(13.0, 0.94) < 95);
    }

    @Test
    void cannotBeatTheCap() {
        assertEquals(100, ObiCycleDrill.score(35.0, 1.0));
        assertEquals(100, ObiCycleDrill.score(13.0, 1.7));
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
