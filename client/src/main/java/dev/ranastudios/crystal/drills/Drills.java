package dev.ranastudios.crystal.drills;

import com.google.gson.JsonObject;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Every drill preset, in the order the Create screen shows them. */
public final class Drills {
    private static final List<Drill> ALL = new ArrayList<>();

    static {
        // Designed in DESIGN §Presets, built from M3 on; greyed until then
        planned("obi_cycle", Items.OBSIDIAN);
        planned("freeplay", Items.ARMOR_STAND);
        planned("anchor_drill", Items.RESPAWN_ANCHOR);
        planned("safe_anchor", Items.GLOWSTONE);
        planned("refill", Items.TOTEM_OF_UNDYING);
        planned("d_tap", Items.END_CRYSTAL);
        planned("hit_crystal", Items.NETHERITE_SWORD);
        planned("ai_combat", Items.NETHERITE_HELMET);
        planned("custom", Items.PAPER);
        if (FabricLoader.getInstance().isDevelopmentEnvironment()) {
            ALL.add(new StandStillDrill());
        }
    }

    private Drills() {}

    public static List<Drill> all() {
        return List.copyOf(ALL);
    }

    public static Optional<Drill> get(String id) {
        return ALL.stream().filter(d -> d.id().equals(id)).findFirst();
    }

    /** A schema-backed copy of the stored settings: unknown keys dropped, every value clamped. */
    public static JsonObject clean(Drill drill, JsonObject stored) {
        JsonObject out = new JsonObject();
        for (Setting<?> s : drill.settings()) {
            out.add(s.id(), toJson(s, stored));
        }
        return out;
    }

    private static <T> com.google.gson.JsonElement toJson(Setting<T> s, JsonObject stored) {
        return s.toJson(s.read(stored));
    }

    private static void planned(String id, Item icon) {
        ALL.add(new Drill() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public Item icon() {
                return icon;
            }

            @Override
            public boolean built() {
                return false;
            }

            @Override
            public DrillRun newRun(JsonObject settings) {
                throw new IllegalStateException(id + " is not built yet");
            }
        });
    }
}
