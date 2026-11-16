package dev.ranastudios.crystal.drills;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.List;

/**
 * One entry in a drill's settings schema. The Create and Edit screens are built
 * from these, and values read back from crystal.json are always clamped to the
 * schema, so a hand-edited file can't feed a drill something it can't handle.
 */
public sealed interface Setting<T> {
    String id();

    /** Translation key of the label. */
    String label();

    /** The default as an object (records hold it as a primitive). */
    T fallback();

    /** The stored value, or the default when missing or invalid. */
    T read(JsonObject values);

    JsonElement toJson(T value);

    record IntSetting(String id, String label, int defaultValue, int min, int max, int step, String unit) implements Setting<Integer> {
        public IntSetting {
            if (min > max || defaultValue < min || defaultValue > max || step < 1) {
                throw new IllegalArgumentException(id);
            }
        }

        @Override
        public Integer read(JsonObject values) {
            JsonElement e = values.get(id);
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
                return defaultValue;
            }
            double d = e.getAsDouble();
            if (Double.isNaN(d)) {
                return defaultValue;
            }
            return clamp((int) Math.round(Math.clamp(d, Integer.MIN_VALUE, Integer.MAX_VALUE)));
        }

        @Override
        public Integer fallback() {
            return defaultValue;
        }

        public int clamp(int v) {
            return Math.clamp(v, min, max);
        }

        @Override
        public JsonElement toJson(Integer value) {
            return new JsonPrimitive(clamp(value));
        }
    }

    record BoolSetting(String id, String label, boolean defaultValue) implements Setting<Boolean> {
        @Override
        public Boolean fallback() {
            return defaultValue;
        }

        @Override
        public Boolean read(JsonObject values) {
            JsonElement e = values.get(id);
            return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() ? e.getAsBoolean() : defaultValue;
        }

        @Override
        public JsonElement toJson(Boolean value) {
            return new JsonPrimitive(value);
        }
    }

    /** Options are ids; each label is "<label>.<option>". */
    record ChoiceSetting(String id, String label, String defaultValue, List<String> options) implements Setting<String> {
        public ChoiceSetting {
            options = List.copyOf(options);
            if (!options.contains(defaultValue)) {
                throw new IllegalArgumentException(id);
            }
        }

        @Override
        public String fallback() {
            return defaultValue;
        }

        @Override
        public String read(JsonObject values) {
            JsonElement e = values.get(id);
            if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() && options.contains(e.getAsString())) {
                return e.getAsString();
            }
            return defaultValue;
        }

        @Override
        public JsonElement toJson(String value) {
            return new JsonPrimitive(options.contains(value) ? value : defaultValue);
        }
    }
}
