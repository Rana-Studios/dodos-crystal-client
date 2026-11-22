package dev.ranastudios.crystal.drills;

import org.jspecify.annotations.Nullable;

/** Dev only: what the stage 3 self test reads from the running drill. Server thread. */
public final class DrillProbe {
    private DrillProbe() {}

    /** Refill: WAIT, SECOND (between the two blows) or REFILL; null when Refill isn't running. */
    public static @Nullable String refillPhase() {
        RefillDrill.Run r = RefillDrill.current();
        return r == null ? null : r.phaseForTest();
    }

    /** Refill: refills, wrong slots, died, out of totems. */
    public static String refillState() {
        RefillDrill.Run r = RefillDrill.current();
        return r == null ? "none" : r.refillTicksForTest() + " wrong=" + r.wrongSlotsForTest()
            + " died=" + r.diedForTest() + " out=" + r.outOfTotemsForTest();
    }

    /** D-Tap / Hit-Crystal: the dummy. */
    public static @Nullable Dummy airDummy() {
        AirDrill.Run r = AirDrill.current();
        return r == null ? null : r.dummyForTest();
    }

    /** D-Tap / Hit-Crystal: IDLE, LIFTING or AIRBORNE. */
    public static String airState() {
        AirDrill.Run r = AirDrill.current();
        return r == null ? "none" : r.airForTest();
    }

    /** D-Tap / Hit-Crystal: changed ground still waiting for the player to leave. */
    public static int airChanged() {
        AirDrill.Run r = AirDrill.current();
        return r == null ? -1 : r.changedForTest();
    }

    /** AI Combat: the bot. */
    public static @Nullable Dummy aiBot() {
        AiCombatDrill.Run r = AiCombatDrill.current();
        return r == null ? null : r.botForTest();
    }

    /** AI Combat: what the engine did; null when AI Combat isn't running. */
    public static dev.ranastudios.crystal.drills.ai.Engine.@org.jspecify.annotations.Nullable Stats aiStats() {
        AiCombatDrill.Run r = AiCombatDrill.current();
        return r == null || r.engineForTest() == null ? null : r.engineForTest().stats;
    }

    /** AI Combat: the engine's limits. */
    public static dev.ranastudios.crystal.drills.ai.Engine.@org.jspecify.annotations.Nullable Limits aiLimits() {
        AiCombatDrill.Run r = AiCombatDrill.current();
        return r == null || r.engineForTest() == null ? null : r.engineForTest().limits();
    }

    /** AI Combat: the bot stops fighting, a totem in hand and one in the hotbar, none in its inventory, 4 health. */
    public static void aiWeaken() {
        AiCombatDrill.Run r = AiCombatDrill.current();
        if (r != null) {
            r.weakenForTest();
        }
    }

    /** CCC: the run's results so far (wins A, wins B, draws, fights done, fights asked), or null. */
    public static int @org.jspecify.annotations.Nullable [] ccc() {
        CccDrill.Run r = CccDrill.current();
        return r == null ? null : r.scoreForTest();
    }
}
