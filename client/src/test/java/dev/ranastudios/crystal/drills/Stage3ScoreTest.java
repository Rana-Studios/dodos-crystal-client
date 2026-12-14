package dev.ranastudios.crystal.drills;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** D-Tap and Hit-Crystal scores (D-53). */
class Stage3ScoreTest {

    @Test
    void dTapTopIsOneEveryTwoSeconds() {
        assertEquals(100, AirDrill.dTapScore(0.5, 10, 0));
        assertEquals(100, AirDrill.dTapScore(1.0, 10, 0));
        assertEquals(59, AirDrill.dTapScore(0.25, 10, 0));
        // Half the tries were misses
        assertEquals(50, AirDrill.dTapScore(0.5, 5, 5));
        assertEquals(0, AirDrill.dTapScore(0.0, 0, 3));
    }

    @Test
    void hitCrystalTopIsOneAirCrystalASecond() {
        assertEquals(100, AirDrill.hitCrystalScore(1.0));
        assertEquals(100, AirDrill.hitCrystalScore(2.5));
        assertEquals(59, AirDrill.hitCrystalScore(0.5));
        assertEquals(0, AirDrill.hitCrystalScore(0.0));
    }
}
