package dev.ranastudios.crystal.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * One Crystal Options setting. Every setting has a default (what CC ships)
 * and a neutral value (what leaves vanilla unchanged); values read back from
 * config.json are always clamped to the setting, so a hand-edited file can't
 * feed the game something it can't handle.
 *
 * <p>{@code later} names the milestone a setting's feature arrives in: such a
 * setting is shown greyed out and can't be changed yet.
 */
public sealed interface Opt<T> {
    String id();

    Tab tab();

    /** Sub-heading inside the tab ("" for none). */
    String group();

    T def();

    T neutral();

    @Nullable String later();

    T read(@Nullable JsonElement e);

    JsonElement toJson(T value);

    default String label() {
        return "crystal.options." + id();
    }

    default String tooltip() {
        return label() + ".tip";
    }

    enum Tab { GENERAL, AESTHETIC, MODELS, RENDER, COMBAT, HUD }

    record Bool(String id, Tab tab, String group, boolean defValue, @Nullable String later) implements Opt<Boolean> {
        @Override
        public Boolean def() {
            return defValue;
        }

        @Override
        public Boolean neutral() {
            return false;
        }

        @Override
        public Boolean read(@Nullable JsonElement e) {
            return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() ? e.getAsBoolean() : defValue;
        }

        @Override
        public JsonElement toJson(Boolean value) {
            return new JsonPrimitive(value);
        }
    }

    /** A slider. {@code neutralValue} is the vanilla value (100% saturation, 0 ms ping). */
    record Int(String id, Tab tab, String group, int defValue, int neutralValue, int min, int max, int step, String unit,
               @Nullable String later) implements Opt<Integer> {
        public Int {
            if (min > max || defValue < min || defValue > max || neutralValue < min || neutralValue > max || step < 1) {
                throw new IllegalArgumentException(id);
            }
        }

        @Override
        public Integer def() {
            return defValue;
        }

        @Override
        public Integer neutral() {
            return neutralValue;
        }

        public int clamp(int v) {
            int c = Math.clamp(v, min, max);
            return min + Math.round((c - min) / (float) step) * step;
        }

        @Override
        public Integer read(@Nullable JsonElement e) {
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
                return defValue;
            }
            double d = e.getAsDouble();
            return Double.isFinite(d) ? clamp((int) Math.round(Math.clamp(d, -1e9, 1e9))) : defValue;
        }

        @Override
        public JsonElement toJson(Integer value) {
            return new JsonPrimitive(clamp(value));
        }
    }

    /** Options are ids; each label is "{@code label()}.{@code option}". */
    record Choice(String id, Tab tab, String group, String defValue, String neutralValue, List<String> options,
                  @Nullable String later) implements Opt<String> {
        public Choice {
            options = List.copyOf(options);
            if (!options.contains(defValue) || !options.contains(neutralValue)) {
                throw new IllegalArgumentException(id);
            }
        }

        @Override
        public String def() {
            return defValue;
        }

        @Override
        public String neutral() {
            return neutralValue;
        }

        @Override
        public String read(@Nullable JsonElement e) {
            if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() && options.contains(e.getAsString())) {
                return e.getAsString();
            }
            return defValue;
        }

        @Override
        public JsonElement toJson(String value) {
            return new JsonPrimitive(options.contains(value) ? value : defValue);
        }

        public String next(String current, int dir) {
            int i = options.indexOf(current);
            return options.get(Math.floorMod(i + dir, options.size()));
        }
    }

    /** A GLFW key code; -1 = unbound (the neutral value: no key does anything). */
    record Key(String id, Tab tab, String group, int defValue, @Nullable String later) implements Opt<Integer> {
        public static final int UNBOUND = -1;

        @Override
        public Integer def() {
            return defValue;
        }

        @Override
        public Integer neutral() {
            return UNBOUND;
        }

        @Override
        public Integer read(@Nullable JsonElement e) {
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
                return defValue;
            }
            int k = e.getAsInt();
            return k == UNBOUND || (k >= 32 && k <= 348) ? k : defValue;
        }

        @Override
        public JsonElement toJson(Integer value) {
            return new JsonPrimitive(value);
        }
    }

    /** Any subset of fixed options (Highlighted items). Neutral is the empty set. */
    record Multi(String id, Tab tab, String group, Set<String> defValue, List<String> options,
                 @Nullable String later) implements Opt<Set<String>> {
        public Multi {
            options = List.copyOf(options);
            defValue = Set.copyOf(defValue);
            if (!options.containsAll(defValue)) {
                throw new IllegalArgumentException(id);
            }
        }

        @Override
        public Set<String> def() {
            return defValue;
        }

        @Override
        public Set<String> neutral() {
            return Set.of();
        }

        @Override
        public Set<String> read(@Nullable JsonElement e) {
            if (e == null || !e.isJsonArray()) {
                return defValue;
            }
            Set<String> out = new LinkedHashSet<>();
            for (JsonElement x : e.getAsJsonArray()) {
                if (x.isJsonPrimitive() && x.getAsJsonPrimitive().isString() && options.contains(x.getAsString())) {
                    out.add(x.getAsString());
                }
            }
            return Set.copyOf(out);
        }

        @Override
        public JsonElement toJson(Set<String> value) {
            JsonArray a = new JsonArray();
            // Option order, so the file and share codes are stable
            for (String o : options) {
                if (value.contains(o)) {
                    a.add(o);
                }
            }
            return a;
        }
    }
}
