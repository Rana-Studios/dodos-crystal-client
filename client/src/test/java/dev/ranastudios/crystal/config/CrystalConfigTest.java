package dev.ranastudios.crystal.config;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class CrystalConfigTest {
    @TempDir
    Path dir;

    @BeforeEach
    void fresh() {
        CrystalConfig.resetForTest();
    }

    @Test
    void everySettingHasAUniqueIdAndValidDefaults() {
        Set<String> ids = new HashSet<>();
        for (Opt<?> o : Settings.all()) {
            assertTrue(ids.add(o.id()), "duplicate " + o.id());
            roundTrip(o);
        }
        // Every tab the screen shows has settings
        for (Opt.Tab t : Opt.Tab.values()) {
            assertFalse(Settings.tab(t).isEmpty(), t + " is empty");
        }
    }

    private static <T> void roundTrip(Opt<T> o) {
        assertEquals(o.def(), o.read(o.toJson(o.def())), o.id() + " default survives JSON");
        assertEquals(o.neutral(), o.read(o.toJson(o.neutral())), o.id() + " neutral survives JSON");
    }

    @Test
    void defaultsAreTheDesignDocsDefaults() {
        assertEquals(25, CrystalConfig.i(Settings.SATURATION));
        assertTrue(CrystalConfig.on(Settings.DESATURATION));
        assertEquals("purple", CrystalConfig.s(Settings.ACCENT_CRYSTAL));
        assertEquals("orange", CrystalConfig.s(Settings.ACCENT_ANCHOR));
        assertEquals("pebble", CrystalConfig.s(Settings.CRYSTAL_MODEL));
        assertTrue(CrystalConfig.on(Settings.REFILL_ON));
        assertEquals("red", CrystalConfig.s(Settings.REFILL_COLOUR));
        assertEquals(Set.of("totem"), CrystalConfig.get(Settings.REFILL_ITEMS), "only totems by default, so the highlight stands out (D-40)");
        assertEquals("off", CrystalConfig.s(Settings.OWN_EXPLOSION_FLASH));
        for (Opt.Bool b : List.of(Settings.CRYSTAL_OPT, Settings.ANCHOR_OPT, Settings.TOTEM_OPT, Settings.PEARL_OPT, Settings.FOOD_OPT)) {
            assertTrue(CrystalConfig.on(b), b.id() + " on by default (D-03)");
        }
        assertFalse(CrystalConfig.on(Settings.FAST_CRYSTAL), "fast crystal off by default (D-03)");
        assertEquals(0, CrystalConfig.i(Settings.SIM_PING));
    }

    @Test
    void valuesAreClampedAndSnappedToTheirStep() {
        CrystalConfig.set(Settings.SATURATION, 37);
        assertEquals(35, CrystalConfig.i(Settings.SATURATION), "5% steps");
        CrystalConfig.set(Settings.SATURATION, 400);
        assertEquals(100, CrystalConfig.i(Settings.SATURATION));
        CrystalConfig.set(Settings.SIM_PING, 300);
        assertEquals(150, CrystalConfig.i(Settings.SIM_PING), "the ping slider tops out at 150 ms");
        CrystalConfig.set(Settings.TINT, "rainbow");
        assertEquals("neutral", CrystalConfig.s(Settings.TINT), "unknown choices fall back to the default");
    }

    @Test
    void everySettingIsLiveSinceM8() {
        // Custom world RAM and pre-warm were the last greyed settings; Custom worlds came in M8 stage 1 (D-59)
        for (var o : Settings.all()) {
            assertNull(o.later(), o.id() + " is still marked for a later milestone");
        }
        CrystalConfig.set(Settings.SERVER_RAM, 4096);
        assertEquals(4096, CrystalConfig.i(Settings.SERVER_RAM));
        CrystalConfig.set(Settings.RECONNECT_DELAY, 9);
        assertEquals(9, CrystalConfig.i(Settings.RECONNECT_DELAY));
    }

    @Test
    void onlyChangedSettingsAreWrittenAndHandEditsAreCleaned() throws Exception {
        Path file = dir.resolve("config.json");
        CrystalConfig.load(file, v -> {});
        CrystalConfig.set(Settings.SATURATION, 40);
        CrystalConfig.set(Settings.TINT, "warm");
        CrystalConfig.set(Settings.TINT, "neutral");
        CrystalConfig.save();
        JsonObject values = JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonObject("values");
        assertEquals(Set.of("saturation"), values.keySet(), "a setting back at its default is not stored");

        Files.writeString(file, "{\"version\":1,\"values\":{\"saturation\":250,\"nope\":true,\"tint\":7,\"refill_items\":[\"pearl\",\"banana\"],\"highlighted\":[\"totem\"]}}");
        CrystalConfig.load(file, v -> {});
        assertEquals(100, CrystalConfig.i(Settings.SATURATION));
        assertEquals("neutral", CrystalConfig.s(Settings.TINT));
        assertEquals(Set.of("pearl"), CrystalConfig.get(Settings.REFILL_ITEMS), "unknown items dropped");
    }

    @Test
    void theOldToggleKeyMovesIntoTheConfigOnce() {
        Path file = dir.resolve("config.json");
        CrystalConfig.load(file, v -> v.addProperty(Settings.TOGGLE_KEY.id(), 341));
        assertEquals(341, CrystalConfig.get(Settings.TOGGLE_KEY));
    }

    @Test
    void codesRoundTripAndNeverCarryKeys() {
        CrystalConfig.set(Settings.SATURATION, 60);
        CrystalConfig.set(Settings.CRYSTAL_MODEL, "shard");
        CrystalConfig.set(Settings.LOAD_KIT_KEY, 71);
        String code = CrystalConfig.exportCode();
        assertTrue(code.startsWith("CO1."));

        CrystalConfig.resetForTest();
        CrystalConfig.set(Settings.LOAD_KIT_KEY, 72);
        assertTrue(CrystalConfig.importCode(code));
        assertEquals(60, CrystalConfig.i(Settings.SATURATION));
        assertEquals("shard", CrystalConfig.s(Settings.CRYSTAL_MODEL));
        assertEquals(72, CrystalConfig.get(Settings.LOAD_KIT_KEY), "keys belong to this keyboard, not the code");
    }

    @Test
    void badCodesChangeNothing() {
        CrystalConfig.set(Settings.SATURATION, 60);
        for (String bad : List.of("", "CO1.", "CO1.!!!", "CK1.abc", "CO1." + "A".repeat(20_000))) {
            assertFalse(CrystalConfig.importCode(bad), bad.length() > 20 ? "a huge code" : bad);
        }
        assertEquals(60, CrystalConfig.i(Settings.SATURATION));
    }

    @Test
    void resettingATabLeavesTheOthers() {
        CrystalConfig.set(Settings.SATURATION, 60);
        CrystalConfig.set(Settings.FAST_CRYSTAL, true);
        CrystalConfig.resetTab(Opt.Tab.AESTHETIC);
        assertEquals(25, CrystalConfig.i(Settings.SATURATION));
        assertTrue(CrystalConfig.on(Settings.FAST_CRYSTAL));
    }

    @Test
    void crystalHeightIsCustomOnlyAndPresetsFloatWhereTheyDid() {
        for (String p : dev.ranastudios.crystal.render.model.CrystalModel.PRESETS) {
            assertEquals(0f, dev.ranastudios.crystal.render.model.CrystalModel.preset(p).height(), p);
        }
        dev.ranastudios.crystal.render.model.CrystalModel.preset("orb").toCustom();
        CrystalConfig.set(Settings.CRYSTAL_HEIGHT, 7);
        var m = dev.ranastudios.crystal.render.model.CrystalModel.current();
        assertEquals("custom", CrystalConfig.s(Settings.CRYSTAL_MODEL));
        assertEquals(0.7f, m.height(), 1e-6);
        assertEquals(1f, m.radius(), 1e-6, "still Orb's roundness");
        CrystalConfig.set(Settings.CRYSTAL_HEIGHT, 50);
        assertEquals(10, CrystalConfig.i(Settings.CRYSTAL_HEIGHT), "at most 1 block higher");
        CrystalConfig.set(Settings.CRYSTAL_HEIGHT, -50);
        assertEquals(-5, CrystalConfig.i(Settings.CRYSTAL_HEIGHT), "at most half a block lower");
    }

    @Test
    void listenersHearEveryRealChangeOnce() {
        List<String> heard = new ArrayList<>();
        CrystalConfig.listen(o -> heard.add(o == null ? "all" : o.id()));
        CrystalConfig.set(Settings.SATURATION, 60);
        CrystalConfig.set(Settings.SATURATION, 60);
        CrystalConfig.reset(Settings.SATURATION);
        assertEquals(List.of("saturation", "saturation"), heard);
    }

    @Test
    void everySettingHasEnglishText() throws Exception {
        String json;
        try (var in = getClass().getResourceAsStream("/assets/crystal/lang/en_us.json")) {
            json = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        Map<String, String> lang = JsonParser.parseString(json).getAsJsonObject().entrySet().stream()
            .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().getAsString()));
        List<String> missing = new ArrayList<>();
        for (Opt<?> o : Settings.all()) {
            if (o == Settings.HUD_X || o == Settings.HUD_Y) {
                continue;
            }
            for (String k : List.of(o.label(), o.tooltip())) {
                if (!lang.containsKey(k)) {
                    missing.add(k);
                }
            }
            List<String> options = o instanceof Opt.Choice c ? c.options() : o instanceof Opt.Multi m ? m.options() : List.of();
            for (String opt : options) {
                if (!lang.containsKey(o.label() + "." + opt)) {
                    missing.add(o.label() + "." + opt);
                }
            }
            if (!o.group().isEmpty() && o.tab() != Opt.Tab.MODELS && !lang.containsKey("crystal.options.group." + o.group())) {
                missing.add("crystal.options.group." + o.group());
            }
        }
        assertEquals(List.of(), missing);
    }
}
