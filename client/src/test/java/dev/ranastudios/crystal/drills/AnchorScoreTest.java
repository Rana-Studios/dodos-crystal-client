package dev.ranastudios.crystal.drills;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Anchor Drill and Safe Anchor scores (D-51). */
class AnchorScoreTest {

    @Test
    void anchorDrillTopIsTenActionsASecond() {
        // 3 actions an anchor: 10 a second = 3.33 anchors a second
        assertEquals(100, AnchorDrill.score(false, 10.0 / 3.0, 1.0, 0.0));
        assertEquals(68, AnchorDrill.score(false, 2.0, 1.0, 0.0));
        assertEquals(92, AnchorDrill.score(false, 3.0, 1.0, 0.0));
        // Unreal needs about 3.1 anchors a second without a miss
        assertEquals(94, AnchorDrill.score(false, 3.09, 1.0, 0.0));
        assertEquals(95, AnchorDrill.score(false, 3.10, 1.0, 0.0));
    }

    @Test
    void anchorDrillIgnoresTheSafeShare() {
        assertEquals(AnchorDrill.score(false, 2.0, 0.9, 1.0), AnchorDrill.score(false, 2.0, 0.9, 0.0));
    }

    @Test
    void safeAnchorTopIsEightActionsASecond() {
        // 4 actions an anchor: 8 a second = 2 anchors a second
        assertEquals(100, AnchorDrill.score(true, 2.0, 1.0, 1.0));
        assertEquals(59, AnchorDrill.score(true, 1.0, 1.0, 1.0));
        assertEquals(94, AnchorDrill.score(true, 1.85, 1.0, 1.0));
        assertEquals(95, AnchorDrill.score(true, 1.86, 1.0, 1.0));
    }

    @Test
    void safeAnchorScalesWithTheSafeShare() {
        assertEquals(48, AnchorDrill.score(true, 1.0, 1.0, 0.8));
        assertEquals(0, AnchorDrill.score(true, 2.0, 1.0, 0.0));
    }

    @Test
    void cannotBeatTheCap() {
        assertEquals(100, AnchorDrill.score(false, 9.0, 1.0, 0.0));
        assertEquals(100, AnchorDrill.score(true, 9.0, 1.5, 2.0));
        assertEquals(0, AnchorDrill.score(true, 0.0, 1.0, 1.0));
    }
}
