package dev.ranastudios.crystal.drills;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SettingTest {
    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    void intReadsClampsAndFallsBack() {
        var s = new Setting.IntSetting("n", "l", 5, 3, 60, 1, "s");
        assertEquals(5, s.read(json("{}")));
        assertEquals(10, s.read(json("{\"n\":10}")));
        assertEquals(60, s.read(json("{\"n\":9999999999}")));
        assertEquals(3, s.read(json("{\"n\":-4}")));
        assertEquals(5, s.read(json("{\"n\":\"ten\"}")));
        assertEquals(5, s.read(json("{\"n\":[1]}")));
        assertEquals(7, s.read(json("{\"n\":6.6}")));
    }

    @Test
    void boolAndChoiceFallBackOnJunk() {
        var b = new Setting.BoolSetting("b", "l", true);
        assertFalse(b.read(json("{\"b\":false}")));
        assertTrue(b.read(json("{\"b\":\"false\"}")));
        var c = new Setting.ChoiceSetting("c", "l", "slow", List.of("slow", "fast"));
        assertEquals("fast", c.read(json("{\"c\":\"fast\"}")));
        assertEquals("slow", c.read(json("{\"c\":\"warp\"}")));
        assertEquals("slow", c.toJson("warp").getAsString());
    }

    @Test
    void badSchemaIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new Setting.IntSetting("n", "l", 70, 3, 60, 1, ""));
        assertThrows(IllegalArgumentException.class, () -> new Setting.ChoiceSetting("c", "l", "x", List.of("a")));
    }
}
