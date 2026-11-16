package dev.ranastudios.crystal.protocol.kit;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reading and building items in Minecraft's ItemStack JSON. Only what kits
 * use: id, count, enchantments, a potion and damage.
 */
public final class KitItem {
    public static final String ENCHANTMENTS = "minecraft:enchantments";
    public static final String POTION_CONTENTS = "minecraft:potion_contents";
    public static final String DAMAGE = "minecraft:damage";

    private KitItem() {}

    public static JsonObject of(String id, int count) {
        JsonObject o = new JsonObject();
        o.addProperty("id", ns(id));
        o.addProperty("count", count);
        return o;
    }

    public static JsonObject of(String id) {
        return of(id, 1);
    }

    /** Adds enchantments as id → level pairs: {@code enchant(item, "sharpness", 5, "unbreaking", 3)}. */
    public static JsonObject enchant(JsonObject item, Object... pairs) {
        JsonObject levels = new JsonObject();
        for (int i = 0; i < pairs.length; i += 2) {
            levels.addProperty(ns((String) pairs[i]), (Integer) pairs[i + 1]);
        }
        components(item).add(ENCHANTMENTS, levels);
        return item;
    }

    public static JsonObject potion(JsonObject item, String potion) {
        JsonObject contents = new JsonObject();
        contents.addProperty("potion", ns(potion));
        components(item).add(POTION_CONTENTS, contents);
        return item;
    }

    private static JsonObject components(JsonObject item) {
        if (!item.has("components")) {
            item.add("components", new JsonObject());
        }
        return item.getAsJsonObject("components");
    }

    public static String ns(String id) {
        return id.contains(":") ? id : "minecraft:" + id;
    }

    // ------------------------------------------------------------------ reading

    /** Null when the item has no string id. */
    public static String id(JsonObject item) {
        JsonElement e = item.get("id");
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? ns(e.getAsString()) : null;
    }

    /** Vanilla's codec defaults a missing count to 1; anything that isn't a whole number reads as 0 (refused). */
    public static int count(JsonObject item) {
        JsonElement e = item.get("count");
        if (e == null) {
            return 1;
        }
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            return 0;
        }
        double d = e.getAsDouble();
        return d == Math.rint(d) && d >= 0 && d <= Integer.MAX_VALUE ? (int) d : 0;
    }

    /** Component name → value; empty when there are none. A components entry that isn't an object reads as one bad component. */
    public static Map<String, JsonElement> componentMap(JsonObject item) {
        Map<String, JsonElement> out = new LinkedHashMap<>();
        JsonElement e = item.get("components");
        if (e == null) {
            return out;
        }
        if (!e.isJsonObject()) {
            out.put("<components>", e);
            return out;
        }
        e.getAsJsonObject().entrySet().forEach(c -> out.put(c.getKey(), c.getValue()));
        return out;
    }

    /** Enchantment id → level. Null when the component is there but malformed. */
    public static Map<String, Integer> enchantments(JsonObject item) {
        Map<String, Integer> out = new LinkedHashMap<>();
        JsonElement e = componentMap(item).get(ENCHANTMENTS);
        if (e == null) {
            return out;
        }
        if (!e.isJsonObject()) {
            return null;
        }
        for (Map.Entry<String, JsonElement> l : e.getAsJsonObject().entrySet()) {
            if (!l.getValue().isJsonPrimitive() || !l.getValue().getAsJsonPrimitive().isNumber()) {
                return null;
            }
            double d = l.getValue().getAsDouble();
            if (d != Math.rint(d)) {
                return null;
            }
            out.put(ns(l.getKey()), (int) d);
        }
        return out;
    }

    /**
     * The potion id, "" when there is no potion component, null when the
     * component holds anything beyond a plain potion (custom effects, colour, name).
     */
    public static String potion(JsonObject item) {
        JsonElement e = componentMap(item).get(POTION_CONTENTS);
        if (e == null) {
            return "";
        }
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
            return ns(e.getAsString());
        }
        if (e.isJsonObject() && e.getAsJsonObject().size() == 1 && e.getAsJsonObject().get("potion") instanceof JsonPrimitive p
                && p.isString()) {
            return ns(p.getAsString());
        }
        return null;
    }

    /** Damage taken; 0 when absent, -1 when malformed. */
    public static int damage(JsonObject item) {
        JsonElement e = componentMap(item).get(DAMAGE);
        if (e == null) {
            return 0;
        }
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            return -1;
        }
        double d = e.getAsDouble();
        return d == Math.rint(d) && d >= 0 ? (int) d : -1;
    }
}
