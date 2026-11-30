package dev.ranastudios.crystal.dev;

import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.bridge.BridgeClient;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.drills.Drills;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.practice.WorldMeta;
import dev.ranastudios.crystal.practice.WorldStore;
import dev.ranastudios.crystal.practice.WorldZip;
import dev.ranastudios.crystal.practice.custom.CustomServer;
import dev.ranastudios.crystal.practice.custom.CustomWorlds;
import dev.ranastudios.crystal.practice.custom.PaperRuntime;
import dev.ranastudios.crystal.ui.CustomStartScreen;
import dev.ranastudios.crystal.ui.PracticeScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.locale.Language;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Dev-only (-Dcrystal.customTest=true): M8 stage 1, Custom worlds against a real Paper server
 * (D-59). The EULA dialog shows before the first Custom world (accepted here for the test, as Edo
 * accepted it for local test servers in D-29); Paper is downloaded and hash-checked; the world
 * boots, the game joins it by itself, CrystalCore answers the Bridge and SimpleWarps is enabled;
 * offline in a dev run; leaving saves and stops the server and returns to the Practice list;
 * selecting a Custom world pre-warms it and closing the list stops it; a server left behind by a
 * "crash" is cleaned up; Custom is Minecraft CPVP only and Delve CPVP shows the delvepvp tile.
 * "Crystal custom check" lines in the log.
 */
public final class CustomAutopilot {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean enabled = Boolean.getBoolean("crystal.customTest");
    private static int step;
    private static long stepStart;
    private static final List<String> results = new ArrayList<>();
    private static WorldStore.Entry entry;
    private static long pid = -1;
    private static boolean startShown;
    private static volatile String dupResult;
    private static volatile WorldStore.Entry dup;

    private CustomAutopilot() {}

    private static void check(String what, boolean ok) {
        String line = "Crystal custom check: " + (ok ? "PASS " : "FAIL ") + what;
        results.add(line);
        LOGGER.info(line);
    }

    private static void next(long now) {
        step++;
        stepStart = now;
    }

    public static void onFrame() {
        if (!enabled) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        double t = (now - stepStart) / 1e9;
        switch (step) {
            case 0 -> {
                if (mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
                    if (!CrystalMode.on()) {
                        CrystalMode.toggle();
                    }
                    try {
                        Files.deleteIfExists(PaperRuntime.dir().resolve("eula-accepted.txt"));
                    } catch (Exception ignored) {
                        // Checked below
                    }
                    WorldStore store = PracticeWorlds.store();
                    for (WorldStore.Entry e : store.list()) {
                        if (e.meta().name.startsWith("Autopilot custom")) {
                            WorldZip.deleteTree(e.dir());
                        }
                    }
                    WorldMeta m = new WorldMeta();
                    m.name = "Autopilot custom";
                    m.ruleset = WorldMeta.VANILLA;
                    m.preset = "custom";
                    entry = store.create(m, System.currentTimeMillis());
                    var custom = Drills.get("custom").orElseThrow();
                    check("Custom is Minecraft CPVP only (" + custom.allows(WorldMeta.VANILLA) + ", Delve " + custom.allows(WorldMeta.DELVE) + ")",
                        custom.built() && custom.allows(WorldMeta.VANILLA) && !custom.allows(WorldMeta.DELVE));
                    check("under Delve CPVP the Custom tile reads \"" + Language.getInstance().getOrDefault("crystal.edit.delvepvp") + "\"",
                        Language.getInstance().getOrDefault("crystal.edit.delvepvp").contains("delvepvp.mc.ranastudios.dev"));
                    check("pre-warm and server RAM are no longer greyed in Crystal Options (" + Settings.PREWARM.later() + ", " + Settings.SERVER_RAM.later() + ")",
                        Settings.PREWARM.later() == null && Settings.SERVER_RAM.later() == null);
                    PracticeWorlds.play(entry, TitleScreen::new);
                    next(now);
                }
            }
            case 1 -> {
                if (t > 1.0) {
                    check("the EULA dialog shows before the first Custom world (" + (mc.screen == null ? "none" : mc.screen.getClass().getSimpleName()) + ")",
                        mc.screen instanceof ConfirmScreen && !CustomWorlds.eulaAccepted());
                    // Accepted for this local test server (D-29)
                    CustomWorlds.acceptEula();
                    PracticeWorlds.play(entry, TitleScreen::new);
                    next(now);
                }
            }
            case 2 -> {
                if (t > 0.5 && !startShown) {
                    startShown = true;
                    check("after accepting, the start screen shows (" + (mc.screen == null ? "none" : mc.screen.getClass().getSimpleName()) + ")",
                        mc.screen instanceof CustomStartScreen);
                }
                if (mc.level != null && mc.player != null && mc.getCurrentServer() != null && t > 3.0) {
                    check("the game joined the Custom world by itself (" + String.format(java.util.Locale.ROOT, "%.1f", t) + " s, Paper " + PaperRuntime.present() + ")",
                        true);
                    next(now);
                } else if (t > 240 && !("crystal.custom.status.downloading".equals(CustomWorlds.status()) && t < 1200)) {
                    // 4 minutes from Paper on disk; the one-time Paper download (about 55 MB) gets up to 20 in all,
                    // so a slow connection doesn't read as a broken start
                    check("joined within 4 minutes, 20 while Paper downloads (" + CustomWorlds.status() + ", " + CustomWorlds.failure() + ")", false);
                    step = 99;
                }
            }
            case 3 -> {
                if (t > 6.0) {
                    CustomServer s = CustomWorlds.server();
                    List<String> log = s == null ? List.of() : s.log();
                    check("CrystalCore answered the Bridge (" + BridgeClient.features() + ")", !BridgeClient.features().isEmpty());
                    check("CrystalCore is enabled on the server", log.stream().anyMatch(l -> l.contains("Enabling CrystalCore")));
                    check("SimpleWarps is enabled on the server", log.stream().anyMatch(l -> l.contains("Enabling SimpleWarps")));
                    Properties p = new Properties();
                    try (var r = Files.newBufferedReader(entry.dir().resolve("server.properties"))) {
                        p.load(r);
                    } catch (Exception ignored) {
                        // Checked below
                    }
                    check("offline in a dev run, bound to this computer only (online-mode " + p.getProperty("online-mode") + ", ip " + p.getProperty("server-ip") + ")",
                        "false".equals(p.getProperty("online-mode")) && "127.0.0.1".equals(p.getProperty("server-ip")));
                    check("the host is an operator (ops.json names CrystalTest)", read(entry.dir().resolve("ops.json")).contains("CrystalTest"));
                    check("the world folder has the plugins and the pid file (" + CustomWorlds.worldPlugins(entry) + ")",
                        CustomWorlds.worldPlugins(entry).contains(CustomWorlds.CORE_JAR) && CustomWorlds.worldPlugins(entry).contains(CustomWorlds.WARPS_JAR)
                            && Files.exists(entry.dir().resolve("server.pid")));
                    Screenshot.grab(mc.gameDirectory, "crystal_custom_joined.png", mc.getMainRenderTarget(), 1, msg -> {});
                    pid = s == null || s.process() == null ? -1 : s.process().pid();
                    // Step first: leaving draws frames, and this would run again inside them
                    next(now);
                    mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
                }
            }
            case 4 -> {
                boolean gone = pid > 0 && ProcessHandle.of(pid).map(h -> !h.isAlive()).orElse(true)
                    && !Files.exists(entry.dir().resolve("server.pid"));
                if (gone || t > 20) {
                    check("leaving saves and stops the server (" + String.format(java.util.Locale.ROOT, "%.1f", t) + " s, gone " + gone + ")", gone && t < 15);
                    check("the pid file is removed", !Files.exists(entry.dir().resolve("server.pid")));
                    check("the world was saved (" + Files.isDirectory(entry.dir().resolve("world/region")) + ")", Files.isDirectory(entry.dir().resolve("world")));
                    next(now);
                }
            }
            case 5 -> {
                if (t > 2.0) {
                    check("back to the Practice list after leaving (" + (mc.screen == null ? "none" : mc.screen.getClass().getSimpleName()) + ")",
                        mc.screen instanceof PracticeScreen);
                    // Pre-warm: selecting it boots it in the background
                    CustomWorlds.selected(entry);
                    next(now);
                }
            }
            case 6 -> {
                CustomServer s = CustomWorlds.server();
                if (s != null && s.state() == CustomServer.State.READY || t > 120) {
                    check("selecting a Custom world pre-warms its server (" + (s == null ? "none" : s.state()) + ", pre-warm " + CrystalConfig.get(Settings.PREWARM) + ")",
                        s != null && s.state() == CustomServer.State.READY);
                    // A "crash": the game forgets the server without stopping it; the next launch cleans it up
                    pid = s == null || s.process() == null ? -1 : s.process().pid();
                    CustomWorlds.forgetForTest();
                    boolean killed = CustomServer.cleanUpAfterCrash(entry.dir());
                    check("a server left behind by a crash is found and killed on the next launch (pid " + pid + ", killed " + killed + ")", killed);
                    next(now);
                }
            }
            case 7 -> {
                boolean gone = pid > 0 && ProcessHandle.of(pid).map(h -> !h.isAlive()).orElse(true);
                if (gone || t > 10) {
                    check("...and it's gone, its pid file too (" + gone + ")", gone && !Files.exists(entry.dir().resolve("server.pid")));
                    // A second start, with Paper already set up
                    CustomWorlds.ensureStarted(entry);
                    next(now);
                }
            }
            case 8 -> {
                CustomServer s = CustomWorlds.server();
                if (s != null && s.state() == CustomServer.State.READY || t > 90) {
                    check("a later start takes about 15 s, not a minute (" + String.format(java.util.Locale.ROOT, "%.1f", t) + " s)",
                        s != null && s.state() == CustomServer.State.READY && t < 30);
                    pid = s == null || s.process() == null ? -1 : s.process().pid();
                    // Duplicate while the server runs (the list's button): it stops first, Windows can't copy its open files
                    dupResult = null;
                    new Thread(() -> {
                        try {
                            CustomWorlds.withStopped(entry, () -> dup = PracticeWorlds.store().duplicate(entry, System.currentTimeMillis()));
                            dupResult = "ok";
                        } catch (Exception ex) {
                            dupResult = ex.toString();
                        }
                    }, "Crystal custom test duplicate").start();
                    next(now);
                }
            }
            case 9 -> {
                if (dupResult != null || t > 40) {
                    boolean gone = pid > 0 && ProcessHandle.of(pid).map(h -> !h.isAlive()).orElse(true);
                    check("Duplicate on a running Custom world stops its server first, then copies (" + dupResult + ", " + String.format(java.util.Locale.ROOT, "%.1f", t)
                        + " s, stopped " + gone + ")", "ok".equals(dupResult) && gone && CustomWorlds.server() == null && dup != null
                        && Files.isRegularFile(dup.dir().resolve("world").resolve("level.dat")));
                    if (dup != null) {
                        WorldZip.deleteTree(dup.dir());
                    }
                    // The Plugins screen, with a plugin in the library
                    try {
                        Files.copy(entry.dir().resolve("plugins").resolve(CustomWorlds.WARPS_JAR), CustomWorlds.library().resolve("TestPlugin.jar"),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    } catch (Exception ignored) {
                        // Checked below
                    }
                    mc.setScreen(new dev.ranastudios.crystal.ui.PluginsScreen(new TitleScreen(), entry));
                    next(now);
                }
            }
            case 10 -> {
                if (t > 0.5 && t < 1.0) {
                    // Hover the first library card: its arrow and bin show in the screenshot
                    var w = mc.getWindow();
                    int colW = Math.min(220, (w.getGuiScaledWidth() - 48) / 2);
                    dev.ranastudios.crystal.ui.PluginsScreen.testMouse = new int[] {w.getGuiScaledWidth() / 2 - 6 - 16, 42 + 20 + 14};
                }
                if (t > 1.5) {
                    var info = CustomWorlds.pluginInfo(CustomWorlds.library().resolve("TestPlugin.jar"));
                    var core = CustomWorlds.pluginInfo(entry.dir().resolve("plugins").resolve(CustomWorlds.CORE_JAR));
                    check("plugin cards read plugin.yml (" + info + ", " + core + ")", info.name().equals("SimpleWarps") && info.version().equals("1.0.0")
                        && !info.description().isEmpty() && core.name().equals("CrystalCore"));
                    Screenshot.grab(mc.gameDirectory, "crystal_custom_plugins.png", mc.getMainRenderTarget(), 1, msg -> {});
                    check("the Plugins screen shows the library and the world's plugins (" + CustomWorlds.jars(CustomWorlds.library()) + " / "
                        + CustomWorlds.worldPlugins(entry) + ")", mc.screen instanceof dev.ranastudios.crystal.ui.PluginsScreen
                        && CustomWorlds.jars(CustomWorlds.library()).contains("TestPlugin.jar"));
                    next(now);
                }
            }
            case 11 -> {
                dev.ranastudios.crystal.ui.PluginsScreen.testMouse = null;
                if (t > 1.0) {
                    try {
                        Files.deleteIfExists(CustomWorlds.library().resolve("TestPlugin.jar"));
                    } catch (Exception ignored) {
                        // Left in the dev library
                    }
                    step = 99;
                }
            }
            case 99 -> {
                results.forEach(LOGGER::info);
                LOGGER.info("Crystal custom check: {} of {} passed", results.stream().filter(r -> r.contains("PASS")).count(), results.size());
                enabled = false;
                mc.stop();
            }
            default -> {}
        }
    }

    private static String read(Path p) {
        try {
            return Files.readString(p);
        } catch (Exception e) {
            return "";
        }
    }
}
