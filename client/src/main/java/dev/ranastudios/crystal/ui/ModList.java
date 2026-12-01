package dev.ranastudios.crystal.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.ranastudios.crystal.boot.ModClash;
import dev.ranastudios.crystal.boot.ModSync;
import dev.ranastudios.crystal.boot.ModToggles;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.api.metadata.ModOrigin;
import org.jspecify.annotations.Nullable;

import java.io.ByteArrayInputStream;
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
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * What the Mods screen lists (M9 stage 2, D-62): every mod in {@code mods/}, on ({@code .jar}) or
 * off ({@code .jar.disabled}), the mods the game loaded from elsewhere (the launcher), and pack mods
 * with no file at all. Sorted into Performance (the optimization pack), Your mods and Libraries.
 * Stage 3 (D-63): each mod also carries what Fabric checks (versions, what it needs and refuses),
 * so a mod that can't be on says why, and switching one on finds what it can't run with.
 */
public final class ModList {
    public enum Section { PERFORMANCE, YOURS, LIBRARIES }

    /** BLOCKED: off, and nothing on this screen can fix why (an old version, a mod that isn't there). */
    public enum Lock { NONE, CRYSTAL, FABRIC_API, LAUNCHER, BLOCKED }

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
        /** For the clash check: itself, then the libraries inside its jar. */
        public List<ModClash.Mod> parts = List.of();
        /** Pack mods: the mods that do its job ("Replaced by"). */
        public List<String> sameJob = List.of();
        /** An off mod: why Fabric would refuse it next to the mods that will be on, or null. */
        public ModClash.@Nullable Reason clash;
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
                        boolean library, @Nullable String icon, Map<String, List<String>> dependsOn, Map<String, List<String>> breaks,
                        List<String> nested) {}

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

        // The loaded mods, with the libraries they carry inside (jar-in-jar)
        Map<ModContainer, List<ModContainer>> nested = new HashMap<>();
        for (ModContainer c : FabricLoader.getInstance().getAllMods()) {
            nested.computeIfAbsent(root(c), k -> new ArrayList<>()).add(c);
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
            List<ModClash.Mod> parts = new ArrayList<>();
            parts.add(ModClash.of(c));
            for (ModContainer n : nested.get(c)) {
                m.provides.add(n.getMetadata().getId());
                m.provides.addAll(n.getMetadata().getProvides());
                if (n != c) {
                    parts.add(ModClash.of(n));
                }
            }
            m.parts = parts;
            for (ModDependency d : md.getDependencies()) {
                if (d.getKind() == ModDependency.Kind.DEPENDS) {
                    m.depends.add(d.getModId());
                }
            }
            boolean library = md.containsCustomValue("modmenu") && badges(md).contains("library")
                || KNOWN_LIBRARIES.contains(m.id) || languageAdapter(c);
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
                m.on = lower.endsWith(".jar") || ModToggles.turningOn(name);
                m.jar = f;
                m.iconPath = meta.icon();
                m.provides.add(meta.id());
                m.provides.addAll(meta.provides());
                m.depends.addAll(meta.depends());
                List<ModClash.Mod> parts = new ArrayList<>();
                parts.add(new ModClash.Mod(m.id, m.name, m.version, new HashSet<>(m.provides), ModClash.rules(meta.dependsOn()),
                    ModClash.rules(meta.breaks())));
                for (String n : meta.nested()) {
                    // Version unknown: Fabric may run a newer copy from another jar
                    parts.add(new ModClash.Mod(n, m.name, null, Set.of(n), List.of(), List.of()));
                    m.provides.add(n);
                }
                m.parts = parts;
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
            m.parts = ModClash.of(p);
            m.parts.forEach(x -> m.provides.addAll(x.answersTo()));
            place(m, false, pack, state);
            out.add(m);
        }

        clashes(out, pack);
        out.sort(Comparator.comparing((Mod m) -> m.lock != Lock.CRYSTAL).thenComparing(m -> m.name.toLowerCase(Locale.ROOT)));
        return out;
    }

    private static ModContainer root(ModContainer c) {
        while (c.getContainingMod().isPresent()) {
            c = c.getContainingMod().get();
        }
        return c;
    }

    /** Minecraft, Java, Fabric Loader and what comes with it: in the game, never on the list. */
    private static List<ModClash.Mod> base() {
        List<ModClash.Mod> out = new ArrayList<>();
        for (ModContainer c : FabricLoader.getInstance().getAllMods()) {
            ModMetadata r = root(c).getMetadata();
            if (HIDDEN.contains(r.getId()) || "builtin".equals(r.getType())) {
                out.add(ModClash.of(c));
            }
        }
        return out;
    }

    private static boolean waiting(Mod m) {
        return m.pack && m.file == null && !m.loaded;
    }

    /**
     * Why each off mod can't be on (D-63). Pack mods not downloaded yet go through ModSync's own
     * check, so the screen shows what the next start will do: one Fabric would refuse is off and
     * says why. Mods turned off by choice only show a clash or an old version, not "Needs X" for
     * a mod that's off too.
     */
    private static void clashes(List<Mod> all, Map<String, ModSync.PackMod> pack) {
        List<ModClash.Mod> on = new ArrayList<>(base());
        for (Mod m : all) {
            if (m.on && !waiting(m)) {
                on.addAll(m.parts);
            }
        }
        List<ModSync.PackMod> adding = all.stream().filter(m -> m.on && waiting(m)).map(m -> pack.get(m.id)).toList();
        Map<String, ModClash.Reason> refused = ModClash.refused(adding, List.copyOf(pack.values()), on);
        for (Mod m : all) {
            ModClash.Reason why = refused.get(m.id);
            if (why != null && waiting(m)) {
                m.on = false;
                m.clash = why;
            }
        }
        for (Mod m : all) {
            if (m.on && waiting(m)) {
                on.addAll(m.parts);
            }
        }
        for (Mod m : all) {
            if (!m.on && m.clash == null && !m.parts.isEmpty() && m.toggleable()) {
                ModClash.Reason why = ModClash.check(m.parts.get(0), carried(m), on, m.sameJob);
                m.clash = why != null && why.kind() != ModClash.Kind.MISSING ? why : null;
            }
            if (m.clash != null && m.toggleable() && !fixable(all, m.clash)) {
                m.lock = Lock.BLOCKED;
            }
        }
    }

    private static Set<String> carried(Mod m) {
        Set<String> out = new HashSet<>();
        for (int i = 1; i < m.parts.size(); i++) {
            out.add(m.parts.get(i).id());
        }
        return out;
    }

    /** The listed mod {@code id} belongs to (itself or a library in its jar), or null. */
    public static @Nullable Mod owner(List<Mod> all, String id) {
        for (Mod m : all) {
            if (m.parts.stream().anyMatch(p -> p.id().equals(id))) {
                return m;
            }
        }
        return null;
    }

    /** Switching it on here can deal with that: the other mod can be switched off, or the one it needs on. */
    private static boolean fixable(List<Mod> all, ModClash.Reason why) {
        return switch (why.kind()) {
            case NEWER -> false;
            case MISSING -> all.stream().anyMatch(x -> x.toggleable() && x.provides.contains(why.id()));
            case REPLACED, CLASH -> {
                Mod o = owner(all, why.id());
                yield o != null && o.toggleable();
            }
        };
    }

    private static void place(Mod m, boolean library, Map<String, ModSync.PackMod> pack, ModSync.State state) {
        ModSync.PackMod p = pack.get(m.id);
        m.pack = p != null;
        if (p != null) {
            m.sameJob = p.sameJob() == null ? List.of() : p.sameJob();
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

    /**
     * Libraries that don't carry Mod Menu's "library" badge: they do nothing by themselves and are only
     * there because other mods need them (D-73).
     */
    private static final Set<String> KNOWN_LIBRARIES = Set.of("fabric-language-kotlin", "fabric-language-scala",
        "architectury", "yet_another_config_lib_v3", "owo", "geckolib", "cloth-config", "cloth-config2", "midnightlib",
        "fzzy_config", "forgeconfigapiport", "puzzleslib", "balm", "collective", "resourcefullib", "libipn", "kotlinforforge");

    /** Whether a loaded mod adds a language to Fabric (its fabric.mod.json has "languageAdapters"). */
    private static boolean languageAdapter(ModContainer c) {
        try {
            Optional<Path> json = c.findPath("fabric.mod.json");
            if (json.isEmpty()) {
                return false;
            }
            try (var r = Files.newBufferedReader(json.get())) {
                return JsonParser.parseReader(r).getAsJsonObject().has("languageAdapters");
            }
        } catch (IOException | RuntimeException e) {
            return false;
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
                    JsonObject o;
                    try (InputStream in = zip.getInputStream(e)) {
                        o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                    }
                    meta = parse(o, nested(zip, o));
                }
            }
            META_CACHE.put(jar, Map.entry(key, meta == null
                ? new Meta("", "", "", "", Set.of(), Set.of(), false, null, Map.of(), Map.of(), List.of()) : meta));
            return meta;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** The ids of the mods inside a jar ("jars": jar-in-jar), and theirs in turn. */
    private static List<String> nested(ZipFile zip, JsonObject o) {
        List<String> out = new ArrayList<>();
        try {
            if (o.has("jars")) {
                for (JsonElement j : o.getAsJsonArray("jars")) {
                    ZipEntry inner = zip.getEntry(j.getAsJsonObject().get("file").getAsString());
                    if (inner != null) {
                        try (ZipInputStream in = new ZipInputStream(zip.getInputStream(inner))) {
                            nestedIds(in, out, 0);
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // A jar Fabric couldn't read either
        }
        return out;
    }

    private static void nestedIds(ZipInputStream in, List<String> out, int depth) throws IOException {
        Map<String, byte[]> jars = new HashMap<>();
        JsonObject fmj = null;
        for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
            if (e.getName().equals("fabric.mod.json")) {
                fmj = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            } else if (depth < 3 && e.getName().endsWith(".jar")) {
                jars.put(e.getName(), in.readAllBytes());
            }
        }
        if (fmj == null || !fmj.has("id")) {
            return;
        }
        out.add(fmj.get("id").getAsString());
        if (fmj.has("provides") && fmj.get("provides").isJsonArray()) {
            fmj.getAsJsonArray("provides").forEach(v -> out.add(v.getAsString()));
        }
        if (fmj.has("jars")) {
            for (JsonElement j : fmj.getAsJsonArray("jars")) {
                byte[] b = jars.get(j.getAsJsonObject().get("file").getAsString());
                if (b != null) {
                    try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(b))) {
                        nestedIds(z, out, depth + 1);
                    }
                }
            }
        }
    }

    /** {@code "id": "range"} or {@code "id": ["range", ...]}. */
    private static Map<String, List<String>> ranges(JsonObject o, String key) {
        Map<String, List<String>> out = new HashMap<>();
        if (o.has(key) && o.get(key).isJsonObject()) {
            for (var e : o.getAsJsonObject(key).entrySet()) {
                List<String> l = new ArrayList<>();
                if (e.getValue().isJsonArray()) {
                    e.getValue().getAsJsonArray().forEach(v -> l.add(v.getAsString()));
                } else {
                    l.add(e.getValue().getAsString());
                }
                out.put(e.getKey(), l);
            }
        }
        return out;
    }

    private static Meta parse(JsonObject o, List<String> nested) {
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
        // Mods that teach Fabric a language (Fabric Language Kotlin) only exist for other mods
        boolean library = KNOWN_LIBRARIES.contains(id) || o.has("languageAdapters");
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
        return new Meta(id, name, version, desc, provides, depends, library, icon, ranges(o, "depends"), ranges(o, "breaks"), nested);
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

    /**
     * What turning {@code target} on (with {@code coming}, the mods it needs) clashes with (D-63):
     * the mods to switch off (with the ones that need them), or why it can't be done here.
     */
    public record Clash(List<Mod> against, List<Mod> turnOff, ModClash.@Nullable Reason stop) {}

    public static Clash clash(List<Mod> all, Mod target, List<Mod> coming) {
        List<Mod> joining = new ArrayList<>(coming);
        joining.add(0, target);
        Set<Mod> off = new LinkedHashSet<>();
        List<Mod> against = new ArrayList<>();
        List<ModClash.Mod> base = base();
        boolean again = true;
        while (again) {
            again = false;
            for (Mod j : joining) {
                if (j.parts.isEmpty()) {
                    continue;
                }
                List<ModClash.Mod> others = new ArrayList<>(base);
                for (Mod m : all) {
                    if (m != j && !off.contains(m) && (joining.contains(m) || m.on)) {
                        others.addAll(m.parts);
                    }
                }
                ModClash.Reason why = ModClash.check(j.parts.get(0), carried(j), others, j.sameJob);
                if (why == null) {
                    continue;
                }
                Mod o = why.kind() == ModClash.Kind.REPLACED || why.kind() == ModClash.Kind.CLASH ? owner(all, why.id()) : null;
                if (o == null || !o.toggleable() || joining.contains(o)) {
                    return new Clash(List.of(), List.of(), why);
                }
                against.add(o);
                off.add(o);
                for (Mod d : dependents(all, o)) {
                    if (joining.contains(d)) {
                        return new Clash(List.of(), List.of(), why);
                    }
                    off.add(d);
                }
                again = true;
                break;
            }
        }
        return new Clash(against, List.copyOf(off), null);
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
