package dev.ranastudios.crystal.protocol;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** JSON codec for bridge messages: {"type": "...", ...fields}. */
public final class Codec {
    private static final Gson GSON = new Gson();

    private Codec() {}

    public static byte[] encode(Message message) {
        JsonObject json = new JsonObject();
        switch (message) {
            case Message.Hello h -> {
                json.addProperty("type", "hello");
                json.addProperty("protocol", h.protocol());
                json.addProperty("clientVersion", h.clientVersion());
            }
            case Message.Welcome w -> {
                json.addProperty("type", "welcome");
                json.addProperty("coreVersion", w.coreVersion());
                JsonArray features = new JsonArray();
                w.features().forEach(features::add);
                json.add("features", features);
            }
            case Message.KitLoad k -> {
                json.addProperty("type", "kit.load");
                JsonArray items = new JsonArray();
                for (String item : k.items()) {
                    items.add(item == null ? JsonNull.INSTANCE : new JsonPrimitive(item));
                }
                json.add("items", items);
                json.addProperty("refill", k.refill());
            }
            case Message.KitResult r -> {
                json.addProperty("type", "kit.result");
                json.addProperty("ok", r.ok());
                json.addProperty("reason", r.reason());
            }
        }
        byte[] bytes = GSON.toJson(json).getBytes(StandardCharsets.UTF_8);
        if (bytes.length > Bridge.MAX_PAYLOAD) {
            throw new IllegalArgumentException("bridge payload " + bytes.length + " B > " + Bridge.MAX_PAYLOAD);
        }
        return bytes;
    }

    /** Empty for oversized, malformed or unknown messages: the bridge ignores them. */
    public static Optional<Message> decode(byte[] bytes) {
        if (bytes.length > Bridge.MAX_PAYLOAD) {
            return Optional.empty();
        }
        try {
            JsonElement root = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
            if (!root.isJsonObject()) {
                return Optional.empty();
            }
            JsonObject json = root.getAsJsonObject();
            String type = string(json, "type");
            if (type == null) {
                return Optional.empty();
            }
            return Optional.ofNullable(switch (type) {
                case "hello" -> new Message.Hello(json.get("protocol").getAsInt(), required(json, "clientVersion"));
                case "welcome" -> new Message.Welcome(required(json, "coreVersion"), strings(json, "features", false));
                case "kit.load" -> new Message.KitLoad(strings(json, "items", true), bool(json, "refill"));
                case "kit.result" -> new Message.KitResult(bool(json, "ok"), required(json, "reason"));
                default -> null;
            });
        } catch (RuntimeException e) {
            // Gson throws a zoo of unchecked exceptions on wrong shapes; all mean "ignore"
            return Optional.empty();
        }
    }

    private static String string(JsonObject json, String key) {
        JsonElement e = json.get(key);
        return e == null || e.isJsonNull() || !e.isJsonPrimitive() ? null : e.getAsString();
    }

    private static boolean bool(JsonObject json, String key) {
        JsonElement e = json.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
    }

    private static String required(JsonObject json, String key) {
        String s = string(json, key);
        if (s == null) {
            throw new IllegalStateException("missing " + key);
        }
        return s;
    }

    private static List<String> strings(JsonObject json, String key, boolean nullsAllowed) {
        List<String> out = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray(key)) {
            if (e.isJsonNull() && nullsAllowed) {
                out.add(null);
            } else if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
                out.add(e.getAsString());
            } else {
                throw new IllegalStateException("bad entry in " + key);
            }
        }
        return out;
    }
}
