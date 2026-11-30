package dev.ranastudios.crystal.dev;

import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.drills.DrillManager;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.practice.Trash;
import dev.ranastudios.crystal.practice.WorldMeta;
import dev.ranastudios.crystal.practice.WorldStore;
import dev.ranastudios.crystal.practice.WorldZip;
import dev.ranastudios.crystal.ui.DrillScreen;
import dev.ranastudios.crystal.ui.PracticeScreen;
import dev.ranastudios.crystal.ui.WorldEditScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Dev-only self test of practice worlds (-Dcrystal.practiceTest=true): creates
 * a Stand Still world, plays it to the end, restarts from the Drill menu,
 * leaves, reopens, then duplicates, exports, imports and recycles a copy.
 * Screenshots every screen; "Crystal practice check" lines say what passed.
 */
public final class PracticeAutopilot {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String NAME = "Autopilot Stand Still";

    private static boolean enabled = Boolean.getBoolean("crystal.practiceTest");
    private static int step;
    private static long stepStart;
    private static WorldStore.Entry world;
    private static final List<String> results = new ArrayList<>();

    private PracticeAutopilot() {}

    private static void check(String what, boolean ok) {
        String line = "Crystal practice check: " + (ok ? "PASS " : "FAIL ") + what;
        results.add(line);
        LOGGER.info(line);
    }

    private static void next(long now) {
        step++;
        stepStart = now;
    }

    private static void shot(String name) {
        Minecraft mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, "crystal_" + name + ".png", mc.getMainRenderTarget(), 1, msg -> {});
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
                    next(now);
                }
            }
            case 1 -> {
                if (t > 1.0) {
                    WorldStore store = PracticeWorlds.store();
                    // Old autopilot worlds would pile up: recycle them first
                    for (WorldStore.Entry e : store.list()) {
                        if (e.meta().name.startsWith("Autopilot")) {
                            WorldZip.deleteTree(e.dir());
                        }
                    }
                    WorldMeta m = new WorldMeta();
                    m.name = NAME;
                    m.preset = "stand_still";
                    m.settings.addProperty("duration", 3);
                    world = store.create(m, System.currentTimeMillis());
                    WorldMeta pinned = new WorldMeta();
                    pinned.name = "Autopilot pinned";
                    pinned.preset = "obi_cycle";
                    store.setPinned(store.create(pinned, System.currentTimeMillis()), true);
                    WorldMeta delve = new WorldMeta();
                    delve.name = "Autopilot Delve";
                    delve.ruleset = WorldMeta.DELVE;
                    delve.preset = "stand_still";
                    store.create(delve, System.currentTimeMillis());
                    mc.setScreen(new PracticeScreen(mc.screen, world.id()));
                    next(now);
                }
            }
            case 2 -> { if (t > 1.0) { shot("practice_list"); mc.setScreen(WorldEditScreen.create(mc.screen, WorldMeta.VANILLA)); next(now); } }
            case 3 -> {
                if (t > 1.0) {
                    shot("practice_create");
                    mc.setScreen(new PracticeScreen(new TitleScreen(), world.id()));
                    next(now);
                    PracticeWorlds.play(world, TitleScreen::new);
                }
            }
            case 4 -> {
                if (mc.player != null && mc.screen == null) {
                    var level = mc.getSingleplayerServer().overworld();
                    LOGGER.info("Crystal practice probe: generator {}, player at {}, block at y100 {}, block at y-61 {}",
                        level.getChunkSource().getGenerator().getClass().getSimpleName(), mc.player.blockPosition(),
                        level.getBlockState(new net.minecraft.core.BlockPos(5, 100, 5)), level.getBlockState(new net.minecraft.core.BlockPos(5, -61, 5)));
                    check("world opened and player joined", true);
                    next(now);
                }
            }
            case 5 -> { if (t > 4.2) { shot("drill_running"); next(now); } }
            case 6 -> {
                WorldStore.Entry p = PracticeWorlds.playing();
                if (p != null && p.meta().bestScore >= 0) {
                    check("drill finished with score " + p.meta().bestScore + " (standing still = 100)", p.meta().bestScore == 100);
                    next(now);
                } else if (t > 30) {
                    check("drill finished within 30 s", false);
                    next(now);
                }
            }
            case 7 -> {
                if (t > 2.5) {
                    // Since M3 the results card is up; the Esc menu only opens over the game
                    check("results screen opened", mc.screen instanceof dev.ranastudios.crystal.ui.ResultsScreen);
                    shot("drill_done");
                    mc.setScreen(null);
                    mc.pauseGame(false);
                    next(now);
                }
            }
            case 8 -> {
                if (t > 1.0) {
                    check("Esc menu open", mc.screen instanceof PauseScreen);
                    // Invite Friends was dropped: the slot is vanilla's Open to LAN again (D-60). 26.1 moved Open to LAN
                    // into its World Options screen, so there the slot is that button
                    //? if >=26.1 {
                    /*String lanKey = "options.worldOptions.button";
                    *///?} else {
                    String lanKey = "menu.shareToLan";
                    //?}
                    boolean lan = mc.screen != null && mc.screen.children().stream().anyMatch(c -> c instanceof net.minecraft.client.gui.components.AbstractWidget w
                        && w.getMessage().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc && tc.getKey().equals(lanKey)
                        && w.active);
                    check("the Esc menu has vanilla's Open to LAN, usable", lan);
                    shot("pause_menu");
                    mc.setScreen(new DrillScreen(mc.screen));
                    next(now);
                }
            }
            case 9 -> {
                if (t > 1.0) {
                    shot("drill_menu");
                    // Same path as the Restart button, minus the click
                    mc.getSingleplayerServer().execute(() -> {
                        DrillManager m = DrillManager.get();
                        if (m != null) {
                            m.restart(null);
                        }
                    });
                    mc.setScreen(null);
                    next(now);
                }
            }
            case 10 -> {
                WorldStore.Entry p = PracticeWorlds.playing();
                if (p != null && p.meta().recentScores.size() >= 2) {
                    check("restart ran a second time (" + p.meta().recentScores + ")", true);
                    // Advance first: leaving draws frames, which re-enter onFrame
                    next(now);
                    mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
                } else if (t > 15) {
                    check("restart ran a second time", false);
                    next(now);
                    mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
                }
            }
            case 11 -> {
                if (mc.screen instanceof PracticeScreen && mc.level == null) {
                    check("back on the Practice list after leaving", true);
                    WorldStore.Entry back = PracticeWorlds.store().get(world.id()).orElseThrow();
                    WorldMeta m = back.meta();
                    check("crystal.json saved: best " + m.bestScore + ", runs " + m.recentScores + ", playtime " + m.playtimeMs + " ms",
                        m.bestScore == 100 && m.recentScores.size() >= 2 && m.playtimeMs > 3000 && m.lastPlayed > 0);
                    check("save written into the world folder", Files.exists(back.dir().resolve("level.dat")));
                    world = back;
                    shot("practice_list_after");
                    PracticeWorlds.play(world, TitleScreen::new);
                    next(now);
                } else if (t > 30) {
                    check("back on the Practice list after leaving (screen " + mc.screen + ")", false);
                    next(now);
                }
            }
            case 12 -> {
                if (mc.player != null && mc.screen == null) {
                    check("existing world reopened", true);
                    next(now);
                } else if (t > 30) {
                    check("existing world reopened", false);
                    next(now);
                }
            }
            case 13 -> { if (t > 5.0) { next(now); mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE); } }
            case 14 -> {
                if (mc.screen instanceof PracticeScreen && mc.level == null) {
                    WorldStore store = PracticeWorlds.store();
                    try {
                        LOGGER.info("Crystal practice: duplicating, exporting, importing");
                        WorldStore.Entry copy = store.duplicate(store.get(world.id()).orElseThrow(), System.currentTimeMillis());
                        var zip = store.root().getParent().resolve("tmp").resolve("autopilot-export.zip");
                        Files.createDirectories(zip.getParent());
                        WorldZip.export(copy.dir(), zip);
                        WorldStore.Entry imported = store.importZip(zip, System.currentTimeMillis());
                        check("duplicate + export + import", Files.exists(imported.dir().resolve("level.dat")));
                        Files.deleteIfExists(zip);
                        WorldZip.deleteTree(copy.dir());
                        LOGGER.info("Crystal practice: moving the import to the Recycle Bin");
                        Trash.move(imported.dir());
                        check("delete moved the world to the Recycle Bin", !Files.exists(imported.dir()));
                    } catch (Exception e) {
                        LOGGER.error("Crystal practice check: file actions threw", e);
                        check("duplicate / export / import / recycle", false);
                    }
                    mc.setScreen(new PracticeScreen(new TitleScreen(), world.id()));
                    next(now);
                }
            }
            case 15 -> {
                if (t > 1.0) {
                    shot("practice_list_final");
                    results.forEach(LOGGER::info);
                    LOGGER.info("Crystal practice check: {} of {} passed",
                        results.stream().filter(r -> r.contains("PASS")).count(), results.size());
                    enabled = false;
                    mc.stop();
                }
            }
            default -> {}
        }
    }
}
