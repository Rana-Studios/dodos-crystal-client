package dev.ranastudios.crystal.boot;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * CC's optimization pack (M9, D-01, D-61). Runs in preLaunch, before the window: compares the
 * mods folder with {@code crystal/modpack.json} (pinned by {@code tools/pin_modpack.py}) and
 * downloads what's missing from Modrinth, each file checked against its pinned sha512. True means
 * the mods folder changed and the game restarts once (FastRestart) so Fabric loads them.
 *
 * <ul>
 *   <li>A pack mod the player already has (any file, any version) is left alone: "Replaced by"
 *       their copy. Two copies of one mod would stop Fabric.</li>
 *   <li>CC remembers the files it added in {@code .crystal/modpack-state.json}. One the player
 *       deleted or disabled counts as turned off and is never downloaded again.</li>
 *   <li>A pinned version that moved replaces CC's own old file; if the old file can't be removed
 *       (open on Windows), the new one is dropped too and CC stays on the old one.</li>
 *   <li>Offline or a failed download: the game starts without that mod; next launch tries again.</li>
 *   <li>Mod Menu, when CC adds it, gets a config that keeps its buttons off the title and pause
 *       screens and its update checker off: it is only there so CC's Mods screen can open other
 *       mods' settings (Off = no trace).</li>
 * </ul>
 */
public final class ModSync {
    private static final Logger LOGGER = LogManager.getLogger("Crystal");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Duration BUDGET = Duration.ofSeconds(120);

    /**
     * One pack entry, as modpack.json has it. {@code version} is Modrinth's version name (what CC
     * records); {@code modVersion} the jar's own, which version ranges are checked against. The rest
     * come from the jar's fabric.mod.json (D-63): the ids it answers to, the libraries inside it,
     * what it needs and what it refuses, and which of those do its job ("Replaced by").
     */
    public record PackMod(String id, String name, String job, String version, String file, String url, long size, String sha512,
                          String modVersion, List<String> provides, List<String> nested,
                          Map<String, List<String>> depends, Map<String, List<String>> breaks, List<String> sameJob) {}

    private record Pack(String minecraft, List<PackMod> mods) {}

    /** What CC put in the mods folder, and what the player turned off. */
    public static final class State {
        @SerializedName("installed")
        public Map<String, Installed> installed = new TreeMap<>();
        @SerializedName("off")
        public TreeSet<String> off = new TreeSet<>();
        /** Updates waiting for the game to close (Windows keeps the old file open). */
        @SerializedName("pending")
        public Map<String, Pending> pending = new TreeMap<>();
        /** The Mods screen has told the player once what turning off a performance mod does (D-62). */
        @SerializedName("warned_off")
        public boolean warnedOff;
        /** Pack mods not downloaded because Fabric would refuse them, and why (D-63); checked every start. */
        @SerializedName("blocked")
        public Map<String, Blocked> blocked = new TreeMap<>();
    }

    public record Installed(String file, String version) {}

    /** {@code kind}: a {@link ModClash.Kind} name; {@code mod}, {@code name}: the other mod. */
    public record Blocked(String kind, String mod, String name) {}

    /** {@code old} goes and {@code next} (".crystal-next", ignored by Fabric) becomes {@code file}. */
    public record Pending(String old, String file, String version) {}

    private static final String NEXT = ".crystal-next";

    private ModSync() {}

    public static List<PackMod> pack() {
        try (InputStream in = ModSync.class.getResourceAsStream("/crystal/modpack.json")) {
            if (in == null) {
                return List.of();
            }
            Pack p = GSON.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), Pack.class);
            return p == null || p.mods() == null ? List.of() : p.mods();
        } catch (IOException | RuntimeException e) {
            LOGGER.error("Crystal: couldn't read the mod pack list", e);
            return List.of();
        }
    }

    public static Path modsDir() {
        try {
            // Fabric's own answer (a launcher can move the folder)
            Object loader = Class.forName("net.fabricmc.loader.impl.FabricLoaderImpl").getField("INSTANCE").get(null);
            return (Path) loader.getClass().getMethod("getModsDirectory").invoke(loader);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return FabricLoader.getInstance().getGameDir().resolve("mods");
        }
    }

    public static Path stateFile() {
        return FabricLoader.getInstance().getGameDir().resolve(".crystal").resolve("modpack-state.json");
    }

    public static State loadState() {
        Path f = stateFile();
        if (Files.isRegularFile(f)) {
            try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                State s = GSON.fromJson(r, State.class);
                if (s != null) {
                    if (s.installed == null) {
                        s.installed = new TreeMap<>();
                    }
                    if (s.off == null) {
                        s.off = new TreeSet<>();
                    }
                    if (s.pending == null) {
                        s.pending = new TreeMap<>();
                    }
                    if (s.blocked == null) {
                        s.blocked = new TreeMap<>();
                    }
                    return s;
                }
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("Crystal: unreadable {}, starting over", f, e);
            }
        }
        return new State();
    }

    public static void saveState(State s) {
        try {
            Files.createDirectories(stateFile().getParent());
            Files.writeString(stateFile(), GSON.toJson(s));
        } catch (IOException e) {
            LOGGER.warn("Crystal: couldn't save the mod pack state", e);
        }
    }

    /** Every mod id the game loaded, with what it provides, to the container. */
    private static Map<String, ModContainer> loaded() {
        Map<String, ModContainer> m = new HashMap<>();
        for (ModContainer c : FabricLoader.getInstance().getAllMods()) {
            m.put(c.getMetadata().getId(), c);
            for (String p : c.getMetadata().getProvides()) {
                m.putIfAbsent(p, c);
            }
        }
        return m;
    }

    /** The mods in the game, for the clash check; one being switched off on the Mods screen is left out. */
    public static List<ModClash.Mod> present() {
        List<ModClash.Mod> out = new ArrayList<>();
        for (ModContainer c : FabricLoader.getInstance().getAllMods()) {
            ModContainer root = c;
            while (root.getContainingMod().isPresent()) {
                root = root.getContainingMod().get();
            }
            if (root.getOrigin().getKind() == ModOrigin.Kind.PATH
                && root.getOrigin().getPaths().stream().anyMatch(f -> ModToggles.turningOff(f.getFileName().toString()))) {
                continue;
            }
            out.add(ModClash.of(c));
        }
        return out;
    }

    /** True if the mods folder changed (the game restarts). Never throws. */
    public static boolean run() {
        if (FabricLoader.getInstance().isDevelopmentEnvironment() && !Boolean.getBoolean("crystal.modSync")) {
            return false; // dev runs get their mods from Gradle
        }
        try {
            return sync();
        } catch (RuntimeException e) {
            LOGGER.error("Crystal: mod pack check failed, starting without it", e);
            return false;
        }
    }

    private static boolean sync() {
        List<PackMod> pack = pack();
        Path mods = modsDir();
        State state = loadState();
        Map<String, ModContainer> loaded = loaded();
        List<PackMod> get = new ArrayList<>();
        List<PackMod> fresh = new ArrayList<>();
        Map<String, Path> replacing = new HashMap<>();
        boolean stateChanged = false;
        boolean changed = false;

        List<String[]> swaps = new ArrayList<>();
        for (var it = state.pending.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            Pending p = e.getValue();
            Path next = mods.resolve(p.file() + NEXT);
            if (!Files.isRegularFile(next)) {
                // The helper swapped it in when the game closed
                if (Files.isRegularFile(mods.resolve(p.file())) && !Files.exists(mods.resolve(p.old()))) {
                    state.installed.put(e.getKey(), new Installed(p.file(), p.version()));
                }
                it.remove();
                stateChanged = true;
            } else if (!Files.exists(mods.resolve(p.old()))) {
                // The old file went (the helper, or the player): the update can go in now
                try {
                    Files.move(next, mods.resolve(p.file()), StandardCopyOption.REPLACE_EXISTING);
                    state.installed.put(e.getKey(), new Installed(p.file(), p.version()));
                    it.remove();
                    stateChanged = true;
                    changed = true;
                } catch (IOException ex) {
                    LOGGER.warn("Crystal: couldn't put the update of {} in place", e.getKey(), ex);
                }
            } else {
                swaps.add(new String[] {mods.resolve(p.old()).toString(), next.toString(), mods.resolve(p.file()).toString()});
            }
        }
        for (PackMod m : pack) {
            ModContainer own = loaded.get(m.id());
            if (state.off.contains(m.id()) && own != null && own.getOrigin().getKind() == ModOrigin.Kind.PATH
                && own.getOrigin().getPaths().stream().noneMatch(f -> ModToggles.turningOff(f.getFileName().toString()))) {
                // Off, but the player put it back by hand (renamed it to .jar again): on
                state.off.remove(m.id());
                stateChanged = true;
            }
            if (state.off.contains(m.id()) || state.pending.containsKey(m.id())) {
                continue;
            }
            Installed inst = state.installed.get(m.id());
            if (inst != null) {
                Path f = mods.resolve(inst.file());
                if (!Files.isRegularFile(f) && ModToggles.turningOn(inst.file() + ModToggles.DISABLED)) {
                    continue; // waits to go on after a mod it can't run with is renamed (D-63)
                } else if (!Files.isRegularFile(f)) {
                    // Deleted or renamed by the player: off, never downloaded again
                    state.off.add(m.id());
                    stateChanged = true;
                    LOGGER.info("Crystal: {} was removed from the mods folder, leaving it off", m.name());
                } else if (!inst.version().equals(m.version())) {
                    if (inst.file().equals(m.file()) && m.sha512().equalsIgnoreCase(sha512Quiet(f))) {
                        // Already the pinned file, only the record was old
                        state.installed.put(m.id(), new Installed(m.file(), m.version()));
                        stateChanged = true;
                    } else {
                        get.add(m);
                        replacing.put(m.id(), f);
                    }
                }
                continue;
            }
            if (loaded.containsKey(m.id())) {
                continue; // the player's own copy
            }
            if (Files.exists(mods.resolve(m.file()))) {
                continue; // a file of that name that Fabric didn't load: not ours to touch
            }
            fresh.add(m);
        }
        // Fabric refuses to start the game if a mod clashes with another or misses what it needs,
        // before CC runs: those aren't downloaded, and the Mods screen says why (D-63)
        Map<String, Blocked> blocked = new TreeMap<>();
        ModClash.refused(fresh, pack, present()).forEach((id, why) -> blocked.put(id, new Blocked(why.kind().name(), why.id(), why.name())));
        fresh.removeIf(m -> blocked.containsKey(m.id()));
        get.addAll(fresh);
        if (!blocked.equals(state.blocked)) {
            blocked.forEach((id, b) -> LOGGER.info("Crystal: not adding {}: {} {}", id, b.kind(), b.name()));
            state.blocked = blocked;
            stateChanged = true;
        }
        // CC's files for mods no longer in the pack go
        List<Path> remove = new ArrayList<>();
        for (var it = state.installed.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (pack.stream().noneMatch(m -> m.id().equals(e.getKey()))) {
                remove.add(mods.resolve(e.getValue().file()));
                it.remove();
                stateChanged = true;
            }
        }

        for (Path f : remove) {
            changed |= deleteOrKeep(f);
        }
        if (!get.isEmpty()) {
            changed |= download(get, replacing, mods, state);
            stateChanged = true;
            state.pending.forEach((id, p) -> {
                String[] swap = {mods.resolve(p.old()).toString(), mods.resolve(p.file() + NEXT).toString(), mods.resolve(p.file()).toString()};
                if (swaps.stream().noneMatch(x -> x[1].equals(swap[1]))) {
                    swaps.add(swap);
                }
            });
        }
        if (!swaps.isEmpty()) {
            FileSwap.atExit(swaps);
        }
        if (stateChanged) {
            saveState(state);
        }
        return changed;
    }

    private static boolean deleteOrKeep(Path f) {
        try {
            return Files.deleteIfExists(f);
        } catch (IOException e) {
            LOGGER.warn("Crystal: couldn't remove {} (in use?)", f.getFileName(), e);
            return false;
        }
    }

    private static boolean download(List<PackMod> get, Map<String, Path> replacing, Path mods, State state) {
        long total = get.stream().mapToLong(PackMod::size).sum();
        SetupWindow window = SetupWindow.open();
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();
        long deadline = System.nanoTime() + BUDGET.toNanos();
        long doneBytes = 0;
        boolean changed = false;
        try {
            Files.createDirectories(mods);
            for (int i = 0; i < get.size(); i++) {
                PackMod m = get.get(i);
                window.show(m.name(), i + 1, get.size(), total == 0 ? 0 : (double) doneBytes / total);
                if (System.nanoTime() > deadline) {
                    LOGGER.warn("Crystal: setup took too long, {} next launch", m.name());
                    continue;
                }
                Path part = mods.resolve(m.file() + ".crystal-part");
                try {
                    fetch(http, m, part);
                    Path old = replacing.get(m.id());
                    if (old != null && !old.getFileName().toString().equals(m.file()) && !deleteOrKeep(old)) {
                        // Windows keeps the open old copy, and two copies would stop Fabric: the new one
                        // waits under a name Fabric ignores and swaps in when the game closes
                        Files.move(part, mods.resolve(m.file() + NEXT), StandardCopyOption.REPLACE_EXISTING);
                        state.pending.put(m.id(), new Pending(old.getFileName().toString(), m.file(), m.version()));
                        LOGGER.info("Crystal: the update of {} goes in when the game closes", m.name());
                        doneBytes += m.size();
                        continue;
                    }
                    Files.move(part, mods.resolve(m.file()), StandardCopyOption.REPLACE_EXISTING);
                    boolean fresh = old == null;
                    state.installed.put(m.id(), new Installed(m.file(), m.version()));
                    changed = true;
                    LOGGER.info("Crystal: added {} {} to the mods folder", m.name(), m.version());
                    if (fresh && m.id().equals("modmenu")) {
                        quietModMenu();
                    }
                } catch (IOException e) {
                    LOGGER.warn("Crystal: couldn't download {} ({}), next launch tries again", m.name(), e.toString());
                    try {
                        Files.deleteIfExists(part);
                    } catch (IOException ignored) {
                        // Left as .crystal-part: Fabric ignores it
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
                doneBytes += m.size();
            }
            window.show(null, get.size(), get.size(), 1.0);
        } catch (IOException e) {
            LOGGER.warn("Crystal: couldn't write to the mods folder", e);
        } finally {
            window.close();
        }
        return changed;
    }

    /** Downloads {@code m} to {@code part}, checked against its pinned sha512. */
    private static void fetch(HttpClient http, PackMod m, Path part) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(m.url()))
            .timeout(Duration.ofSeconds(60))
            .header("User-Agent", "DodosCrystalClient/" + version() + " (mod pack setup)")
            .build();
        HttpResponse<Path> res = http.send(req, HttpResponse.BodyHandlers.ofFile(part));
        if (res.statusCode() != 200) {
            throw new IOException("HTTP " + res.statusCode());
        }
        if (!sha512(part).equalsIgnoreCase(m.sha512())) {
            throw new IOException("the file doesn't match its pinned hash");
        }
    }

    /**
     * The Mods screen turning on a pack mod whose file is gone (D-62): downloaded now, not at the
     * next start, because Fabric refuses to start a mod that needs it before CC could download it.
     * Blocking: call off the render thread. True if the file is in mods/ (recorded, no longer off).
     * {@code later}: it replaces a mod that is still running, so it arrives as {@code .disabled} and
     * goes on after that mod's rename (D-63).
     */
    public static boolean downloadNow(String id, boolean later) {
        PackMod m = pack().stream().filter(p -> p.id().equals(id)).findFirst().orElse(null);
        if (m == null) {
            return false;
        }
        Path mods = modsDir();
        Path part = mods.resolve(m.file() + ".crystal-part");
        try {
            Files.createDirectories(mods);
            HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();
            fetch(http, m, part);
            Files.move(part, mods.resolve(later ? m.file() + ModToggles.DISABLED : m.file()), StandardCopyOption.REPLACE_EXISTING);
            if (later) {
                ModToggles.turnOn(m.file() + ModToggles.DISABLED, null, true);
            }
            synchronized (ModSync.class) {
                State s = loadState();
                s.installed.put(m.id(), new Installed(m.file(), m.version()));
                s.off.remove(m.id());
                saveState(s);
            }
            LOGGER.info("Crystal: added {} {} to the mods folder (Mods screen)", m.name(), m.version());
            return true;
        } catch (IOException e) {
            LOGGER.warn("Crystal: couldn't download {} ({})", m.name(), e.toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            Files.deleteIfExists(part);
        } catch (IOException ignored) {
            // Fabric ignores .crystal-part
        }
        return false;
    }

    /** Mod Menu added by CC: no buttons of its own, no update checks (only CC's Mods screen uses it). */
    private static void quietModMenu() {
        Path cfg = FabricLoader.getInstance().getConfigDir().resolve("modmenu.json");
        if (Files.exists(cfg)) {
            return;
        }
        JsonObject o = new JsonObject();
        o.addProperty("modify_title_screen", false);
        o.addProperty("modify_game_menu", false);
        o.addProperty("update_checker", false);
        o.addProperty("button_update_badge", false);
        try {
            Files.createDirectories(cfg.getParent());
            Files.writeString(cfg, GSON.toJson(o));
        } catch (IOException e) {
            LOGGER.warn("Crystal: couldn't write Mod Menu's config", e);
        }
    }

    private static String sha512Quiet(Path f) {
        try {
            return sha512(f);
        } catch (IOException e) {
            return "";
        }
    }

    private static String sha512(Path f) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-512");
            try (InputStream in = Files.newInputStream(f)) {
                byte[] buf = new byte[1 << 16];
                for (int n; (n = in.read(buf)) > 0; ) {
                    md.update(buf, 0, n);
                }
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    private static String version() {
        return FabricLoader.getInstance().getModContainer("crystal").map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("dev");
    }
}
