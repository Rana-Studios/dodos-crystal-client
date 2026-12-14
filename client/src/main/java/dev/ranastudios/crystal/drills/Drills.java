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
        ALL.add(new ObiCycleDrill());
        ALL.add(new FreeplayDrill());
        ALL.add(AnchorDrill.anchor());
        ALL.add(AnchorDrill.safeAnchor());
        // In Refill's place (D-77)
        ALL.add(new CrosshairDrill());
        ALL.add(AirDrill.dTap());
        ALL.add(AirDrill.hitCrystal());
        ALL.add(new AiCombatDrill());
        ALL.add(new CustomDrill());
        // CCC, two bots fighting while you watch: in release builds too since 0.9.1 (D-76)
        ALL.add(new CccDrill());
        if (FabricLoader.getInstance().isDevelopmentEnvironment()) {
            // Stand Still is only for the self tests (D-57)
            ALL.add(new StandStillDrill());
        } else if (Boolean.getBoolean("crystal.practiceTest")) {
            // The practice self test run like a launcher (prodPracticeTest, D-73) drills Stand Still too
            ALL.add(new StandStillDrill());
        }
    }

    private Drills() {}

    public static List<Drill> all() {
        return List.copyOf(ALL);
    }

    /** What the Create screen offers: every drill but the ones kept only for self tests. */
    public static List<Drill> listed() {
        return ALL.stream().filter(Drill::listed).toList();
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
