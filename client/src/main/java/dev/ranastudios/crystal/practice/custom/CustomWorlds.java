package dev.ranastudios.crystal.practice.custom;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.practice.WorldStore;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.ZipFile;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Custom worlds (M8 stage 1, D-59): a practice world that is a real Paper server on this computer,
 * Minecraft CPVP only. One server runs at a time. It boots when the world is selected in the list
 * (pre-warm) or when Play is pressed, the game joins it as soon as it's ready, and it is saved and
 * stopped when the player leaves, the list closes or the game exits. CrystalCore is always in its
 * plugins, SimpleWarps when the world has it on, plus whatever the player picked from the shared
 * library. Online mode whenever the player has a real account, so nobody can join under their name.
 */
public final class CustomWorlds {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String PRESET = "custom";
    public static final String DELVE_SERVER = "delvepvp.mc.ranastudios.dev";
    public static final String CORE_JAR = "crystal-core.jar";
    public static final String WARPS_JAR = "SimpleWarps.jar";

    private static @Nullable CustomServer server;
    private static @Nullable String serverWorld;
    /** The world whose server the game is connected to; null = not in a Custom world. */
    private static @Nullable String joined;
    private static volatile String status = "crystal.custom.status.starting";
    /** Play was pressed: the list closing must not stop the server it's about to join. */
    private static boolean startingPlay;
    /** Start and stop threads still working on a world's folder. */
    private record Busy(Path dir, Thread thread) {}
    private static final List<Busy> busy = new CopyOnWriteArrayList<>();
    /** Worlds being deleted, copied or exported: they don't start meanwhile. */
    private static final Set<String> held = ConcurrentHashMap.newKeySet();

    private CustomWorlds() {}

    public static void init() {
        // A server left running by a crash is cleaned up on the next launch
        try {
            for (WorldStore.Entry e : PracticeWorlds.store().list()) {
                if (PRESET.equals(e.meta().preset)) {
                    CustomServer.cleanUpAfterCrash(e.dir());
                }
            }
        } catch (RuntimeException ex) {
            LOGGER.warn("Crystal custom: couldn't check for servers left by a crash", ex);
        }
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> mc.execute(() -> {
            String w = joined;
            if (w != null) {
                joined = null;
                stopAsync();
                PracticeWorlds.returnToList(w);
            }
        }));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            CustomServer s = server;
            if (s != null) {
                s.stop();
            }
        }, "Crystal custom server shutdown"));
    }

    public static boolean isCustom(WorldStore.Entry e) {
        return PRESET.equals(e.meta().preset);
    }

    public static @Nullable CustomServer server() {
        return server;
    }

    public static String status() {
        return status;
    }

    // ------------------------------------------------------------------ EULA

    private static Path eulaFile() {
        return PaperRuntime.dir().resolve("eula-accepted.txt");
    }

    public static boolean eulaAccepted() {
        return Files.isRegularFile(eulaFile());
    }

    public static void acceptEula() {
        try {
            Files.createDirectories(PaperRuntime.dir());
            Files.writeString(eulaFile(), "Minecraft EULA (https://aka.ms/MinecraftEULA) accepted in Dodo's Crystal Client on " + LocalDate.now() + "\n");
        } catch (IOException e) {
            LOGGER.warn("Crystal custom: couldn't record the EULA", e);
        }
    }

    /** The one-time EULA dialog, then {@code then}. */
    public static void withEula(Screen back, Runnable then) {
        if (eulaAccepted()) {
            then.run();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new ConfirmScreen(yes -> {
            if (yes) {
                acceptEula();
                then.run();
            } else {
                mc.setScreen(back);
            }
        }, Component.translatable("crystal.custom.eula.title"), Component.translatable("crystal.custom.eula.text"),
            Component.translatable("crystal.custom.eula.accept"), Component.translatable("gui.cancel")));
    }

    // ------------------------------------------------------------------ the shared plugin library

    public static Path library() {
        Path p = CrystalMode.dir().resolve("plugins");
        try {
            Files.createDirectories(p);
        } catch (IOException ignored) {
            // Shown as empty
        }
        return p;
    }

    public static List<String> jars(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> s = Files.list(dir)) {
            return s.map(p -> p.getFileName().toString()).filter(n -> n.toLowerCase().endsWith(".jar")).sorted().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    // ------------------------------------------------------------------ playing

    /** Selected in the list: boot it in the background (Crystal Options' pre-warm), stopping any other. */
    public static void selected(WorldStore.@Nullable Entry e) {
        if (e == null || !isCustom(e)) {
            stopIdle();
            return;
        }
        if (CrystalConfig.get(Settings.PREWARM) && eulaAccepted()) {
            ensureStarted(e);
        }
    }

    /** The list closed without playing: an idle (pre-warmed) server goes. */
    public static void stopIdle() {
        if (joined == null && !startingPlay && server != null) {
            stopAsync();
        }
    }

    /** Play: the EULA once, then boot (if it isn't already) and join when it's ready. */
    public static void play(WorldStore.Entry e, Supplier<Screen> back) {
        Minecraft mc = Minecraft.getInstance();
        startingPlay = true;
        withEula(back.get(), () -> {
            ensureStarted(e);
            mc.setScreen(new dev.ranastudios.crystal.ui.CustomStartScreen(e, back));
        });
    }

    /** Joins the running server (the start screen calls this when it's ready). */
    public static void join(WorldStore.Entry e, Screen parent) {
        CustomServer s = server;
        if (s == null) {
            return;
        }
        joined = e.id();
        startingPlay = false;
        PracticeWorlds.touch(e);
        String address = "127.0.0.1:" + s.port();
        ServerData data = new ServerData(e.meta().name, address, ServerData.Type.OTHER);
        ConnectScreen.startConnecting(parent, Minecraft.getInstance(), ServerAddress.parseString(address), data, false, null);
    }

    /** Under Delve CPVP, the Custom tile: straight to the live Delve server (D-59). */
    public static void joinDelve(Screen parent) {
        ServerData data = new ServerData("DelvePvP", DELVE_SERVER, ServerData.Type.OTHER);
        ConnectScreen.startConnecting(parent, Minecraft.getInstance(), ServerAddress.parseString(DELVE_SERVER), data, false, null);
    }

    public static synchronized void ensureStarted(WorldStore.Entry e) {
        CustomServer s = server;
        if (s != null && e.id().equals(serverWorld) && (s.state() == CustomServer.State.STARTING || s.state() == CustomServer.State.READY)) {
            return;
        }
        if (s != null) {
            server = null;
            background(s.dir(), "Crystal custom server stop", false, s::stop);
        }
        if (held.contains(e.id())) {
            serverWorld = null;
            status = "crystal.custom.status.failed";
            failure = "the world is being moved or copied";
            return;
        }
        serverWorld = e.id();
        status = "crystal.custom.status.starting";
        final String id = e.id();
        background(e.dir(), "Crystal custom server start", true, () -> {
            try {
                Path jar = PaperRuntime.ensure(k -> status = k);
                status = java.nio.file.Files.isDirectory(PaperRuntime.dir().resolve("paper-cache"))
                    ? "crystal.custom.status.starting" : "crystal.custom.status.first";
                int port = CustomServer.freePort();
                prepare(e, port);
                CustomServer started = CustomServer.start(e.dir(), jar, port, CrystalConfig.get(Settings.SERVER_RAM));
                synchronized (CustomWorlds.class) {
                    if (id.equals(serverWorld)) {
                        server = started;
                    } else {
                        started.stop(); // another world was picked meanwhile
                    }
                }
            } catch (Exception ex) {
                LOGGER.warn("Crystal custom: couldn't start {}", e.meta().name, ex);
                status = "crystal.custom.status.failed";
                failure = ex.getMessage();
            }
        });
    }

    /** A thread that works on {@code dir}'s server; {@link #withStopped} waits for it. */
    private static void background(Path dir, String name, boolean daemon, Runnable work) {
        Thread t = new Thread(() -> {
            try {
                work.run();
            } finally {
                busy.removeIf(b -> b.thread() == Thread.currentThread());
            }
        }, name);
        t.setDaemon(daemon);
        busy.add(new Busy(dir, t));
        t.start();
    }

    /** True if this world's server is running, starting or still stopping: its files are open. */
    public static boolean runningFor(WorldStore.Entry e) {
        return e.id().equals(serverWorld) || busy.stream().anyMatch(b -> b.dir().equals(e.dir()));
    }

    public interface FileWork {
        void run() throws Exception;
    }

    /**
     * Off the render thread: saves and stops this world's server (if it has one), waits for it,
     * then runs {@code work} (Delete, Duplicate, Export: Windows can't move open files). The world
     * can't start again until {@code work} is done.
     */
    public static void withStopped(WorldStore.Entry e, FileWork work) throws Exception {
        held.add(e.id());
        try {
            CustomServer s = null;
            synchronized (CustomWorlds.class) {
                if (e.id().equals(serverWorld)) {
                    s = server;
                    server = null;
                    serverWorld = null;
                    failure = null;
                    startingPlay = false;
                }
            }
            if (s != null) {
                s.stop();
            }
            // A start still running stops what it started (serverWorld moved on); a stop finishes
            for (Busy b : busy) {
                if (b.dir().equals(e.dir()) && b.thread() != Thread.currentThread()) {
                    b.thread().join(120_000);
                }
            }
            work.run();
        } finally {
            held.remove(e.id());
        }
    }

    private static volatile @Nullable String failure;

    public static @Nullable String failure() {
        CustomServer s = server;
        if (s != null && s.state() == CustomServer.State.FAILED) {
            return s.error();
        }
        return "crystal.custom.status.failed".equals(status) ? failure : null;
    }

    /** Dev self test only: the game "crashes": it forgets the server without stopping it. */
    public static synchronized void forgetForTest() {
        server = null;
        serverWorld = null;
    }

    public static synchronized void stopAsync() {
        startingPlay = false;
        CustomServer s = server;
        server = null;
        serverWorld = null;
        failure = null;
        if (s != null) {
            background(s.dir(), "Crystal custom server stop", false, s::stop);
        }
    }

    // ------------------------------------------------------------------ the world folder

    /** Online mode unless this is a dev run (no real account): nobody can join under the host's name (D-59). */
    public static boolean onlineMode() {
        return !FabricLoader.getInstance().isDevelopmentEnvironment();
    }

    /** server.properties, eula.txt, ops.json and plugins/ for a start on {@code port}. */
    static void prepare(WorldStore.Entry e, int port) throws IOException {
        Path dir = e.dir();
        Files.createDirectories(dir.resolve("plugins"));
        Properties p = new Properties();
        Path props = dir.resolve("server.properties");
        if (Files.isRegularFile(props)) {
            try (Reader r = Files.newBufferedReader(props, StandardCharsets.UTF_8)) {
                p.load(r);
            }
        }
        // The player may change anything else; these are CC's
        p.setProperty("server-ip", "127.0.0.1");
        p.setProperty("server-port", Integer.toString(port));
        p.setProperty("online-mode", Boolean.toString(onlineMode()));
        p.setProperty("enforce-secure-profile", Boolean.toString(onlineMode()));
        p.setProperty("level-name", "world");
        p.putIfAbsent("motd", e.meta().name);
        p.putIfAbsent("level-type", "minecraft\\:flat");
        p.putIfAbsent("generate-structures", "false");
        p.putIfAbsent("spawn-protection", "0");
        p.putIfAbsent("view-distance", "8");
        p.putIfAbsent("simulation-distance", "6");
        p.putIfAbsent("max-players", "8");
        p.putIfAbsent("difficulty", "normal");
        p.putIfAbsent("gamemode", "survival");
        p.putIfAbsent("spawn-monsters", "false");
        try (Writer w = Files.newBufferedWriter(props, StandardCharsets.UTF_8)) {
            p.store(w, "Dodo's Crystal Client Custom world");
        }
        Files.writeString(dir.resolve("eula.txt"), "# Accepted in Dodo's Crystal Client (https://aka.ms/MinecraftEULA)\neula=true\n");
        // The host is an operator
        var user = Minecraft.getInstance().getUser();
        UUID uuid = onlineMode() ? user.getProfileId() : UUIDUtil.createOfflinePlayerUUID(user.getName());
        JsonArray ops = new JsonArray();
        JsonObject op = new JsonObject();
        op.addProperty("uuid", uuid.toString());
        op.addProperty("name", user.getName());
        op.addProperty("level", 4);
        op.addProperty("bypassesPlayerLimit", true);
        ops.add(op);
        Files.writeString(dir.resolve("ops.json"), ops.toString());
        // CrystalCore always, the current one; SimpleWarps as the world has it
        copyResource("/crystal/server/" + CORE_JAR, dir.resolve("plugins").resolve(CORE_JAR));
        boolean warps = !e.meta().settings.has("simplewarps") || e.meta().settings.get("simplewarps").getAsBoolean();
        Path warpsJar = dir.resolve("plugins").resolve(WARPS_JAR);
        if (warps) {
            copyResource("/crystal/server/" + WARPS_JAR, warpsJar);
        } else {
            Files.deleteIfExists(warpsJar);
        }
    }

    private static void copyResource(String resource, Path to) throws IOException {
        try (InputStream in = CustomWorlds.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("missing " + resource + " in Dodo's Crystal Client's jar");
            }
            Files.copy(in, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** A plugin's name, version and description, from the {@code plugin.yml} in its jar. */
    public record PluginInfo(String name, String version, String description) {}

    private record Cached(long modified, long size, PluginInfo info) {}
    private static final Map<Path, Cached> infoCache = new ConcurrentHashMap<>();

    /** Read once per jar (again only if the file changes); the file name if it has no plugin.yml. */
    public static PluginInfo pluginInfo(Path jar) {
        long modified;
        long size;
        try {
            modified = Files.getLastModifiedTime(jar).toMillis();
            size = Files.size(jar);
        } catch (IOException ex) {
            return fallback(jar);
        }
        Cached c = infoCache.get(jar);
        if (c != null && c.modified() == modified && c.size() == size) {
            return c.info();
        }
        PluginInfo info = readPluginYml(jar);
        infoCache.put(jar, new Cached(modified, size, info));
        return info;
    }

    private static PluginInfo fallback(Path jar) {
        String file = jar.getFileName().toString();
        return new PluginInfo(file.equals(CORE_JAR) ? "CrystalCore" : file.replaceAll("(?i)\\.jar$", ""), "", "");
    }

    private static PluginInfo readPluginYml(Path jar) {
        PluginInfo fb = fallback(jar);
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            var ze = zip.getEntry("paper-plugin.yml");
            if (ze == null) {
                ze = zip.getEntry("plugin.yml");
            }
            if (ze == null) {
                return fb;
            }
            String name = fb.name();
            String version = "";
            String description = "";
            try (var r = new java.io.BufferedReader(new java.io.InputStreamReader(zip.getInputStream(ze), StandardCharsets.UTF_8))) {
                for (String line; (line = r.readLine()) != null; ) {
                    // Only the top-level keys; a block (| or >) or a ${placeholder} is skipped
                    int colon = line.indexOf(':');
                    if (colon <= 0 || Character.isWhitespace(line.charAt(0))) {
                        continue;
                    }
                    String key = line.substring(0, colon).trim();
                    String value = unquote(line.substring(colon + 1).trim());
                    if (value.isEmpty() || value.startsWith("|") || value.startsWith(">") || value.contains("${")) {
                        continue;
                    }
                    switch (key) {
                        case "name" -> name = value;
                        case "version" -> version = value;
                        case "description" -> description = value;
                        default -> {}
                    }
                }
            }
            return new PluginInfo(name, version, description);
        } catch (IOException | RuntimeException ex) {
            return fb;
        }
    }

    private static String unquote(String v) {
        if (v.length() >= 2 && (v.charAt(0) == '\'' || v.charAt(0) == '"') && v.charAt(v.length() - 1) == v.charAt(0)) {
            return v.substring(1, v.length() - 1);
        }
        return v;
    }

    /** The plugins this world loads, as the Plugins screen shows them. */
    public static List<String> worldPlugins(WorldStore.Entry e) {
        return new ArrayList<>(jars(e.dir().resolve("plugins")));
    }
}
