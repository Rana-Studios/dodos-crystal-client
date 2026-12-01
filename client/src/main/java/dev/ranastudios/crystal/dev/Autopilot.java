package dev.ranastudios.crystal.dev;

import dev.ranastudios.crystal.compat.Mc;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.render.compat.sodium.TerrainSaturation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.NarratorStatus;
import net.minecraft.client.Options;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.sounds.SoundSource;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Dev-only self test, enabled with -Dcrystal.autopilot=true: screenshots the
 * title toggle, then (with -Dcrystal.bench=true) flies over a fixed-seed world
 * and measures frame time with terrain saturation 1.0 vs 0.25. Results go to
 * the log as "Crystal bench" lines and screenshots/crystal_*.png.
 */
public final class Autopilot {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String WORLD = "crystal-bench";
    private static final long SEED = 7_337_001L;
    private static final double LOAD_SECONDS = 25.0;
    private static final double WINDOW_SECONDS = 8.0;
    private static final double WARMUP_SECONDS = 1.0;
    private static final float[] SATURATIONS = {1.0f, 0.25f, 1.0f, 0.25f, 1.0f, 0.25f};

    private static boolean enabled;
    private static int step;
    private static long stepStart;
    private static long lastFrame;
    private static boolean warm;
    /** Title only: the crystal-mode start-up screen, shown by one resource reload (D-73). */
    private static boolean loadingShot;
    /** Title only: a shot halfway through the swipe into Practice (D-73); nanoTime it started, 0 = not yet. */
    private static long swipeAt;
    private static boolean swipeShot;
    private static long terrainCompleteSince;
    private static final List<Long> frames = new ArrayList<>();
    private static final List<String> results = new ArrayList<>();

    private Autopilot() {}

    public static void initIfRequested() {
        enabled = Boolean.getBoolean("crystal.autopilot");
    }

    /** Runs before Minecraft decides on the first screen, so the onboarding never shows. */
    public static void onOptionsLoaded(Options options) {
        if (Boolean.getBoolean("crystal.autopilot") || Boolean.getBoolean("crystal.practiceTest")
                || Boolean.getBoolean("crystal.delveTest") || Boolean.getBoolean("crystal.obiTest") || Boolean.getBoolean("crystal.freeplayTest") || Boolean.getBoolean("crystal.anchorTest") || Boolean.getBoolean("crystal.stage3Test") || Boolean.getBoolean("crystal.aiTest")
                || Boolean.getBoolean("crystal.kitTest") || Boolean.getBoolean("crystal.visualTest") || Boolean.getBoolean("crystal.mpTest")
                || Boolean.getBoolean("crystal.setupTest") || Boolean.getBoolean("crystal.modsTest")) {
            // A fresh run folder opens the accessibility onboarding, which blocks the
            // title screen and starts the narrator; skip it and mute the game
            options.onboardAccessibility = false;
            // The test window rarely has focus; a pause menu would end up in the measurement
            options.pauseOnLostFocus = false;
            options.narrator().set(NarratorStatus.OFF);
            options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
            options.tutorialStep = TutorialSteps.NONE;
            options.save();
        }
    }

    /** Called at the start of every frame. */
    public static void onFrame() {
        if (!enabled) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        if (lastFrame != 0) {
            frames.add(now - lastFrame);
        }
        lastFrame = now;
        double t = (now - stepStart) / 1e9;

        switch (step) {
            case 0 -> {
                if (mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
                    mc.options.enableVsync().set(false);
                    mc.options.framerateLimit().set(260);
                    if (CrystalMode.on()) {
                        CrystalMode.toggle();
                    }
                    next(now);
                }
            }
            case 1 -> {
                if (t > 3.0) { shot("title_off"); logTitleWidgets(mc, "vanilla"); CrystalMode.toggle(); next(now); }
            }
            case 2 -> { if (t > 0.15) { shot("title_mid"); next(now); } }
            case 3 -> {
                if (t > 1.2) {
                    shot("title_on");
                    logTitleWidgets(mc, "crystal");
                    if (!Boolean.getBoolean("crystal.bench")) {
                        mc.reloadResourcePacks();
                    }
                    next(now);
                }
            }
            case 4 -> {
                // Leave the title in crystal mode: the bench checks the restored state after restart
                if (!Boolean.getBoolean("crystal.bench")) {
                    if (!loadingShot && t > 0.4) {
                        loadingShot = true;
                        shot("loading");
                    }
                    // Screenshots save on another thread: give the last one time to land
                    if (t < 1.5 || mc.getOverlay() != null) {
                        return;
                    }
                    if (swipeAt == 0) {
                        swipeAt = now;
                        mc.setScreen(new dev.ranastudios.crystal.ui.PracticeScreen(mc.screen));
                        return;
                    }
                    double swipe = (now - swipeAt) / 1e9;
                    if (!swipeShot) {
                        if (swipe > 0.08) {
                            swipeShot = true;
                            shot("swipe");
                        }
                        return;
                    }
                    if (swipe < 1.5) {
                        return;
                    }
                    LOGGER.info("Crystal autopilot: title shots done");
                    mc.stop();
                    enabled = false;
                    return;
                }
                mc.options.renderDistance().set(12);
                Mc.hideGui(mc, true);
                // Advance first: opening a world draws frames, which re-enter onFrame
                next(now);
                if (mc.getLevelSource().levelExists(WORLD)) {
                    mc.createWorldOpenFlows().openWorld(WORLD, () -> mc.setScreen(new TitleScreen()));
                } else {
                    mc.createWorldOpenFlows().createFreshLevel(WORLD, MinecraftServer.DEMO_SETTINGS,
                        new WorldOptions(SEED, false, false), WorldPresets::createNormalWorldDimensions, mc.screen);
                }
            }
            case 5 -> {
                if (mc.player != null && mc.level != null && mc.screen == null) {
                    MinecraftServer server = mc.getSingleplayerServer();
                    var id = mc.player.getUUID();
                    server.execute(() -> {
                        ServerPlayer p = server.getPlayerList().getPlayer(id);
                        p.setGameMode(GameType.SPECTATOR);
                        p.teleportTo(0.5, 150.0, 0.5);
                    });
                    next(now);
                }
            }
            case 6 -> {
                hold(mc);
                // Measure only once every chunk in view is built, so the scene is identical across runs
                if (!dev.ranastudios.crystal.render.compat.SodiumCompat.usable()
                        || !dev.ranastudios.crystal.render.compat.sodium.SodiumTerrain.complete()) {
                    terrainCompleteSince = 0;
                } else if (terrainCompleteSince == 0) {
                    terrainCompleteSince = now;
                }
                if (t > LOAD_SECONDS && terrainCompleteSince != 0 && (now - terrainCompleteSince) / 1e9 > 5.0) {
                    TerrainSaturation.saturation = SATURATIONS[0];
                    TerrainGpuTimer.enabled = true;
                    frames.clear();
                    next(now);
                }
            }
            default -> {
                hold(mc);
                TerrainGpuTimer.poll();
                int window = step - 7;
                if (window >= SATURATIONS.length) {
                    finish(mc);
                    return;
                }
                // Drop the first second after a switch: the measured window is steady state only
                if (!warm && t > WARMUP_SECONDS) {
                    frames.clear();
                    TerrainGpuTimer.takeNanos();
                    warm = true;
                }
                if (t > WINDOW_SECONDS) {
                    record(SATURATIONS[window]);
                    if (window < 2) {
                        shot("terrain_sat_" + (int) (SATURATIONS[window] * 100));
                    }
                    if (window + 1 < SATURATIONS.length) {
                        TerrainSaturation.saturation = SATURATIONS[window + 1];
                    }
                    frames.clear();
                    next(now);
                }
            }
        }
    }

    private static void hold(Minecraft mc) {
        if (mc.player != null) {
            mc.player.setYRot(45.0f);
            mc.player.setXRot(25.0f);
        }
    }

    private static void record(float saturation) {
        long[] ns = frames.stream().mapToLong(Long::longValue).sorted().toArray();
        if (ns.length == 0) {
            return;
        }
        double avg = Arrays.stream(ns).average().orElse(0) / 1e6;
        double p99 = ns[Math.min(ns.length - 1, (int) (ns.length * 0.99))] / 1e6;
        double gpuTerrain = TerrainGpuTimer.takeNanos() / 1e6 / ns.length;
        String line = String.format(
            "Crystal bench: patched=%s sat=%.2f frames=%d frame avg=%.3f ms (%.0f fps) p99=%.3f ms, GPU terrain %.3f ms/frame",
            TerrainSaturation.patched(), saturation, ns.length, avg, 1000.0 / avg, p99, gpuTerrain);
        results.add(line);
        LOGGER.info(line);
    }

    private static void finish(Minecraft mc) {
        enabled = false;
        TerrainGpuTimer.enabled = false;
        results.forEach(LOGGER::info);
        TerrainSaturation.saturation = -1f;
        mc.stop();
    }

    private static void next(long now) {
        step++;
        warm = false;
        stepStart = now;
    }

    private static void shot(String name) {
        Minecraft mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, "crystal_" + name + ".png", mc.getMainRenderTarget(), 1, msg -> {});
    }

    /**
     * Every title widget: where it is and whether it shows, so other mods' buttons
     * (Essential, Mod Menu) are checked even when a box covers the screenshot.
     */
    private static void logTitleWidgets(Minecraft mc, String mode) {
        LOGGER.info("Crystal autopilot: {} title {}", mode, dev.ranastudios.crystal.ui.EssentialTitle.describe());
        java.util.Set<String> shown = new java.util.TreeSet<>();
        for (var child : mc.screen.children()) {
            if (child instanceof net.minecraft.client.gui.components.AbstractWidget w) {
                LOGGER.info("Crystal autopilot: {} title widget {} '{}' at {},{} {}", mode, w.getClass().getSimpleName(),
                    w.getMessage().getString(), w.getX(), w.getY(), w.visible ? "SHOWN" : "hidden");
                if (w.visible) {
                    shown.add(w.getMessage().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t
                        ? t.getKey() : w.getMessage().getString());
                }
            }
        }
        if ("crystal".equals(mode)) {
            // D-70: Practice, Multiplayer, Mods, the crystal button, Options and Quit; nothing else
            java.util.Set<String> want = new java.util.TreeSet<>(List.of("crystal.menu.practice", "menu.multiplayer", "crystal.menu.mods",
                "crystal.menu.toggle", "menu.options", "menu.quit"));
            LOGGER.info("Crystal autopilot check: {} crystal title shows only {} (shows {})", shown.equals(want) ? "PASS" : "FAIL", want, shown);
        }
    }
}
