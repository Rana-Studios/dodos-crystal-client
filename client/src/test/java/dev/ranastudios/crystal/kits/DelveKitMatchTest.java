package dev.ranastudios.crystal.kits;

import com.google.gson.JsonObject;
import dev.ranastudios.crystal.protocol.kit.DefaultKits;
import dev.ranastudios.crystal.protocol.kit.DelveKitItems;
import dev.ranastudios.crystal.protocol.kit.Kit;
import dev.ranastudios.crystal.protocol.kit.KitItem;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * CC's Delve kit rules against the live server's own code (D-25): the items a
 * Delve kit may hold (crystal-arena's DelveItems minus the live kit.blacklist)
 * and the default kit (KitManager.defaultKit). The live copies come from
 * tools/sync_delve_rules.py; a failure here means live changed.
 */
class DelveKitMatchTest {

    private static String live(String name) throws IOException {
        try (InputStream in = DelveKitMatchTest.class.getResourceAsStream("/delve-live/" + name)) {
            assertNotNull(in, "missing delve-live/" + name + ": run tools/sync_delve_rules.py");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String block(String src, String start) {
        int i = src.indexOf(start);
        assertTrue(i >= 0, "live DelveItems has no " + start);
        int depth = 0;
        // A method or array body opens with {, a List.of( call with (
        char open = start.endsWith("(") ? '(' : '{';
        for (int j = src.indexOf(open, i + (open == '{' ? 0 : start.length() - 1)); j < src.length(); j++) {
            char c = src.charAt(j);
            if (c == '(' || c == '{') {
                depth++;
            } else if (c == ')' || c == '}') {
                if (--depth == 0) {
                    return src.substring(i, j + 1);
                }
            }
        }
        return src.substring(i);
    }

    private static List<String> materials(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("Material\\.([A-Z_]+)").matcher(text);
        while (m.find()) {
            out.add(m.group(1).toLowerCase(Locale.ROOT));
        }
        return out;
    }

    private static List<String> strings(String src, String array) {
        Matcher m = Pattern.compile(array + "\\s*=\\s*\\{([^}]*)}").matcher(src);
        assertTrue(m.find(), "live DelveItems has no " + array);
        List<String> out = new ArrayList<>();
        Matcher s = Pattern.compile("\"([A-Z_]+)\"").matcher(m.group(1));
        while (s.find()) {
            out.add(s.group(1).toLowerCase(Locale.ROOT));
        }
        return out;
    }

    @Test
    void delveKitItemsMatchLive() throws IOException {
        String src = live("DelveItems.java.txt");
        Set<String> expected = new LinkedHashSet<>();
        materials(block(src, "List<Material> COMBAT = List.of(")).forEach(id -> expected.add("minecraft:" + id));
        assertTrue(src.contains("ALLOWED.add(Material.ELYTRA)"), "live no longer allows elytra by hand");
        expected.add("minecraft:elytra");
        materials(block(src, "List<Material> BLOCKS = List.of(")).forEach(id -> expected.add("minecraft:" + id));
        List<String> toolMats = strings(src, "TOOL_MATERIALS");
        List<String> armorMats = strings(src, "ARMOR_MATERIALS");
        for (String m : toolMats) {
            for (String t : strings(src, "String\\[\\] TOOLS")) {
                expected.add("minecraft:" + m + "_" + t);
            }
        }
        for (String m : armorMats) {
            for (String a : strings(src, "String\\[\\] ARMOR")) {
                expected.add("minecraft:" + m + "_" + a);
            }
        }
        Matcher shaped = Pattern.compile("SHAPED\\.put\\(Material\\.[A-Z_]+,\\s*\"([A-Z_]+)\"\\)").matcher(src);
        while (shaped.find()) {
            for (String s : List.of("stairs", "slab", "wall")) {
                expected.add("minecraft:" + shaped.group(1).toLowerCase(Locale.ROOT) + "_" + s);
            }
        }
        Map<String, Object> config = new Yaml().load(live("crystal-arena.live.yml"));
        @SuppressWarnings("unchecked")
        List<String> blacklist = (List<String>) ((Map<String, Object>) config.get("kit")).get("blacklist");
        blacklist.forEach(b -> expected.remove("minecraft:" + b.toLowerCase(Locale.ROOT)));

        assertTrue(expected.size() > 100, "parsed too little of live DelveItems: " + expected.size());
        assertEquals(new java.util.TreeSet<>(expected), new java.util.TreeSet<>(DelveKitItems.candidates()));
    }

    @Test
    void totemsAndAnchorsStackTo16LikeLive() throws IOException {
        String src = live("DelveItems.java.txt");
        assertTrue(src.contains("case TOTEM_OF_UNDYING, RESPAWN_ANCHOR -> 16;"), "live stack sizes changed");
        assertEquals(16, DelveKitItems.SMALL_STACK);
    }

    @Test
    void delveDefaultKitMatchesLive() throws IOException {
        String src = block(live("KitManager.java.txt"), "public static KitManager.Kit defaultKit()");
        Map<Integer, String> live = new TreeMap<>();
        Matcher m = Pattern.compile("contents\\[(\\d+)] = DelveItems\\.full\\(Material\\.([A-Z_]+)\\)").matcher(src);
        while (m.find()) {
            live.put(Integer.parseInt(m.group(1)), "minecraft:" + m.group(2).toLowerCase(Locale.ROOT));
        }
        List<String> armor = materials(block(src, "ItemStack[] armor = new ItemStack[]{"));
        for (int i = 0; i < armor.size(); i++) {
            live.put(Kit.BOOTS + i, "minecraft:" + armor.get(i));
        }
        Matcher off = Pattern.compile("DelveItems\\.full\\(Material\\.([A-Z_]+)\\)\\);\\s*}\\s*$").matcher(src.strip());
        assertTrue(off.find(), "live default kit has no offhand");
        live.put(Kit.OFFHAND, "minecraft:" + off.group(1).toLowerCase(Locale.ROOT));

        Kit cc = DefaultKits.get("delve");
        Map<Integer, String> ours = new TreeMap<>();
        cc.items.forEach((slot, item) -> ours.put(slot, KitItem.id(item)));
        assertEquals(live, ours);
        for (Map.Entry<Integer, JsonObject> e : cc.items.entrySet()) {
            String id = KitItem.id(e.getValue());
            int count = KitItem.count(e.getValue());
            int full = DelveKitItems.smallStack(id) ? 16 : id.endsWith("_sword") || id.endsWith("_pickaxe")
                || id.contains("netherite_") ? 1 : 64;
            assertEquals(full, count, "live gives a full stack: " + id);
        }
    }
}
