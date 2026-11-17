package dev.ranastudios.crystal.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.Consumer;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Crystal Options values: {@code .crystal/config.json}, versioned. Only
 * settings that differ from their default are written, so a new CC version
 * with a better default reaches everyone who never touched that setting.
 *
 * <p>Changes apply immediately (no Save button); the file is written at most
 * once a second and when Crystal Options closes.
 */
public final class CrystalConfig {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    public static final int VERSION = 1;
    public static final String CODE_PREFIX = "CO1.";
    private static final int MAX_CODE = 16_000;
    private static final int MAX_JSON = 64 * 1024;

    private static JsonObject values = new JsonObject();
    private static @Nullable Path file;
    private static boolean dirty;
    private static long lastSave;
    /** Bumped on every change; render code caches against it. */
    private static int revision;
    private static final List<Consumer<Opt<?>>> listeners = new ArrayList<>();

    private CrystalConfig() {}

    // ------------------------------------------------------------------ values

    @SuppressWarnings("unchecked")
    public static <T> T get(Opt<T> opt) {
        if (opt.later() != null) {
            return opt.def();
        }
        return opt.read(values.get(opt.id()));
    }

    public static boolean on(Opt.Bool opt) {
        return get(opt);
    }

    public static int i(Opt.Int opt) {
        return get(opt);
    }

    public static String s(Opt.Choice opt) {
        return get(opt);
    }

    public static <T> void set(Opt<T> opt, T value) {
        if (opt.later() != null) {
            return;
        }
        JsonElement json = opt.toJson(value);
        T clamped = opt.read(json);
        if (clamped.equals(get(opt))) {
            return;
        }
        if (clamped.equals(opt.def())) {
            values.remove(opt.id());
        } else {
            values.add(opt.id(), json);
        }
        changed(opt);
    }

    public static <T> void reset(Opt<T> opt) {
        set(opt, opt.def());
    }

    public static boolean isDefault(Opt<?> opt) {
        return get(opt).equals(opt.def());
    }

    public static int revision() {
        return revision;
    }

    public static void listen(Consumer<Opt<?>> l) {
        listeners.add(l);
    }

    private static void changed(@Nullable Opt<?> opt) {
        revision++;
        dirty = true;
        for (Consumer<Opt<?>> l : listeners) {
            try {
                l.accept(opt);
            } catch (RuntimeException e) {
                LOGGER.warn("Crystal: settings listener failed", e);
            }
        }
    }

    // ------------------------------------------------------------------ file

    /** Reads config.json. {@code migrate} fills values from older files the first time. */
    public static void load(Path path, Consumer<JsonObject> migrate) {
        file = path;
        values = new JsonObject();
        if (Files.exists(path)) {
            try {
                JsonElement root = JsonParser.parseString(Files.readString(path));
                if (root.isJsonObject() && root.getAsJsonObject().get("values") instanceof JsonObject v) {
                    values = clean(v);
                }
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("Crystal: unreadable {}, using defaults", path, e);
            }
        } else {
            migrate.accept(values);
            values = clean(values);
            dirty = !values.isEmpty();
        }
        revision++;
    }

    /** Keeps only known settings, clamped, and drops ones equal to their default. */
    private static JsonObject clean(JsonObject in) {
        JsonObject out = new JsonObject();
        for (Opt<?> o : Settings.all()) {
            put(out, o, in.get(o.id()));
        }
        return out;
    }

    private static <T> void put(JsonObject out, Opt<T> o, @Nullable JsonElement e) {
        if (e == null) {
            return;
        }
        T v = o.read(e);
        if (!v.equals(o.def())) {
            out.add(o.id(), o.toJson(v));
        }
    }

    /** Called every client tick: writes at most once a second. */
    public static void tick() {
        long now = System.currentTimeMillis();
        if (dirty && now - lastSave >= 1000) {
            save();
        }
    }

    public static void save() {
        lastSave = System.currentTimeMillis();
        if (!dirty || file == null) {
            return;
        }
        dirty = false;
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        root.add("values", values.deepCopy());
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(root));
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOGGER.warn("Crystal: could not save {}", file, e);
        }
    }

    // ------------------------------------------------------------------ share codes

    /** Every setting that differs from its default, as {@code CO1.<base64url(deflate(json))>}. */
    public static String exportCode() {
        byte[] json = values.toString().getBytes(StandardCharsets.UTF_8);
        Deflater d = new Deflater(Deflater.BEST_COMPRESSION);
        d.setInput(json);
        d.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        while (!d.finished()) {
            out.write(buf, 0, d.deflate(buf));
        }
        d.end();
        return CODE_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray());
    }

    /**
     * Replaces every setting with the code's (settings the code doesn't name
     * go back to their default). Keys are never imported: they belong to
     * this keyboard. Returns false and changes nothing for a bad code.
     */
    public static boolean importCode(String code) {
        JsonObject read = decode(code);
        if (read == null) {
            return false;
        }
        JsonObject next = clean(read);
        for (Opt<?> o : Settings.all()) {
            if (o instanceof Opt.Key) {
                next.remove(o.id());
                if (values.has(o.id())) {
                    next.add(o.id(), values.get(o.id()));
                }
            }
        }
        values = next;
        changed(null);
        return true;
    }

    static @Nullable JsonObject decode(String code) {
        String c = code.strip();
        if (!c.startsWith(CODE_PREFIX) || c.length() > MAX_CODE) {
            return null;
        }
        try {
            byte[] packed = Base64.getUrlDecoder().decode(c.substring(CODE_PREFIX.length()));
            Inflater inf = new Inflater();
            inf.setInput(packed);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) {
                    break;
                }
                out.write(buf, 0, n);
                if (out.size() > MAX_JSON) {
                    inf.end();
                    return null;
                }
            }
            inf.end();
            JsonElement e = JsonParser.parseString(out.toString(StandardCharsets.UTF_8));
            return e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (IllegalArgumentException | DataFormatException | com.google.gson.JsonParseException e) {
            return null;
        }
    }

    /** Resets every setting of one tab, keys included. */
    public static void resetTab(Opt.Tab tab) {
        boolean any = false;
        for (Opt<?> o : Settings.tab(tab)) {
            any |= values.remove(o.id()) != null;
        }
        if (any) {
            changed(null);
        }
    }

    /** For tests: start from defaults without a file. */
    static void resetForTest() {
        values = new JsonObject();
        file = null;
        dirty = false;
        listeners.clear();
    }
}
