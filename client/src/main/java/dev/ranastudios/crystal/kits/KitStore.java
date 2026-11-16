package dev.ranastudios.crystal.kits;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.protocol.kit.DefaultKits;
import dev.ranastudios.crystal.protocol.kit.Kit;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Kits on disk: one JSON file per kit in .crystal/kits/, shared by every
 * world. Default kits are written on first run and can be edited, renamed or
 * deleted like any other; Reset and Restore defaults bring them back.
 * Writes go to a temp file first, so a crash never leaves half a kit.
 */
public final class KitStore {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String STATE = "state.json";

    public record Entry(String id, Path file, Kit kit) {
        public boolean isDefault() {
            return id.equals(kit.base) && DefaultKits.isDefault(id);
        }
    }

    /** Defaults first in their own order, then the player's kits oldest first. */
    public static final Comparator<Entry> ORDER = Comparator
        .comparingInt((Entry e) -> {
            int i = DefaultKits.ids().indexOf(e.id());
            return i < 0 ? Integer.MAX_VALUE : i;
        })
        .thenComparingLong(e -> e.kit().created)
        .thenComparing(Entry::id);

    private final Path root;
    private State state;

    /** What the Kits screen remembers between sessions. */
    public static final class State {
        public boolean seeded;
        /** Which default layouts are on disk: 2 = Edo's layouts (D-32). */
        public int defaultsVersion;
        /** Ruleset to the selected kit's id (D-31). */
        public java.util.Map<String, String> selected = new java.util.HashMap<>();
        public boolean refill;
    }

    /** The kit a ruleset starts with: Tier Test, or live's kit in Delve (D-31). */
    public static String defaultSelection(String ruleset) {
        return Kit.DELVE.equals(ruleset) ? "delve" : "tt";
    }

    public KitStore(Path root) {
        this.root = root;
    }

    public Path root() {
        return root;
    }

    // ------------------------------------------------------------------ state

    public State state() {
        if (state == null) {
            state = new State();
            Path f = root.resolve(STATE);
            if (Files.exists(f)) {
                try {
                    State s = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), State.class);
                    if (s != null) {
                        state = s;
                    }
                } catch (IOException | RuntimeException e) {
                    LOGGER.warn("Crystal: unreadable {}, starting fresh", f, e);
                }
            }
        }
        return state;
    }

    public void saveState() {
        write(root.resolve(STATE), GSON.toJson(state()));
    }

    /** First run: write the default kits. Once seeded, deleted defaults stay deleted until Restore defaults. */
    public void seed(long now) {
        if (state().selected == null) {
            state().selected = new java.util.HashMap<>();
        }
        if (!state().seeded) {
            restoreDefaults(now);
            state().seeded = true;
            state().defaultsVersion = 2;
            saveState();
        }
        if (state().defaultsVersion < 2) {
            // Default kits nobody edited get Edo's layouts (D-32); edited ones stay as they are
            for (var e : DefaultKits.OLD_LAYOUTS.entrySet()) {
                get(e.getKey()).filter(KitStore.Entry::isDefault)
                    .filter(k -> DefaultKits.fingerprint(k.kit()).equals(e.getValue()))
                    .ifPresent(this::reset);
            }
            state().defaultsVersion = 2;
            saveState();
        }
    }

    /**
     * The selected kit of a ruleset: the one the player picked, else the
     * default (Tier Test / Delve), else the first kit of that ruleset.
     */
    public Optional<Entry> selected(String ruleset) {
        Optional<Entry> picked = get(state().selected.get(ruleset)).filter(e -> e.kit().ruleset.equals(ruleset));
        if (picked.isPresent()) {
            return picked;
        }
        Optional<Entry> fallback = get(defaultSelection(ruleset)).filter(e -> e.kit().ruleset.equals(ruleset));
        return fallback.isPresent() ? fallback : list(ruleset).stream().findFirst();
    }

    public void select(Entry e) {
        state().selected.put(e.kit().ruleset, e.id());
        saveState();
    }

    // ------------------------------------------------------------------ kits

    public List<Entry> list() {
        List<Entry> out = new ArrayList<>();
        if (!Files.isDirectory(root)) {
            return out;
        }
        try (Stream<Path> files = Files.list(root)) {
            for (Path f : (Iterable<Path>) files::iterator) {
                String name = f.getFileName().toString();
                if (!name.endsWith(".json") || name.equals(STATE)) {
                    continue;
                }
                String id = name.substring(0, name.length() - 5);
                if (!isValidId(id)) {
                    continue;
                }
                read(id, f).ifPresent(out::add);
            }
        } catch (IOException e) {
            LOGGER.warn("Crystal: could not list kits in {}", root, e);
        }
        out.sort(ORDER);
        return out;
    }

    public List<Entry> list(String ruleset) {
        return list().stream().filter(e -> e.kit().ruleset.equals(ruleset)).toList();
    }

    public Optional<Entry> get(@Nullable String id) {
        if (id == null || !isValidId(id)) {
            return Optional.empty();
        }
        return read(id, root.resolve(id + ".json"));
    }

    private static Optional<Entry> read(String id, Path f) {
        if (!Files.isRegularFile(f)) {
            return Optional.empty();
        }
        try {
            return Optional.of(new Entry(id, f, Kit.fromJsonString(Files.readString(f, StandardCharsets.UTF_8))));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Crystal: skipping unreadable kit {}", f, e);
            return Optional.empty();
        }
    }

    public void save(Entry e) {
        write(e.file(), e.kit().toJsonString());
    }

    public Entry create(Kit kit, long now) {
        Kit k = kit.copy();
        k.base = null;
        k.created = now;
        String id = newId(k.name);
        Entry e = new Entry(id, root.resolve(id + ".json"), k);
        save(e);
        return e;
    }

    public Entry duplicate(Entry source, long now) {
        Kit k = source.kit().copy();
        k.name = Kit.clampName(k.name + " (copy)");
        return create(k, now);
    }

    /** Back to the default it came from, name included. False for the player's own kits. */
    public boolean reset(Entry e) {
        Kit fresh = e.kit().base == null ? null : DefaultKits.get(e.kit().base);
        if (fresh == null) {
            return false;
        }
        fresh.created = e.kit().created;
        save(new Entry(e.id(), e.file(), fresh));
        return true;
    }

    /** Writes every default kit that is missing; existing ones (edited or not) are kept. */
    public int restoreDefaults(long now) {
        int n = 0;
        for (String id : DefaultKits.ids()) {
            Path f = root.resolve(id + ".json");
            if (!Files.exists(f)) {
                Kit k = DefaultKits.get(id);
                k.created = now;
                write(f, k.toJsonString());
                n++;
            }
        }
        return n;
    }

    /** Moves the kit file to the Recycle Bin. Blocking: call off the render thread. */
    public void delete(Entry e) throws IOException {
        dev.ranastudios.crystal.practice.Trash.move(e.file());
    }

    private String newId(String name) {
        String slug = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (slug.length() > 24) {
            slug = slug.substring(0, 24).replaceAll("-$", "");
        }
        if (slug.isEmpty()) {
            slug = "kit";
        }
        String id;
        do {
            id = slug + "-" + Integer.toString(RANDOM.nextInt(36 * 36 * 36 * 36), 36);
        } while (Files.exists(root.resolve(id + ".json")) || DefaultKits.isDefault(id));
        return id;
    }

    /** Ids are file names: lowercase letters, digits, - and _ only. */
    public static boolean isValidId(String id) {
        return id.length() <= 40 && id.matches("[a-z0-9_-]+");
    }

    private void write(Path f, String text) {
        try {
            Files.createDirectories(root);
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** For world kits: the kit as JSON text, or null when it's gone. */
    public @Nullable String json(@Nullable String id) {
        return get(id).map(e -> e.kit().toJsonString()).orElse(null);
    }
}
