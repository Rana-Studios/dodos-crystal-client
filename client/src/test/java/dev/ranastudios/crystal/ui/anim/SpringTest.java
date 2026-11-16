package dev.ranastudios.crystal.ui.anim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SpringTest {
    private static final double FRAME = 1.0 / 144.0;

    /** Runs until rest; returns seconds taken and checks the path never leaves [0, 1]. */
    private static double settle(Spring s, double frame) {
        double t = 0;
        while (s.moving()) {
            s.update(frame);
            t += frame;
            assertTrue(s.position() >= 0.0 && s.position() <= 1.0, "overshoot at " + t + ": " + s.position());
            assertTrue(t < 2.0, "never settled");
        }
        return t;
    }

    @Test
    void settlesInAboutHalfASecondWithoutOvershoot() {
        Spring s = new Spring(0.0);
        s.setTarget(1.0);
        double t = settle(s, FRAME);
        assertEquals(1.0, s.position());
        assertTrue(t > 0.40 && t < 0.60, "settle time " + t);
    }

    @Test
    void sameResultAt30And240Fps() {
        Spring slow = new Spring(0.0);
        Spring fast = new Spring(0.0);
        slow.setTarget(1.0);
        fast.setTarget(1.0);
        for (int i = 0; i < 6; i++) {
            slow.update(1.0 / 30.0);
            for (int j = 0; j < 8; j++) {
                fast.update(1.0 / 240.0);
            }
        }
        assertEquals(slow.position(), fast.position(), 1e-3);
    }

    @Test
    void reversalMidFlightIsContinuous() {
        Spring s = new Spring(0.0);
        s.setTarget(1.0);
        for (int i = 0; i < 20; i++) {
            s.update(FRAME);
        }
        double before = s.position();
        assertTrue(before > 0.2 && before < 0.9, "mid-flight at " + before);
        s.setTarget(0.0);
        s.update(FRAME);
        // One frame later it is still near where it was, not snapped to either end
        assertEquals(before, s.position(), 0.05);
        settle(s, FRAME);
        assertEquals(0.0, s.position());
    }

    @Test
    void frameHitchDoesNotJump() {
        Spring s = new Spring(0.0);
        s.setTarget(1.0);
        s.update(5.0);
        assertTrue(s.position() < 0.75, "a 5 s hitch advanced to " + s.position());
    }
}
