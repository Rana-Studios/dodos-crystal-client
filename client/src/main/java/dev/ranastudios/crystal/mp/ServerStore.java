package dev.ranastudios.crystal.mp;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.mojang.logging.LogUtils;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * CC's server list (DESIGN §Multiplayer): {@code .crystal/servers.json},
 * separate from vanilla's servers.dat, which CC reads once (the first time
 * the list opens) and never writes. Pure data: no Minecraft classes, so the
 * rules here (folders one level deep, sorting, tag filters) are unit-tested.
 */
public final class ServerStore {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    public static final int VERSION = 1;
    public static final int MAX_NAME = 48;
    public static final int MAX_TAG = 16;
    public static final int MAX_TAGS = 6;

    /** Muted colours for servers and tags; any {@code #rrggbb} works too. */
    public static final List<String> COLOURS = List.of("#8B6FD6", "#5C8FD6", "#4FA3A0", "#6FA35C", "#C9A445", "#D07A4A", "#C75D6E", "#8A8A99");

    public enum Sort { LAST_PLAYED, NAME, PING, PLAYERS }

    public static final class Folder {
        public String id = UUID.randomUUID().toString();
        public String name = "Folder";
        /** The folder it sits in; null at the top. Only one level of nesting. */
        public @Nullable String parent;
        public boolean collapsed;
    }

    public static final class Entry {
        public String id = UUID.randomUUID().toString();
        public String name = "Minecraft Server";
        public String ip = "";
        public @Nullable String folder;
        public List<String> tags = new ArrayList<>();
        public @Nullable String colour;
        public boolean pinned;
        /** Null = on (the default). */
        public @Nullable Boolean autoReconnect;
        /** "prompt", "enabled" or "disabled", as vanilla's resource pack choice. */
        public String resourcePacks = "prompt";
        public long lastJoined;
        public long playtimeMs;
        /** CrystalCore answered here at the last join (Bridge welcome). */
        public boolean crystalReady;
        /** Base64 PNG, the server's own icon from its last status answer. */
        public @Nullable String icon;

        public boolean reconnects() {
            return autoReconnect == null || autoReconnect;
        }
    }

    public static final class State {
        public int version = VERSION;
        /** Vanilla's list has been copied in once; never again. */
        public boolean imported;
        public String sort = Sort.LAST_PLAYED.name();
        public List<Folder> folders = new ArrayList<>();
        public List<Entry> servers = new ArrayList<>();
        public Map<String, String> tagColours = new LinkedHashMap<>();
    }

    private final @Nullable Path file;
    private State state = new State();

    public ServerStore(@Nullable Path file) {
        this.file = file;
    }

    public State state() {
        return state;
    }

    // ------------------------------------------------------------------ file

    public void load() {
        state = new State();
        if (file == null || !Files.exists(file)) {
            return;
        }
        try {
            State read = GSON.fromJson(Files.readString(file), State.class);
            if (read != null) {
                state = clean(read);
            }
        } catch (IOException | JsonParseException e) {
            LOGGER.warn("Crystal: unreadable {}, starting an empty server list", file, e);
        }
    }

    public void save() {
        if (file == null) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(state));
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOGGER.warn("Crystal: could not save {}", file, e);
        }
    }

    /** Repairs a hand-edited file: missing lists, folders deeper than one level, links to missing folders. */
    static State clean(State s) {
        if (s.folders == null) {
            s.folders = new ArrayList<>();
        }
        if (s.servers == null) {
            s.servers = new ArrayList<>();
        }
        if (s.tagColours == null) {
            s.tagColours = new LinkedHashMap<>();
        }
        s.folders.removeIf(f -> f == null || f.id == null);
        s.servers.removeIf(e -> e == null || e.id == null || e.ip == null || e.ip.isBlank());
        Map<String, Folder> byId = new LinkedHashMap<>();
        for (Folder f : s.folders) {
            byId.put(f.id, f);
            if (f.name == null || f.name.isBlank()) {
                f.name = "Folder";
            }
        }
        for (Folder f : s.folders) {
            Folder parent = f.parent == null ? null : byId.get(f.parent);
            // One level only: a parent that is itself nested, missing, or the folder itself is dropped
            if (parent == null || parent.parent != null || parent == f) {
                f.parent = null;
            }
        }
        for (Entry e : s.servers) {
            if (e.folder != null && !byId.containsKey(e.folder)) {
                e.folder = null;
            }
            if (e.tags == null) {
                e.tags = new ArrayList<>();
            }
            e.tags = cleanTags(e.tags);
            if (e.name == null || e.name.isBlank()) {
                e.name = "Minecraft Server";
            }
            e.name = clampName(e.name);
            if (!List.of("prompt", "enabled", "disabled").contains(e.resourcePacks)) {
                e.resourcePacks = "prompt";
            }
            if (e.colour != null && !validColour(e.colour)) {
                e.colour = null;
            }
        }
        try {
            Sort.valueOf(s.sort);
        } catch (IllegalArgumentException | NullPointerException ex) {
            s.sort = Sort.LAST_PLAYED.name();
        }
        s.version = VERSION;
        return s;
    }

    public static String clampName(String name) {
        String n = name.strip();
        return n.length() > MAX_NAME ? n.substring(0, MAX_NAME) : n;
    }

    /** Tags: trimmed, lower case, short, no duplicates, at most six. */
    public static List<String> cleanTags(List<String> tags) {
        List<String> out = new ArrayList<>();
        for (String t : tags) {
            if (t == null) {
                continue;
            }
            String c = t.strip().toLowerCase(Locale.ROOT);
            if (c.length() > MAX_TAG) {
                c = c.substring(0, MAX_TAG);
            }
            if (!c.isEmpty() && !out.contains(c) && out.size() < MAX_TAGS) {
                out.add(c);
            }
        }
        return out;
    }

    public static boolean validColour(String c) {
        return c.matches("#[0-9a-fA-F]{6}");
    }

    // ------------------------------------------------------------------ edits

    public Entry add(String name, String ip, @Nullable String folder) {
        Entry e = new Entry();
        e.name = clampName(name.isBlank() ? "Minecraft Server" : name);
        e.ip = ip.strip();
        e.folder = folder != null && folder(folder).isPresent() ? folder : null;
        state.servers.add(e);
        return e;
    }

    public Optional<Entry> entry(String id) {
        return state.servers.stream().filter(e -> e.id.equals(id)).findFirst();
    }

    public Optional<Folder> folder(String id) {
        return state.folders.stream().filter(f -> f.id.equals(id)).findFirst();
    }

    public Optional<Entry> byIp(String ip) {
        String want = ip.strip().toLowerCase(Locale.ROOT);
        return state.servers.stream().filter(e -> e.ip.strip().toLowerCase(Locale.ROOT).equals(want)).findFirst();
    }

    public void remove(Entry e) {
        state.servers.remove(e);
    }

    public Folder addFolder(String name, @Nullable String parent) {
        Folder f = new Folder();
        f.name = clampName(name.isBlank() ? "Folder" : name);
        f.parent = parent != null && canHoldFolders(parent) ? parent : null;
        state.folders.add(f);
        return f;
    }

    /** A folder can hold folders when it is at the top itself (one level of nesting). */
    public boolean canHoldFolders(String id) {
        return folder(id).map(f -> f.parent == null).orElse(false);
    }

    public List<Folder> children(@Nullable String parent) {
        return state.folders.stream().filter(f -> java.util.Objects.equals(f.parent, parent)).toList();
    }

    /**
     * Drag and drop: moves a server into a folder (null = the top). Returns
     * false when nothing changed.
     */
    public boolean move(Entry e, @Nullable String folder) {
        String target = folder != null && folder(folder).isPresent() ? folder : null;
        if (java.util.Objects.equals(e.folder, target)) {
            return false;
        }
        e.folder = target;
        return true;
    }

    /**
     * Drag and drop: puts a folder into another (null = the top). Refused when
     * it would nest two levels deep: the target must be at the top and the
     * moved folder must hold no folders itself.
     */
    public boolean moveFolder(Folder f, @Nullable String into) {
        if (into == null) {
            if (f.parent == null) {
                return false;
            }
            f.parent = null;
            return true;
        }
        if (into.equals(f.id) || !canHoldFolders(into) || !children(f.id).isEmpty() || into.equals(f.parent)) {
            return false;
        }
        f.parent = into;
        return true;
    }

    /** Deletes a folder; what it held moves up to its parent. */
    public void removeFolder(Folder f) {
        for (Entry e : state.servers) {
            if (f.id.equals(e.folder)) {
                e.folder = f.parent;
            }
        }
        for (Folder child : state.folders) {
            if (f.id.equals(child.parent)) {
                child.parent = null;
            }
        }
        state.folders.remove(f);
    }

    public String tagColour(String tag) {
        String c = state.tagColours.get(tag);
        if (c != null && validColour(c)) {
            return c;
        }
        // A stable default per tag, so a new tag never looks like a neighbour by accident
        return COLOURS.get(Math.floorMod(tag.hashCode(), COLOURS.size()));
    }

    // ------------------------------------------------------------------ views

    public Sort sort() {
        return Sort.valueOf(state.sort);
    }

    /**
     * The servers of one folder in display order: pinned first, then by the
     * sort, ties by name. {@code tag} filters (null = all); {@code ping} and
     * {@code players} come from the live pings (-1 = unknown, sorted last).
     */
    public List<Entry> servers(@Nullable String folder, @Nullable String tag,
                               java.util.function.ToLongFunction<Entry> ping, java.util.function.ToIntFunction<Entry> players) {
        Comparator<Entry> order = switch (sort()) {
            case NAME -> Comparator.comparing((Entry e) -> e.name.toLowerCase(Locale.ROOT));
            case PING -> Comparator.comparingLong((Entry e) -> {
                long p = ping.applyAsLong(e);
                return p < 0 ? Long.MAX_VALUE : p;
            });
            case PLAYERS -> Comparator.comparingInt((Entry e) -> -players.applyAsInt(e));
            case LAST_PLAYED -> Comparator.comparingLong((Entry e) -> -e.lastJoined);
        };
        return state.servers.stream()
            .filter(e -> java.util.Objects.equals(e.folder, folder))
            .filter(e -> tag == null || e.tags.contains(tag))
            .sorted(Comparator.comparing((Entry e) -> !e.pinned).thenComparing(order)
                .thenComparing(e -> e.name.toLowerCase(Locale.ROOT)))
            .toList();
    }

    /** Every tag in use, alphabetical: the filter bar. */
    public List<String> allTags() {
        return state.servers.stream().flatMap(e -> e.tags.stream()).distinct().sorted().toList();
    }

    /** Servers in a folder and its subfolders, for the folder's count. */
    public int count(String folder) {
        int n = (int) state.servers.stream().filter(e -> folder.equals(e.folder)).count();
        for (Folder child : children(folder)) {
            n += (int) state.servers.stream().filter(e -> child.id.equals(e.folder)).count();
        }
        return n;
    }
}
