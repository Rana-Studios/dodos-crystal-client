package dev.ranastudios.crystal.protocol.kit;

import com.google.gson.JsonObject;
import dev.ranastudios.crystal.protocol.Bridge;
import dev.ranastudios.crystal.protocol.Codec;
import dev.ranastudios.crystal.protocol.Message;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.zip.Deflater;

import static dev.ranastudios.crystal.protocol.kit.KitRules.RuleSet.*;
import static org.junit.jupiter.api.Assertions.*;

class KitTest {
    private static final FakeFacts F = FakeFacts.INSTANCE;

    private static Kit kit(String id) {
        return DefaultKits.get(id);
    }

    // ------------------------------------------------------------------ default kits

    @Test
    void everyFullDefaultKitFills36SlotsArmourAndOffhand() {
        for (String id : List.of("tt", "ht3", "excrystal", "meta", "smp")) {
            Kit k = kit(id);
            assertEquals(Kit.SLOTS, k.items.size(), id + " fills every slot");
            for (int s = 0; s < Kit.SLOTS; s++) {
                assertTrue(k.items.containsKey(s), id + " slot " + s);
            }
            assertEquals("minecraft:totem_of_undying", KitItem.id(k.items.get(Kit.OFFHAND)), id + " offhand totem");
        }
        assertTrue(kit("custom").items.isEmpty());
        assertTrue(kit("delve_custom").items.isEmpty());
    }

    /** One short name per slot, row by row: hotbar, then inventory rows top to bottom. */
    private static String grid(Kit k) {
        StringBuilder sb = new StringBuilder();
        int[] first = {0, 9, 18, 27};
        for (int r : first) {
            for (int c = 0; c < 9; c++) {
                JsonObject item = k.items.get(r + c);
                String id = item == null ? "-" : KitItem.id(item).substring(10);
                String potion = item == null ? "" : KitItem.potion(item);
                String code = switch (id) {
                    case "totem_of_undying" -> "T";
                    case "ender_pearl" -> "P";
                    case "end_crystal" -> "C";
                    case "obsidian" -> "O";
                    case "golden_apple" -> "G";
                    case "respawn_anchor" -> "A";
                    case "glowstone" -> "L";
                    case "experience_bottle" -> "X";
                    case "splash_potion" -> potion.endsWith("strength") ? "Str" : "Spd";
                    default -> id;
                };
                sb.append(code).append(c < 8 ? " " : "");
            }
            sb.append(" | ");
        }
        return sb.toString().strip();
    }

    @Test
    void layoutsAreEdosKits() {
        // From Edo's screenshots (D-32)
        assertEquals("netherite_sword P O C G A L netherite_axe T | cobblestone firework_rocket T T T T T T shield | "
            + "mace elytra T T T T T T netherite_pickaxe | P P C C X X X crossbow arrow |", grid(kit("tt")));
        assertEquals("netherite_sword P O C G A L crossbow T | P P Str T T T Spd X X | P P Spd T T T Str X X | "
            + "P P C C G L L arrow X |", grid(kit("ht3")));
        assertEquals("diamond_sword P O C G elytra firework_rocket crossbow T | wind_charge wind_charge cobweb T T T Str Str Str | "
            + "P P C T T T Str Str Str | P P O C G firework_rocket firework_rocket arrow shield |", grid(kit("excrystal")));
        assertEquals("netherite_sword P O C G A L netherite_axe T | T T T T T T T T T | T T T T T T T T T | "
            + "P P C C P A L X X |", grid(kit("meta")));
        assertEquals("diamond_sword P O C G A L T T | P P T T T T T O O | P P T T T T T O O | P P T T T T T X X |",
            grid(kit("smp")));
        assertEquals(32, KitItem.count(kit("smp").items.get(4)));
        assertEquals(32, KitItem.count(kit("smp").items.get(5)));
        assertEquals(24, KitItem.count(kit("tt").items.get(10)));
    }

    @Test
    void oldLayoutsAreRecognisedSoUneditedDefaultsCanBeReplaced() {
        for (String id : DefaultKits.OLD_LAYOUTS.keySet()) {
            assertNotEquals(DefaultKits.OLD_LAYOUTS.get(id), DefaultKits.fingerprint(kit(id)), id + " has a new layout");
        }
        // Survives a trip through a kit file
        Kit k = kit("tt");
        assertEquals(DefaultKits.fingerprint(k), DefaultKits.fingerprint(Kit.fromJsonString(k.toJsonString())));
    }

    @Test
    void totemCountsMatchTheDesign() {
        assertEquals(14, kit("tt").total(KitRules.TOTEM));
        assertEquals(8, kit("ht3").total(KitRules.TOTEM));
        assertEquals(8, kit("excrystal").total(KitRules.TOTEM));
        assertEquals(20, kit("meta").total(KitRules.TOTEM));
        assertEquals(18, kit("smp").total(KitRules.TOTEM));
        // Delve: three stacks of 16
        assertEquals(48, kit("delve").total(KitRules.TOTEM));
    }

    @Test
    void armourIsNetheriteExceptExCrystalAndSmp() {
        for (String id : List.of("tt", "ht3", "meta")) {
            assertEquals("minecraft:netherite_helmet", KitItem.id(kit(id).items.get(Kit.HELMET)), id);
        }
        for (String id : List.of("excrystal", "smp")) {
            assertEquals("minecraft:diamond_chestplate", KitItem.id(kit(id).items.get(Kit.CHESTPLATE)), id);
        }
    }

    @Test
    void eachDefaultKitPassesItsOwnRules() {
        assertNull(KitRules.check(kit("tt"), TT, F));
        assertNull(KitRules.check(kit("ht3"), HT3, F));
        assertNull(KitRules.check(kit("excrystal"), EXCRYSTAL, F));
        assertNull(KitRules.check(kit("meta"), META, F));
        assertNull(KitRules.check(kit("smp"), SMP, F));
        assertNull(KitRules.check(kit("delve"), DELVE, F));
        for (String id : List.of("tt", "ht3", "excrystal", "meta", "smp")) {
            assertNull(KitRules.check(kit(id), ANY, F), id + " is vanilla-legal");
        }
    }

    @Test
    void ruleSetsBite() {
        assertEquals("too many totems (20, max 14)", KitRules.check(kit("meta"), TT, F));
        assertEquals("too many totems (14, max 8)", KitRules.check(kit("tt"), HT3, F));
        assertEquals("no anchors allowed", KitRules.check(kit("ht3"), EXCRYSTAL, F));
        assertNotNull(KitRules.check(kit("tt"), SMP, F));
        assertTrue(KitRules.check(kit("tt"), DELVE, F).contains("doesn't exist in Delve")
            || KitRules.check(kit("tt"), DELVE, F).contains("enchanted"));
    }

    @Test
    void delveDefaultIsLiveStartingKit() {
        Kit d = kit("delve");
        assertEquals(Kit.DELVE, d.ruleset);
        assertEquals(14, d.items.size());
        assertEquals(16, KitItem.count(d.items.get(Kit.OFFHAND)));
        assertEquals(16, KitItem.count(d.items.get(3)), "anchors stack to 16");
        for (JsonObject item : d.items.values()) {
            assertFalse(item.has("components"), "no enchantments in Delve: " + item);
        }
    }

    // ------------------------------------------------------------------ vanilla-legal

    private static Kit one(JsonObject item) {
        Kit k = new Kit("t", Kit.VANILLA);
        k.put(0, item);
        return k;
    }

    @Test
    void vanillaLegalRefusesWhatVanillaCant() {
        assertNotNull(KitRules.legal(one(KitItem.enchant(KitItem.of("diamond_sword"), "sharpness", 6)), F));
        assertNotNull(KitRules.legal(one(KitItem.enchant(KitItem.of("diamond_pickaxe"), "sharpness", 5)), F));
        assertNotNull(KitRules.legal(one(KitItem.enchant(KitItem.of("diamond_boots"), "protection", 4, "blast_protection", 4)), F));
        assertNotNull(KitRules.legal(one(KitItem.of("totem_of_undying", 2)), F));
        assertNotNull(KitRules.legal(one(KitItem.of("obsidian", 65)), F));
        assertNotNull(KitRules.legal(one(KitItem.of("obsidian", 0)), F));
        assertNotNull(KitRules.legal(one(KitItem.of("nonsense")), F));
        assertNotNull(KitRules.legal(one(KitItem.potion(KitItem.of("obsidian"), "strength")), F), "potion on a block");
        assertNotNull(KitRules.legal(one(KitItem.potion(KitItem.of("splash_potion"), "made_up")), F));
        assertNull(KitRules.legal(one(KitItem.potion(KitItem.of("splash_potion"), "long_strength")), F));
    }

    @Test
    void extraItemDataIsRefused() {
        JsonObject named = KitItem.of("netherite_sword");
        JsonObject comps = new JsonObject();
        comps.addProperty("minecraft:custom_name", "{\"text\":\"x\",\"clickEvent\":{}}");
        named.add("components", comps);
        assertTrue(KitRules.legal(one(named), F).contains("extra item data"));

        JsonObject customPotion = KitItem.of("splash_potion");
        JsonObject pc = new JsonObject();
        pc.addProperty("potion", "minecraft:strength");
        pc.addProperty("custom_color", 1);
        JsonObject c2 = new JsonObject();
        c2.add(KitItem.POTION_CONTENTS, pc);
        customPotion.add("components", c2);
        assertTrue(KitRules.legal(one(customPotion), F).contains("custom potion"));

        JsonObject damaged = KitItem.of("netherite_sword");
        JsonObject c3 = new JsonObject();
        c3.addProperty(KitItem.DAMAGE, 9999);
        damaged.add("components", c3);
        assertTrue(KitRules.legal(one(damaged), F).contains("impossible damage"));
    }

    @Test
    void delveRules() {
        Kit k = new Kit("t", Kit.DELVE);
        k.put(0, KitItem.of("totem_of_undying", 16));
        k.put(1, KitItem.of("respawn_anchor", 16));
        assertNull(KitRules.delve(k, F));
        k.put(1, KitItem.of("respawn_anchor", 17));
        assertTrue(KitRules.delve(k, F).contains("max 16"));
        k.put(1, KitItem.of("ender_pearl", 16));
        assertTrue(KitRules.delve(k, F).contains("doesn't exist in Delve"));
        k.put(1, KitItem.enchant(KitItem.of("netherite_sword"), "sharpness", 5));
        assertTrue(KitRules.delve(k, F).contains("enchanted"));
        k.put(1, KitItem.of("enchanted_golden_apple"));
        assertNotNull(KitRules.delve(k, F));
        k.put(1, KitItem.of("polished_deepslate_wall", 64));
        assertNull(KitRules.delve(k, F));
        k.put(1, KitItem.of("stone_wall"));
        assertNotNull(KitRules.delve(k, F), "a shape Minecraft doesn't have");
    }

    @Test
    void checkAnyPassesWhenOneAllowedSetPasses() {
        assertNull(KitRules.checkAny(kit("delve"), List.of(TT, DELVE), F));
        assertNull(KitRules.checkAny(kit("tt"), List.of(TT, DELVE), F));
        String why = KitRules.checkAny(kit("meta"), List.of(TT, DELVE), F);
        assertTrue(why.startsWith("Tier Test: too many totems"), why);
        assertTrue(why.contains("Delve: "), why);
        assertEquals("this server allows no kits", KitRules.checkAny(kit("tt"), List.of(), F));
    }

    // ------------------------------------------------------------------ files, codes, the wire

    @Test
    void kitJsonRoundTripsAndRepairs() {
        Kit k = kit("ht3");
        k.created = 1234;
        Kit back = Kit.fromJsonString(k.toJsonString());
        assertEquals(k.toJson(), back.toJson());

        Kit broken = Kit.fromJsonString("{\"ruleset\":\"weird\",\"items\":{\"0\":{\"id\":\"minecraft:stone\"},"
            + "\"41\":{\"id\":\"minecraft:stone\"},\"x\":{},\"2\":5,\"3\":{\"count\":4}}}");
        assertEquals("Kit", broken.name);
        assertEquals(Kit.VANILLA, broken.ruleset);
        assertEquals(List.of(0), new ArrayList<>(broken.items.keySet()));
    }

    @Test
    void stackSizeMarkersFromTheM4EditorAreRepairedOnRead() {
        Kit k = Kit.fromJsonString("{\"items\":{\"0\":{\"id\":\"minecraft:ender_pearl\",\"count\":16,"
            + "\"components\":{\"!minecraft:max_stack_size\":{}}},\"1\":{\"id\":\"minecraft:totem_of_undying\","
            + "\"components\":{\"minecraft:max_stack_size\":16,\"minecraft:damage\":0}}}}");
        assertFalse(k.items.get(0).has("components"));
        assertEquals("{\"minecraft:damage\":0}", k.items.get(1).get("components").toString());
        assertNull(KitRules.legal(k, F));
    }

    @Test
    void shareCodesRoundTripWithoutBookkeeping() {
        Kit k = kit("tt");
        k.created = 99;
        String code = ShareCode.encode(k);
        assertTrue(code.startsWith("CK1."));
        assertTrue(code.length() < 3000, "a full kit is a pasteable line: " + code.length());
        Kit back = ShareCode.decode("  " + code + "\n");
        assertEquals(k.items, back.items);
        assertEquals("Tier Test", back.name);
        assertNull(back.base);
        assertEquals(0, back.created);
    }

    @Test
    void badShareCodesAreRefusedWithAReason() {
        assertEquals("not a Crystal kit code", assertThrows(IllegalArgumentException.class, () -> ShareCode.decode("hello")).getMessage());
        assertEquals("code is damaged", assertThrows(IllegalArgumentException.class, () -> ShareCode.decode("CK1.!!!")).getMessage());
        assertEquals("code is damaged", assertThrows(IllegalArgumentException.class, () -> ShareCode.decode("CK1.AAAA")).getMessage());
        String code = ShareCode.encode(kit("tt"));
        assertThrows(IllegalArgumentException.class, () -> ShareCode.decode(code.substring(0, code.length() / 2)));
    }

    @Test
    void zipBombsStopAtTheCap() {
        // 10 MB of spaces compresses to a few KB: must stop at 256 KB, not fill memory
        byte[] json = ("{\"name\":\"x\",\"items\":{}" + " ".repeat(10_000_000) + "}").getBytes(StandardCharsets.UTF_8);
        Deflater d = new Deflater(Deflater.BEST_COMPRESSION);
        d.setInput(json);
        d.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        while (!d.finished()) {
            out.write(buf, 0, d.deflate(buf));
        }
        String code = "CK1." + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray());
        assertTrue(code.length() < ShareCode.MAX_CODE);
        assertEquals("kit in the code is too big", assertThrows(IllegalArgumentException.class, () -> ShareCode.decode(code)).getMessage());
    }

    @Test
    void everyDefaultKitFitsInOneBridgeMessage() {
        for (String id : DefaultKits.ids()) {
            List<String> items = new ArrayList<>();
            for (int s = 0; s < Kit.SLOTS; s++) {
                JsonObject item = kit(id).items.get(s);
                items.add(item == null ? null : item.toString());
            }
            byte[] bytes = Codec.encode(new Message.KitLoad(items, false));
            assertTrue(bytes.length < Bridge.MAX_PAYLOAD / 2, id + ": " + bytes.length + " B");
        }
    }

    @Test
    void kitMessagesRoundTrip() {
        Message load = new Message.KitLoad(java.util.Arrays.asList("{\"id\":\"minecraft:stone\"}", null), true);
        assertEquals(load, Codec.decode(Codec.encode(load)).orElseThrow());
        Message result = new Message.KitResult(false, "too many totems");
        assertEquals(result, Codec.decode(Codec.encode(result)).orElseThrow());
        // Older shape without refill: replace
        assertEquals(new Message.KitLoad(List.of(), false),
            Codec.decode("{\"type\":\"kit.load\",\"items\":[]}".getBytes(StandardCharsets.UTF_8)).orElseThrow());
    }

    @Test
    void readersAcceptBothPotionShapes() {
        JsonObject a = KitItem.potion(KitItem.of("splash_potion"), "long_strength");
        JsonObject b = KitItem.of("splash_potion");
        JsonObject c = new JsonObject();
        c.addProperty(KitItem.POTION_CONTENTS, "long_strength");
        b.add("components", c);
        assertEquals("minecraft:long_strength", KitItem.potion(a));
        assertEquals("minecraft:long_strength", KitItem.potion(b));
        assertEquals(Map.of("minecraft:sharpness", 5), KitItem.enchantments(KitItem.enchant(KitItem.of("x"), "sharpness", 5)));
    }
}
