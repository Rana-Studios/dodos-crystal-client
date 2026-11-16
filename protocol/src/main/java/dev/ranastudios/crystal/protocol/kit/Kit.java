package dev.ranastudios.crystal.protocol.kit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Map;
import java.util.TreeMap;

/**
 * A kit as data: a name, the ruleset it belongs to and up to 41 items. Each
 * item is kept in Minecraft's own ItemStack JSON
 * ({@code {"id": "minecraft:totem_of_undying", "count": 1, "components": {...}}}),
 * so the client decodes it with vanilla's codec and the server and the rule
 * checks read the same shape without Minecraft on the classpath.
 *
 * <p>Slots: 0-8 hotbar, 9-35 inventory, 36-39 boots to helmet, 40 offhand.
 */
public final class Kit {
    public static final int FORMAT = 1;
    public static final int SLOTS = 41;
    public static final int BOOTS = 36;
    public static final int LEGGINGS = 37;
    public static final int CHESTPLATE = 38;
    public static final int HELMET = 39;
    public static final int OFFHAND = 40;
    public static final int MAX_NAME = 32;

    public static final String VANILLA = "vanilla";
    public static final String DELVE = "delve";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public String name;
    public String ruleset;
    /** The default kit this one is (or was reset from); null for the player's own kits. */
    public String base;
    public long created;
    /** Slot → item JSON; empty slots are absent. */
    public final TreeMap<Integer, JsonObject> items = new TreeMap<>();

    public Kit(String name, String ruleset) {
        this.name = name;
        this.ruleset = DELVE.equals(ruleset) ? DELVE : VANILLA;
    }

    public boolean delve() {
        return DELVE.equals(ruleset);
    }

    public Kit copy() {
        Kit k = new Kit(name, ruleset);
        k.base = base;
        k.created = created;
        items.forEach((slot, item) -> k.items.put(slot, item.deepCopy()));
        return k;
    }

    public void put(int slot, JsonObject item) {
        if (slot < 0 || slot >= SLOTS) {
            throw new IllegalArgumentException("slot " + slot);
        }
        if (item == null) {
            items.remove(slot);
        } else {
            items.put(slot, item);
        }
    }

    /** Total count of one item id across every slot. */
    public int total(String id) {
        int n = 0;
        for (JsonObject item : items.values()) {
            if (id.equals(KitItem.id(item))) {
                n += KitItem.count(item);
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ JSON

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("format", FORMAT);
        o.addProperty("name", name);
        o.addProperty("ruleset", ruleset);
        if (base != null) {
            o.addProperty("base", base);
        }
        if (created != 0) {
            o.addProperty("created", created);
        }
        JsonObject slots = new JsonObject();
        items.forEach((slot, item) -> slots.add(Integer.toString(slot), item.deepCopy()));
        o.add("items", slots);
        return o;
    }

    public String toJsonString() {
        return GSON.toJson(toJson());
    }

    /**
     * Reads a kit, repairing what a hand-edited file may get wrong: missing
     * name, unknown ruleset, slots out of range or items that aren't objects
     * are dropped rather than failing the whole kit.
     */
    public static Kit fromJson(JsonObject o) {
        String name = string(o, "name");
        Kit k = new Kit(name == null || name.isBlank() ? "Kit" : clampName(name), string(o, "ruleset"));
        k.base = string(o, "base");
        JsonElement created = o.get("created");
        if (created != null && created.isJsonPrimitive() && created.getAsJsonPrimitive().isNumber()) {
            k.created = created.getAsLong();
        }
        JsonElement items = o.get("items");
        if (items != null && items.isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : items.getAsJsonObject().entrySet()) {
                int slot;
                try {
                    slot = Integer.parseInt(e.getKey());
                } catch (NumberFormatException ex) {
                    continue;
                }
                if (slot >= 0 && slot < SLOTS && e.getValue().isJsonObject() && KitItem.id(e.getValue().getAsJsonObject()) != null) {
                    k.items.put(slot, repair(e.getValue().getAsJsonObject().deepCopy()));
                }
            }
        }
        return k;
    }

    public static Kit fromJsonString(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) {
            throw new IllegalArgumentException("not a kit");
        }
        return fromJson(root.getAsJsonObject());
    }

    /**
     * Stack size is never part of a kit item: Delve's 16 is added where a kit
     * loads. CC's M4 editor wrote "!minecraft:max_stack_size" (a marker that
     * removes the stack size) into every item it saved; files with it are
     * repaired on read.
     */
    static JsonObject repair(JsonObject item) {
        JsonElement c = item.get("components");
        if (c != null && c.isJsonObject()) {
            JsonObject comps = c.getAsJsonObject();
            comps.remove("!minecraft:max_stack_size");
            comps.remove("minecraft:max_stack_size");
            if (comps.size() == 0) {
                item.remove("components");
            }
        }
        return item;
    }

    public static String clampName(String name) {
        String s = name.strip();
        return s.length() > MAX_NAME ? s.substring(0, MAX_NAME) : s;
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }
}
