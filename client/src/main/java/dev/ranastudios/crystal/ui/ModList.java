package dev.ranastudios.crystal.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.ranastudios.crystal.boot.ModSync;
import dev.ranastudios.crystal.boot.ModToggles;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.api.metadata.ModOrigin;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * What the Mods screen lists (M9 stage 2, D-62): every mod in {@code mods/}, on ({@code .jar}) or
 * off ({@code .jar.disabled}), the mods the game loaded from elsewhere (the launcher), and pack mods
 * with no file at all. Sorted into Performance (the optimization pack), Your mods and Libraries.
 */
public final class ModList {
    public enum Section { PERFORMANCE, YOURS, LIBRARIES }

    public enum Lock { NONE, CRYSTAL, FABRIC_API, LAUNCHER }

    public enum Badge { NONE, BUNDLED, OWN }

    public static final class Mod {
        public String id;
        public String name;
        public String version;
        public String description;
        public Section section;
        public Lock lock = Lock.NONE;
        public Badge badge = Badge.NONE;
        /** The file in mods/ (a name), or null (a pack mod with no file, or loaded from elsewhere). */
        public @Nullable String file;
        /** Running in this game. */
        public boolean loaded;
        /** On when the game next starts. */
        public boolean on;
        public boolean pack;
        public Set<String> provides = new HashSet<>();
        public Set<String> depends = new HashSet<>();
        /** Where its icon is: a loaded mod's container, or a jar to read it from. */
        @Nullable ModContainer container;
        @Nullable Path jar;
        @Nullable String iconPath;

        /** Changes when the game restarts. */
        public boolean changes() {
            return on != loaded && file != null;
        }

        public boolean toggleable() {
            return lock == Lock.NONE;
        }
    }

    private record Meta(String id, String name, String version, String description, Set<String> provides, Set<String> depends,
                        boolean library, @Nullable String icon) {}

    private record Key(long modified, long size) {}

    private static final Map<Path, Map.Entry<Key, Meta>> META_CACHE = new ConcurrentHashMap<>();
    private static final Set<String> HIDDEN = Set.of("minecraft", "java", "fabricloader", "mixinextras");

    private ModList() {}

    /** Reads the mods folder and the loaded mods. Cheap after the first call (jar metadata is cached). */
    public static List<Mod> read() {
        Path mods = ModSync.modsDir();
        Map<String, ModSync.PackMod> pack = new HashMap<>();
        for (ModSync.PackMod m : ModSync.pack()) {
            pack.put(m.id(), m);
        }
        ModSync.State state = ModSync.loadState();
        List<Mod> out = new ArrayList<>();
        Map<String, Mod> byFile = new HashMap<>();
        Set<String> ids = new HashSet<>();

        // The loaded mods, with the ids of the libraries they carry inside (jar-in-jar)
        Map<ModContainer, Set<String>> nested = new HashMap<>();
        for (ModContainer c : FabricLoader.getInstance().getAllMods()) {
            ModContainer root = c;
            while (root.getContainingMod().isPresent()) {
                root = root.getContainingMod().get();
            }
            Set<String> set = nested.computeIfAbsent(root, k -> new HashSet<>());
            set.add(c.getMetadata().getId());
            set.addAll(c.getMetadata().getProvides());
        }
        for (ModContainer c : nested.keySet()) {
            ModMetadata md = c.getMetadata();
            if (HIDDEN.contains(md.getId()) || "builtin".equals(md.getType())) {
                continue;
            }
            Mod m = new Mod();
            m.id = md.getId();
            m.name = md.getName();
            m.version = md.getVersion().getFriendlyString();
            m.description = firstLine(md.getDescription());
            m.loaded = true;
            m.on = true;
            m.container = c;
            m.iconPath = md.getIconPath(64).orElse(null);
            m.provides.addAll(nested.get(c));
            for (ModDependency d : md.getDependencies()) {
                if (d.getKind() == ModDependency.Kind.DEPENDS) {
                    m.depends.add(d.getModId());
                }
            }
            boolean library = md.containsCustomValue("modmenu") && badges(md).contains("library");
            Path file = c.getOrigin().getKind() == ModOrigin.Kind.PATH && c.getOrigin().getPaths().size() == 1
                ? c.getOrigin().getPaths().get(0) : null;
            if (file != null && Files.isRegularFile(file) && sameDir(file.getParent(), mods)) {
                m.file = file.getFileName().toString();
                m.on = !ModToggles.turningOff(m.file);
                byFile.put(m.file, m);
            } else {
                m.lock = Lock.LAUNCHER;
            }
            place(m, library, pack, state);
            out.add(m);
            ids.add(m.id);
        }

        // Files in mods/ the game didn't load: turned off (.jar.disabled), or turned on in this game
        try (Stream<Path> files = Files.list(mods)) {
            for (Path f : files.sorted().toList()) {
                String name = f.getFileName().toString();
                String lower = name.toLowerCase(Locale.ROOT);
                if (byFile.containsKey(name) || !(lower.endsWith(".jar") || lower.endsWith(".jar" + ModToggles.DISABLED))
                    || !Files.isRegularFile(f)) {
                    continue;
                }
                Meta meta = meta(f);
                if (meta == null || ids.contains(meta.id())) {
                    continue; // not a Fabric mod, or a second copy of one that's running
                }
                Mod m = new Mod();
                m.id = meta.id();
                m.name = meta.name();
                m.version = meta.version();
                m.description = meta.description();
                m.file = name;
                m.on = lower.endsWith(".jar");
                m.jar = f;
                m.iconPath = meta.icon();
                m.provides.add(meta.id());
                m.provides.addAll(meta.provides());
                m.depends.addAll(meta.depends());
                place(m, meta.library(), pack, state);
                out.add(m);
                ids.add(m.id);
            }
        } catch (IOException ignored) {
            // No mods folder: only the loaded mods
        }

        // Pack mods with no file: turned off and deleted, or not downloaded yet
        for (ModSync.PackMod p : pack.values()) {
            if (ids.contains(p.id())) {
                continue;
            }
            Mod m = new Mod();
            m.id = p.id();
            m.name = p.name();
            m.version = p.version();
            m.description = p.job();
            m.on = !state.off.contains(p.id());
            m.provides.add(p.id());
            place(m, false, pack, state);
            out.add(m);
        }

        out.sort(Comparator.comparing((Mod m) -> m.lock != Lock.CRYSTAL).thenComparing(m -> m.name.toLowerCase(Locale.ROOT)));
        return out;
    }

    private static void place(Mod m, boolean library, Map<String, ModSync.PackMod> pack, ModSync.State state) {
        ModSync.PackMod p = pack.get(m.id);
        m.pack = p != null;
        if (p != null) {
            m.description = p.job(); // CC's own words for what it does here
            ModSync.Installed inst = state.installed.get(m.id);
            boolean ours = m.file == null ? !m.loaded : inst != null && inst.file().equals(stripDisabled(m.file));
            m.badge = ours ? Badge.BUNDLED : Badge.OWN;
        }
        if (m.id.equals("crystal")) {
            m.lock = Lock.CRYSTAL;
        } else if (m.id.equals("fabric-api")) {
            m.lock = Lock.FABRIC_API;
        }
        if (m.id.equals("fabric-api") || m.id.equals("modmenu") || library) {
            m.section = Section.LIBRARIES;
        } else {
            m.section = p != null ? Section.PERFORMANCE : Section.YOURS;
        }
    }

    private static @Nullable String stripDisabled(@Nullable String file) {
        if (file == null) {
            return null;
        }
        return file.endsWith(ModToggles.DISABLED) ? file.substring(0, file.length() - ModToggles.DISABLED.length()) : file;
    }

    private static boolean sameDir(Path a, Path b) {
        try {
            return Files.isSameFile(a, b);
        } catch (IOException e) {
            return a.toAbsolutePath().normalize().equals(b.toAbsolutePath().normalize());
        }
    }

    private static Set<String> badges(ModMetadata md) {
        Set<String> out = new HashSet<>();
        try {
            var mm = md.getCustomValue("modmenu").getAsObject();
            if (mm.containsKey("badges")) {
                for (var v : mm.get("badges").getAsArray()) {
                    out.add(v.getAsString());
                }
            }
        } catch (RuntimeException ignored) {
            // Not the shape Mod Menu reads either
        }
        return out;
    }

    private static String firstLine(@Nullable String s) {
        if (s == null) {
            return "";
        }
        int nl = s.indexOf('\n');
        return (nl < 0 ? s : s.substring(0, nl)).strip();
    }

    /** fabric.mod.json of a jar the game didn't load; null if it has none. */
    private static @Nullable Meta meta(Path jar) {
        try {
            Key key = new Key(Files.getLastModifiedTime(jar).toMillis(), Files.size(jar));
            var hit = META_CACHE.get(jar);
            if (hit != null && hit.getKey().equals(key)) {
                return hit.getValue().id().isEmpty() ? null : hit.getValue();
            }
            Meta meta = null;
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                ZipEntry e = zip.getEntry("fabric.mod.json");
                if (e != null) {
                    try (InputStream in = zip.getInputStream(e)) {
                        meta = parse(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
                    }
                }
            }
            META_CACHE.put(jar, Map.entry(key, meta == null ? new Meta("", "", "", "", Set.of(), Set.of(), false, null) : meta));
            return meta;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static Meta parse(JsonObject o) {
        String id = o.get("id").getAsString();
        String name = o.has("name") ? o.get("name").getAsString() : id;
        String version = o.has("version") ? o.get("version").getAsString() : "";
        String desc = o.has("description") ? firstLine(o.get("description").getAsString()) : "";
        Set<String> provides = new HashSet<>();
        if (o.has("provides") && o.get("provides").isJsonArray()) {
            o.getAsJsonArray("provides").forEach(v -> provides.add(v.getAsString()));
        }
        Set<String> depends = new HashSet<>();
        if (o.has("depends") && o.get("depends").isJsonObject()) {
            depends.addAll(o.getAsJsonObject("depends").keySet());
        }
        boolean library = false;
        try {
            for (JsonElement b : o.getAsJsonObject("custom").getAsJsonObject("modmenu").getAsJsonArray("badges")) {
                library |= b.getAsString().equals("library");
            }
        } catch (RuntimeException ignored) {
            // No badges
        }
        String icon = null;
        JsonElement i = o.get("icon");
        if (i != null && i.isJsonPrimitive()) {
            icon = i.getAsString();
        } else if (i != null && i.isJsonObject()) {
            // Sizes to paths: the smallest that's at least 32 px, else the biggest
            int best = -1;
            for (var e : i.getAsJsonObject().entrySet()) {
                int size;
                try {
                    size = Integer.parseInt(e.getKey());
                } catch (NumberFormatException ex) {
                    continue;
                }
                if (best < 0 || (size >= 32 && (best < 32 || size < best)) || (best < 32 && size > best)) {
                    best = size;
                    icon = e.getValue().getAsString();
                }
            }
        }
        return new Meta(id, name, version, desc, provides, depends, library, icon);
    }

    /** The icon's PNG bytes, or null. */
    static byte @Nullable [] iconBytes(Mod m) {
        if (m.iconPath == null) {
            return null;
        }
        try {
            if (m.container != null) {
                var p = m.container.findPath(m.iconPath);
                return p.isPresent() ? Files.readAllBytes(p.get()) : null;
            }
            if (m.jar != null) {
                try (ZipFile zip = new ZipFile(m.jar.toFile())) {
                    ZipEntry e = zip.getEntry(m.iconPath.startsWith("/") ? m.iconPath.substring(1) : m.iconPath);
                    if (e != null) {
                        try (InputStream in = zip.getInputStream(e)) {
                            return in.readAllBytes();
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // The letter tile instead
        }
        return null;
    }

    // ------------------------------------------------------------------ dependencies

    /** True if a mod other than {@code except} that will be on provides {@code dep}. */
    private static boolean providedBy(List<Mod> all, String dep, Set<Mod> except) {
        for (Mod m : all) {
            if (m.on && !except.contains(m) && m.provides.contains(dep)) {
                return true;
            }
        }
        return false;
    }

    /** True if {@code dep} is something no listed mod gives (Minecraft, Java, a library from the launcher). */
    private static boolean outsideList(List<Mod> all, String dep) {
        return HIDDEN.contains(dep) || (FabricLoader.getInstance().isModLoaded(dep)
            && all.stream().noneMatch(m -> m.toggleable() && m.provides.contains(dep)));
    }

    /** Turning {@code target} off also turns these off: the mods that will be on and need it, and theirs in turn. */
    public static List<Mod> dependents(List<Mod> all, Mod target) {
        Set<Mod> going = new LinkedHashSet<>();
        going.add(target);
        ArrayDeque<Mod> queue = new ArrayDeque<>(going);
        while (!queue.isEmpty()) {
            Mod gone = queue.poll();
            for (Mod m : all) {
                if (!m.on || going.contains(m)) {
                    continue;
                }
                for (String dep : m.depends) {
                    if (gone.provides.contains(dep) && !providedBy(all, dep, going) && !outsideList(all, dep)) {
                        going.add(m);
                        queue.add(m);
                        break;
                    }
                }
            }
        }
        going.remove(target);
        return List.copyOf(going);
    }

    /** What turning {@code target} on needs. */
    public record Needs(List<Mod> turnOn, List<String> missing) {}

    public static Needs needs(List<Mod> all, Mod target) {
        Set<Mod> coming = new LinkedHashSet<>();
        Set<String> missing = new LinkedHashSet<>();
        ArrayDeque<Mod> queue = new ArrayDeque<>(List.of(target));
        Set<Mod> seen = new HashSet<>(List.of(target));
        while (!queue.isEmpty()) {
            Mod m = queue.poll();
            for (String dep : m.depends) {
                if (outsideList(all, dep) || providedBy(all, dep, Set.of())
                    || coming.stream().anyMatch(c -> c.provides.contains(dep)) || target.provides.contains(dep)) {
                    continue;
                }
                Mod off = all.stream().filter(x -> !x.on && x.toggleable() && x.provides.contains(dep)).findFirst().orElse(null);
                if (off == null) {
                    missing.add(dep);
                } else if (seen.add(off)) {
                    coming.add(off);
                    queue.add(off);
                }
            }
        }
        return new Needs(List.copyOf(coming), List.copyOf(missing));
    }
}
