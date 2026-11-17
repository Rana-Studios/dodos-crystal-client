package dev.ranastudios.crystal.dev;

import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.mp.ServerStore;
import dev.ranastudios.crystal.mp.Servers;
import dev.ranastudios.crystal.ui.ReconnectScreen;
import dev.ranastudios.crystal.ui.ServersScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Dev-only (-Dcrystal.mpTest=true -Dcrystal.mpServer=host:port): M6 in the
 * real game against a Paper server with CrystalCore (tools/mp_server_test.py
 * runs it). Vanilla's list is copied once and never written; crystal mode off
 * leaves vanilla's screen; folders, pings (a server that answers and one
 * that can't), joining, the Crystal Ready badge, then the server is killed
 * (a lost connection: the countdown, growing delays, rejoined once it is
 * back) and finally kicked (on purpose: no countdown). "Crystal mp check"
 * lines in the log; servers.json and servers.dat are restored at the end.
 */
public final class MpAutopilot {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean enabled = Boolean.getBoolean("crystal.mpTest");
    private static final String address = System.getProperty("crystal.mpServer", "localhost:25599");
    private static int step;
    private static long stepStart;
    private static int asked;
    private static final List<String> results = new ArrayList<>();
    private static Path vanillaBackup, crystalBackup;
    private static byte[] vanillaBefore;
    private static String liveId, deadId;
    private static int lastAttempt;
    private static boolean editShown;

    private MpAutopilot() {}

    private static void check(String what, boolean ok) {
        String line = "Crystal mp check: " + (ok ? "PASS " : "FAIL ") + what;
        results.add(line);
        LOGGER.info(line);
    }

    private static void next(long now) {
        step++;
        stepStart = now;
    }

    /** Asks tools/mp_server_test.py to do something to the server. */
    private static void ask(String what) {
        LOGGER.info("CRYSTAL-MP: {} {}", what, ++asked);
    }

    private static void shot(String name) {
        Minecraft mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, "crystal_m6_" + name + ".png", mc.getMainRenderTarget(), 1, msg -> {});
    }

    private static Path vanillaFile() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("servers.dat");
    }

    private static Path crystalFile() {
        return CrystalMode.dir().resolve("servers.json");
    }

    public static void onFrame() {
        if (!enabled) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        double t = (now - stepStart) / 1e9;
        Screen screen = mc.screen;
        switch (step) {
            case 0 -> {
                if (screen instanceof TitleScreen && mc.getOverlay() == null) {
                    prepare(mc);
                    // Crystal mode off: vanilla's list, untouched
                    if (CrystalMode.on()) {
                        CrystalMode.toggle();
                    }
                    mc.setScreen(new JoinMultiplayerScreen(new TitleScreen()));
                    check("crystal mode off: vanilla's server list opens", mc.screen instanceof JoinMultiplayerScreen);
                    mc.setScreen(new TitleScreen());
                    CrystalMode.toggle();
                    mc.setScreen(new JoinMultiplayerScreen(new TitleScreen()));
                    check("crystal mode on: CC's server list opens instead", mc.screen instanceof ServersScreen);
                    next(now);
                }
            }
            case 1 -> {
                if (t > 1.0) {
                    ServerStore s = Servers.store();
                    check("vanilla's two servers were copied in (" + s.state().servers.size() + ")",
                        s.byIp(address).isPresent() && s.byIp("crystal-test.invalid").isPresent() && s.state().imported);
                    try {
                        check("vanilla's servers.dat was not written", java.util.Arrays.equals(vanillaBefore, Files.readAllBytes(vanillaFile())));
                    } catch (IOException e) {
                        check("vanilla's servers.dat was not written", false);
                    }
                    ServerStore.Entry live = s.byIp(address).orElseThrow();
                    ServerStore.Entry dead = s.byIp("crystal-test.invalid").orElseThrow();
                    liveId = live.id;
                    deadId = dead.id;
                    ServerStore.Folder cpvp = s.addFolder("CPvP");
                    ServerStore.Folder eu = s.addFolder("EU");
                    s.move(live, eu.id);
                    live.tags = ServerStore.cleanTags(List.of("crystal", "test"));
                    live.colour = ServerStore.COLOURS.getFirst();
                    live.pinned = true;
                    dead.tags = List.of("offline");
                    s.save();
                    mc.setScreen(new ServersScreen(new TitleScreen()));
                    next(now);
                }
            }
            case 2 -> {
                ServerStore s = Servers.store();
                ServerStore.Entry live = s.entry(liveId).orElseThrow();
                ServerStore.Entry dead = s.entry(deadId).orElseThrow();
                long pl = Servers.ping(live);
                boolean deadFailed = Servers.live(dead).stats.size() > 0 && Servers.live(dead).stats.last() < 0;
                if ((pl >= 0 && deadFailed) || t > 15) {
                    check("the test server answers its ping (" + pl + " ms)", pl >= 0);
                    check("a server that can't be reached shows no answer", deadFailed);
                    shot("list");
                    ((ServersScreen) mc.screen).showGraphForTest(liveId);
                    step = 20;
                    stepStart = now;
                }
            }
            case 20 -> {
                if (t > 0.8) {
                    shot("graph");
                    mc.setScreen(new ServersScreen(new TitleScreen()));
                    ServerStore.Folder cpvp = Servers.store().folders().getFirst();
                    ((ServersScreen) mc.screen).openFolderCardForTest(cpvp.id);
                    step = 21;
                    stepStart = now;
                }
            }
            case 21 -> {
                if (t > 0.8) {
                    shot("folder_card");
                    ServerStore.Folder cpvp = Servers.store().folders().getFirst();
                    Servers.store().rename(cpvp, "Practice");
                    check("a folder can be renamed (" + cpvp.name + ")", "Practice".equals(cpvp.name));
                    mc.setScreen(new ServersScreen(new TitleScreen()));
                    ((ServersScreen) mc.screen).openCardForTest(liveId);
                    step = 3;
                    stepStart = now;
                }
            }
            case 3 -> {
                if (t > 0.8 && !editShown) {
                    shot("card");
                    editShown = true;
                    ServersScreen list = new ServersScreen(new TitleScreen());
                    mc.setScreen(list);
                    dev.ranastudios.crystal.ui.ServerEditScreen edit = new dev.ranastudios.crystal.ui.ServerEditScreen(list, Servers.store().entry(liveId).orElseThrow());
                    mc.setScreen(edit);
                    edit.addTag("  NA ");
                    edit.addTag("na");
                    edit.addTag("crystal");
                    check("tags are added as chips, cleaned, with no duplicates (" + edit.tagsForTest() + ")",
                        edit.tagsForTest().equals(List.of("crystal", "test", "na")));
                }
                if (t > 1.8) {
                    shot("edit");
                    mc.setScreen(new ServersScreen(new TitleScreen()));
                    // Step on first: connecting draws frames itself, and this step must not run again inside them
                    next(now);
                    ((ServersScreen) mc.screen).join(Servers.store().entry(liveId).orElseThrow());
                }
            }
            case 4 -> {
                if (mc.player != null && mc.level != null && mc.screen == null && t > 3) {
                    ServerStore.Entry live = Servers.store().entry(liveId).orElseThrow();
                    check("joined from CC's list; last joined is set", liveId.equals(Servers.session()) && live.lastJoined > 0);
                    check("CrystalCore answered: the Crystal Ready badge", live.crystalReady);
                    ask("KILL");
                    next(now);
                } else if (t > 60) {
                    check("joined from CC's list", false);
                    finish(mc);
                }
            }
            // ---- the server dies: a lost connection counts down
            case 5 -> {
                if (screen instanceof ReconnectScreen r) {
                    check("a lost connection shows the countdown (" + r.secondsLeft() + " s)", r.secondsLeft() >= 4 && r.secondsLeft() <= 5);
                    shot("reconnect");
                    lastAttempt = dev.ranastudios.crystal.mp.Reconnect.attempts();
                    next(now);
                } else if (t > 20) {
                    check("a lost connection shows the countdown (got " + (screen == null ? "no screen" : screen.getClass().getSimpleName()) + ")", false);
                    finish(mc);
                }
            }
            case 6 -> {
                // The server is still down: the first try fails and the next countdown is longer
                if (screen instanceof ReconnectScreen r && dev.ranastudios.crystal.mp.Reconnect.attempts() == 1) {
                    check("the next try waits longer (" + r.secondsLeft() + " s)", r.secondsLeft() >= 8 && r.secondsLeft() <= 10);
                    ask("START");
                    next(now);
                } else if (t > 40) {
                    check("a failed try counts down again", false);
                    finish(mc);
                }
            }
            case 7 -> {
                if (mc.player != null && mc.level != null && mc.screen == null) {
                    check(String.format("rejoined by itself once the server was back (%.0f s)", t), true);
                    check("the tries start over after a join", dev.ranastudios.crystal.mp.Reconnect.attempts() == 0);
                    next(now);
                } else if (t > 150) {
                    check("rejoined by itself once the server was back", false);
                    finish(mc);
                }
            }
            // ---- kicked on purpose: no countdown
            case 8 -> {
                if (t > 3) {
                    ask("KICK");
                    next(now);
                }
            }
            case 9 -> {
                if (screen instanceof DisconnectedScreen && t > 0.5) {
                    next(now);
                } else if (screen instanceof ReconnectScreen) {
                    check("a kick never counts down", false);
                    finish(mc);
                } else if (t > 20) {
                    check("kicked: vanilla's Disconnected screen (got " + (screen == null ? "no screen" : screen.getClass().getSimpleName()) + ")", false);
                    finish(mc);
                }
            }
            case 10 -> {
                if (t > 7) {
                    check("a kick shows Disconnected and never counts down", mc.screen instanceof DisconnectedScreen);
                    shot("kicked");
                    ServerStore.Entry live = Servers.store().entry(liveId).orElseThrow();
                    check("playtime was counted (" + live.playtimeMs / 1000 + " s)", live.playtimeMs > 1000);
                    ServerStore.Folder eu = Servers.store().folder(live.folder).orElseThrow();
                    Servers.store().removeFolder(eu);
                    check("deleting its folder moves the server to the top, not away", live.folder == null
                        && Servers.store().entry(liveId).isPresent());
                    finish(mc);
                }
            }
            default -> {}
        }
    }

    /** Backs up both lists, writes a vanilla list with two servers and empties CC's. */
    private static void prepare(Minecraft mc) {
        try {
            vanillaBackup = Files.exists(vanillaFile()) ? Files.createTempFile("crystal-servers", ".dat") : null;
            if (vanillaBackup != null) {
                Files.copy(vanillaFile(), vanillaBackup, StandardCopyOption.REPLACE_EXISTING);
            }
            crystalBackup = Files.exists(crystalFile()) ? Files.createTempFile("crystal-servers", ".json") : null;
            if (crystalBackup != null) {
                Files.copy(crystalFile(), crystalBackup, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.deleteIfExists(crystalFile());
            ServerList vanilla = new ServerList(mc);
            vanilla.add(new ServerData("Test server", address, ServerData.Type.OTHER), false);
            vanilla.add(new ServerData("Offline", "crystal-test.invalid", ServerData.Type.OTHER), false);
            vanilla.save();
            vanillaBefore = Files.readAllBytes(vanillaFile());
            Servers.resetForTest();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void finish(Minecraft mc) {
        enabled = false;
        long passed = results.stream().filter(l -> l.contains("PASS")).count();
        LOGGER.info("Crystal mp check: {} of {} passed", passed, results.size());
        results.forEach(LOGGER::info);
        try {
            if (vanillaBackup != null) {
                Files.copy(vanillaBackup, vanillaFile(), StandardCopyOption.REPLACE_EXISTING);
                Files.deleteIfExists(vanillaBackup);
            } else {
                Files.deleteIfExists(vanillaFile());
            }
            if (crystalBackup != null) {
                Files.copy(crystalBackup, crystalFile(), StandardCopyOption.REPLACE_EXISTING);
                Files.deleteIfExists(crystalBackup);
            } else {
                Files.deleteIfExists(crystalFile());
            }
        } catch (IOException e) {
            LOGGER.warn("Crystal: could not restore the server lists", e);
        }
        mc.stop();
    }
}
