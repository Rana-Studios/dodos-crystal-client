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

    /** AI Combat: crystals the bot broke, and the fight's ticks. */
    public static int[] aiCrystals() {
        AiCombatDrill.Run r = AiCombatDrill.current();
        return r == null ? new int[]{0, 0} : new int[]{r.botCrystalsForTest(), r.tickForTest()};
    }

    /** AI Combat: the bot's numbers, see {@code AiCombatDrill.Run.botStatsForTest}. */
    public static int[] aiBotStats() {
        AiCombatDrill.Run r = AiCombatDrill.current();
        return r == null ? new int[16] : r.botStatsForTest();
    }

    /** AI Combat: the bot stops fighting, a totem in hand and one in the hotbar, none in its inventory, 4 health. */
    public static void aiWeaken() {
        AiCombatDrill.Run r = AiCombatDrill.current();
        if (r != null) {
            r.weakenForTest();
        }
    }
}
