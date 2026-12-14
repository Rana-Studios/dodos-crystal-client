package dev.ranastudios.crystal.drills;

import com.google.gson.JsonObject;
import net.minecraft.world.item.Item;

import java.util.List;

/**
 * A practice drill preset: what it is and how it's configured. Each run gets a
 * fresh {@link DrillRun}. Drill logic runs on the integrated server thread.
 */
public interface Drill {
    /** Stable id stored in crystal.json, e.g. "obi_cycle". */
    String id();

    /** Translation key prefix: "<key>" is the name, "<key>.desc" the one-line description. */
    default String key() {
        return "crystal.drill." + id();
    }

    Item icon();

    /** False for presets that are designed but not built yet: shown greyed in the grid. */
    default boolean built() {
        return true;
    }

    /** False for dev drills kept only for self tests: not in the Create screen's preset list (Stand Still, D-57). */
    default boolean listed() {
        return true;
    }

    /** False when the drill can't be played under this ruleset ("vanilla" or "delve"); Custom is Minecraft CPVP only (D-59; Refill was too, D-52). */
    default boolean allows(String ruleset) {
        return true;
    }

    /** Settings schema; the Create and Edit screens are generated from it. */
    default List<Setting<?>> settings() {
        return List.of();
    }

    /** A new run with the world's stored settings, already clamped to the schema. */
    DrillRun newRun(JsonObject settings);
}
