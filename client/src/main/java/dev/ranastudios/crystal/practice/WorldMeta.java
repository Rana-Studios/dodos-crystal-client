package dev.ranastudios.crystal.practice;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/** Contents of a practice world's crystal.json. Gson-mapped; unknown fields are ignored. */
public final class WorldMeta {
    public static final int VERSION = 1;
    public static final String VANILLA = "vanilla";
    public static final String DELVE = "delve";
    /** Runs kept for the results sparkline. */
    public static final int RECENT_RUNS = 10;

    public int version = VERSION;
    public String name = "";
    /** {@link #VANILLA} or {@link #DELVE}. */
    public String ruleset = VANILLA;
    /** Drill id, e.g. "obi_cycle". */
    public String preset = "";
    /** The drill's settings, keyed by setting id; missing keys use the drill's defaults. */
    public JsonObject settings = new JsonObject();
    public long created;
    /** 0 = never played. */
    public long lastPlayed;
    /** Unpaused time in the world. */
    public long playtimeMs;
    /** -1 = no finished run yet. */
    public int bestScore = -1;
    /** Oldest first, at most {@link #RECENT_RUNS}. */
    public List<Integer> recentScores = new ArrayList<>();
    public boolean pinned;
    /** Position among pinned worlds, ascending. Meaningless when not pinned. */
    public int order;

    /** Repairs what a hand-edited or older file may lack, so the rest of CC can trust it. */
    public WorldMeta normalized() {
        if (name == null || name.isBlank()) {
            name = "Practice world";
        }
        if (!DELVE.equals(ruleset)) {
            ruleset = VANILLA;
        }
        if (preset == null) {
            preset = "";
        }
        if ("refill".equals(preset)) {
            // Refill is gone (D-77): its worlds open as Freeplay, on the same flat ground; Freeplay has no score
            preset = "freeplay";
            settings = new JsonObject();
            bestScore = -1;
            recentScores = new ArrayList<>();
        }
        if (settings == null) {
            settings = new JsonObject();
        }
        if (recentScores == null) {
            recentScores = new ArrayList<>();
        }
        recentScores.removeIf(s -> s == null || s < 0 || s > 100);
        while (recentScores.size() > RECENT_RUNS) {
            recentScores.remove(0);
        }
        if (bestScore < -1 || bestScore > 100) {
            bestScore = -1;
        }
        playtimeMs = Math.max(0, playtimeMs);
        return this;
    }

    /** Records a finished run; true when it is a new personal best. */
    public boolean recordRun(int score) {
        int s = Math.clamp(score, 0, 100);
        recentScores.add(s);
        while (recentScores.size() > RECENT_RUNS) {
            recentScores.remove(0);
        }
        if (s > bestScore) {
            bestScore = s;
            return true;
        }
        return false;
    }
}
