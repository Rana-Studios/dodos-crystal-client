package dev.ranastudios.crystal.dev;

import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.practice.WorldMeta;
import dev.ranastudios.crystal.practice.WorldStore;
import dev.ranastudios.crystal.practice.WorldZip;
import dev.ranastudios.crystal.ui.PracticeScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import org.slf4j.Logger;

/**
 * Dev-only (-Dcrystal.delveTest=true): opens a Delve practice world and runs
 * DelveSelfTest on its server, screenshots the charged anchor, then does the
 * same crystal in a Minecraft CPVP world to prove the rules stay in Delve.
 */
public final class DelveAutopilot {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean enabled = Boolean.getBoolean("crystal.delveTest");
    private static int step;
    private static long stepStart;

    private DelveAutopilot() {}

    private static void next(long now) {
        step++;
        stepStart = now;
    }

    private static WorldStore.Entry world(String name, String ruleset) {
        WorldStore store = PracticeWorlds.store();
        for (WorldStore.Entry e : store.list()) {
            if (e.meta().name.equals(name)) {
                WorldZip.deleteTree(e.dir());
            }
        }
        WorldMeta m = new WorldMeta();
        m.name = name;
        m.ruleset = ruleset;
        m.preset = "stand_still";
        m.settings.addProperty("duration", 60);
        return store.create(m, System.currentTimeMillis());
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
                    // The rules are tested on a bare player: the empty Delve kit, not the selected one (D-31)
                    dev.ranastudios.crystal.kits.KitLoader.store().get("delve_custom")
                        .ifPresent(dev.ranastudios.crystal.kits.KitLoader::select);
                    dev.ranastudios.crystal.kits.KitLoader.store().get("custom")
                        .ifPresent(dev.ranastudios.crystal.kits.KitLoader::select);
                    next(now);
                    PracticeWorlds.play(world("Autopilot Delve rules", WorldMeta.DELVE), TitleScreen::new);
                }
            }
            case 1 -> {
                // After the countdown: during it the player's hands are still (D-33)
                if (mc.player != null && mc.screen == null && t > 1.0
                        && dev.ranastudios.crystal.practice.PracticeSession.hud().phase() == dev.ranastudios.crystal.practice.PracticeSession.Phase.RUNNING) {
                    next(now);
                    mc.getSingleplayerServer().execute(() -> DelveSelfTest.startDelve(mc.getSingleplayerServer()));
                }
            }
            case 2 -> {
                if (DelveSelfTest.done) {
                    DelveSelfTest.done = false;
                    next(now);
                }
            }
            case 3 -> {
                if (t > 1.5) {
                    Screenshot.grab(mc.gameDirectory, "crystal_delve_anchor.png", mc.getMainRenderTarget(), 1, msg -> {});
                    next(now);
                }
            }
            case 4 -> {
                if (t > 0.5) {
                    next(now);
                    mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
                }
            }
            case 5 -> {
                if (mc.screen instanceof PracticeScreen && mc.level == null) {
                    next(now);
                    PracticeWorlds.play(world("Autopilot vanilla rules", WorldMeta.VANILLA), TitleScreen::new);
                }
            }
            case 6 -> {
                if (mc.player != null && mc.screen == null && t > 1.0
                        && dev.ranastudios.crystal.practice.PracticeSession.hud().phase() == dev.ranastudios.crystal.practice.PracticeSession.Phase.RUNNING) {
                    next(now);
                    mc.getSingleplayerServer().execute(() -> DelveSelfTest.startVanilla(mc.getSingleplayerServer()));
                }
            }
            case 7 -> {
                if (DelveSelfTest.done) {
                    LOGGER.info("Crystal delve check: run complete");
                    enabled = false;
                    // Back to the default selection for whoever plays next
                    dev.ranastudios.crystal.kits.KitLoader.store().get("delve").ifPresent(dev.ranastudios.crystal.kits.KitLoader::select);
                    dev.ranastudios.crystal.kits.KitLoader.store().get("tt").ifPresent(dev.ranastudios.crystal.kits.KitLoader::select);
                    mc.stop();
                }
            }
            default -> {}
        }
    }
}
