package dev.ranastudios.crystal.practice;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The practice worlds under .crystal/worlds: one folder each, holding a normal
 * singleplayer save plus crystal.json. No Minecraft classes here, so it is
 * unit-testable; Minecraft's own LevelStorageSource opens the same folders.
 */
public final class WorldStore {
    public static final String META = "crystal.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final SecureRandom RANDOM = new SecureRandom();

    /** A world folder and its metadata. */
    public record Entry(String id, Path dir, WorldMeta meta) {}

    private final Path root;

    public WorldStore(Path root) {
        this.root = root;
    }

    public Path root() {
        return root;
    }

    /** Pinned first in their own order, then the rest by last played (never played last, newest created first). */
    public static final Comparator<Entry> ORDER = Comparator
        .comparing((Entry e) -> !e.meta().pinned)
        .thenComparingInt(e -> e.meta().pinned ? e.meta().order : 0)
        .thenComparing(Comparator.comparingLong((Entry e) -> e.meta().lastPlayed).reversed())
        .thenComparing(Comparator.comparingLong((Entry e) -> e.meta().created).reversed())
        .thenComparing(Entry::id);

    /** Every world with a readable crystal.json, sorted by {@link #ORDER}. Folders without one are skipped. */
    public List<Entry> list() {
        List<Entry> out = new ArrayList<>();
        if (!Files.isDirectory(root)) {
            return out;
        }
        try (Stream<Path> dirs = Files.list(root)) {
            dirs.filter(Files::isDirectory).forEach(dir -> read(dir).ifPresent(out::add));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        out.sort(ORDER);
        return out;
    }

    public Optional<Entry> get(String id) {
        return isValidId(id) ? read(root.resolve(id)) : Optional.empty();
    }

    private static Optional<Entry> read(Path dir) {
        Path file = dir.resolve(META);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            WorldMeta meta = GSON.fromJson(Files.readString(file), WorldMeta.class);
            return meta == null ? Optional.empty() : Optional.of(new Entry(dir.getFileName().toString(), dir, meta.normalized()));
        } catch (IOException | JsonParseException e) {
            return Optional.empty();
        }
    }

    /** Writes crystal.json atomically: a crash mid-write leaves the old file, never half of one. */
    public void save(Entry entry) {
        try {
            Path tmp = entry.dir().resolve(META + ".tmp");
            Files.writeString(tmp, GSON.toJson(entry.meta()));
            Files.move(tmp, entry.dir().resolve(META), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** New folder with only crystal.json; Minecraft creates the save inside it on first play. */
    public Entry create(WorldMeta meta, long now) {
        meta.created = now;
        meta.lastPlayed = 0;
        meta.normalized();
        String id = newId(meta.name);
        Entry entry = new Entry(id, root.resolve(id), meta);
        try {
            Files.createDirectories(entry.dir());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        save(entry);
        return entry;
    }

    /** Pinned goes to the end of the pinned list; unpinned rejoins the last-played order. */
    public void setPinned(Entry entry, boolean pinned) {
        if (entry.meta().pinned == pinned) {
            return;
        }
        entry.meta().pinned = pinned;
        entry.meta().order = pinned ? list().stream().filter(e -> e.meta().pinned).mapToInt(e -> e.meta().order + 1).max().orElse(0) : 0;
        save(entry);
    }

    /** Moves a pinned world to {@code index} among the pinned worlds and renumbers them 0..n-1. */
    public void movePinned(String id, int index) {
        List<Entry> pinned = new ArrayList<>(list().stream().filter(e -> e.meta().pinned).toList());
        Entry moving = pinned.stream().filter(e -> e.id().equals(id)).findFirst().orElse(null);
        if (moving == null) {
            return;
        }
        pinned.remove(moving);
        pinned.add(Math.clamp(index, 0, pinned.size()), moving);
        for (int i = 0; i < pinned.size(); i++) {
            Entry e = pinned.get(i);
            if (e.meta().order != i) {
                e.meta().order = i;
                save(e);
            }
        }
    }

    /** Full copy under a new id, named "<name> (copy)", unpinned and with no scores. */
    public Entry duplicate(Entry source, long now) {
        WorldMeta meta = GSON.fromJson(GSON.toJson(source.meta()), WorldMeta.class).normalized();
        meta.name = source.meta().name + " (copy)";
        meta.pinned = false;
        meta.order = 0;
        meta.created = now;
        meta.lastPlayed = 0;
        meta.playtimeMs = 0;
        meta.bestScore = -1;
        meta.recentScores = new ArrayList<>();
        String id = newId(meta.name);
        Path target = root.resolve(id);
        copyTree(source.dir(), target);
        Entry entry = new Entry(id, target, meta);
        save(entry);
        return entry;
    }

    /**
     * Imports a zip as a new world. Someone else's playtime and scores don't carry
     * over; the name does.
     */
    public Entry importZip(Path zip, long now) throws IOException {
        Path target = root.resolve(newId("imported"));
        WorldZip.extract(zip, target, WorldZip.MAX_BYTES, WorldZip.MAX_ENTRIES);
        Optional<Entry> read = read(target);
        if (read.isEmpty()) {
            WorldZip.deleteTree(target);
            throw new WorldZip.BadZipException("crystal.json is unreadable");
        }
        WorldMeta meta = read.get().meta();
        meta.pinned = false;
        meta.order = 0;
        meta.created = now;
        meta.lastPlayed = 0;
        meta.playtimeMs = 0;
        meta.bestScore = -1;
        meta.recentScores = new ArrayList<>();
        Entry entry = new Entry(read.get().id(), target, meta);
        save(entry);
        return entry;
    }

    /** Folder name from the world name: lowercase ASCII, dashes, plus a random suffix so names can repeat. */
    String newId(String name) {
        String slug = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (slug.length() > 24) {
            slug = slug.substring(0, 24).replaceAll("-$", "");
        }
        if (slug.isEmpty()) {
            slug = "world";
        }
        String id;
        do {
            id = slug + "-" + Integer.toString(RANDOM.nextInt(36 * 36 * 36 * 36), 36);
        } while (Files.exists(root.resolve(id)));
        return id;
    }

    public static boolean isValidId(String id) {
        return id != null && id.matches("[a-z0-9][a-z0-9-]{0,40}");
    }

    /** Files Minecraft holds open or regenerates; never copied or exported. */
    static boolean skipped(Path relative) {
        return relative.getNameCount() == 1 && relative.getFileName().toString().equals("session.lock");
    }

    static void copyTree(Path from, Path to) {
        try {
            Files.walkFileTree(from, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                    Files.createDirectories(to.resolve(from.relativize(dir).toString()));
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Path rel = from.relativize(file);
                    if (!skipped(rel)) {
                        Files.copy(file, to.resolve(rel.toString()), StandardCopyOption.COPY_ATTRIBUTES);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
