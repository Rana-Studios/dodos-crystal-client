package dev.ranastudios.crystal.dev;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.boot.ModSync;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.ui.ConfirmDialog;
import dev.ranastudios.crystal.ui.CrystalOptionsScreen;
import dev.ranastudios.crystal.ui.ModList;
import dev.ranastudios.crystal.ui.ModsScreen;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Dev-only (-Dcrystal.modsTest=true, run by tools/mods_test.py in a launcher-like production run,
 * M9 stage 2, D-62). Drives the Mods screen over five launches; the phase is kept in
 * {@code .crystal/mods-test-phase} because Restart now starts the next game outside Gradle.
 * "Crystal mods check" lines go to the log and to {@code mods-test.log} in the game folder.
 * <ol>
 *   <li>Sections, locks, badges, the folded Libraries, the gears; turn off Krypton (the first
 *       performance mod: a warning, and Test Mod needs it), Sodium off and on again, Cloth Config
 *       (More Culling needs it); Restart now.</li>
 *   <li>Started by the helper: those four are off and renamed; turn Test Mod and More Culling back
 *       on (each brings what it needs); Restart now.</li>
 *   <li>All back; turn Krypton off and press Done, then quit (no restart).</li>
 *   <li>Krypton was renamed when the game closed; its file is then deleted, and turning it on
 *       (with Test Mod) asks for a download; Restart now.</li>
 *   <li>Krypton downloaded again and loaded. Stage 3 (D-63): VulkanMod (a stand-in jar, off) shows
 *       "Doesn't work with Sodium"; switching it on asks to turn Sodium off, and both switch; Restart now.</li>
 *   <li>VulkanMod loaded, Sodium off ("Replaced by VulkanMod"); switching Sodium on asks to turn
 *       VulkanMod off; Restart now.</li>
 *   <li>Sodium back, VulkanMod off.</li>
 * </ol>
 */
public final class ModsAutopilot {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean enabled = Boolean.getBoolean("crystal.modsTest");
    private static long since;
    private static int phase;
    private static final List<Runnable> steps = new ArrayList<>();
    private static int next;
    private static long nextAt;
    private static int passed, total;
    /** Set by a step to run it again on the next turn (waiting for something). */
    private static boolean again;
    private static long waitingSince;

    private ModsAutopilot() {}

    private static Path dir() {
        return FabricLoader.getInstance().getGameDir();
    }

    private static void line(String text) {
        LOGGER.info(text);
        try {
            Files.writeString(dir().resolve("mods-test.log"), text + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignored) {
            // The game log has it too
        }
    }

    private static void check(String what, boolean ok) {
        total++;
        if (ok) {
            passed++;
        }
        line("Crystal mods check: " + (ok ? "PASS " : "FAIL ") + phase + ". " + what);
    }

    private static Minecraft mc() {
        return Minecraft.getInstance();
    }

    private static ModsScreen screen() {
        return mc().screen instanceof ModsScreen s ? s : null;
    }

    private static ModList.Mod mod(String id) {
        ModsScreen s = screen();
        return s == null ? null : s.testMods().stream().filter(m -> m.id.equals(id)).findFirst().orElse(null);
    }

    private static Set<String> section(ModList.Section sec) {
        return screen().testMods().stream().filter(m -> m.section == sec).map(m -> m.id).collect(Collectors.toCollection(java.util.TreeSet::new));
    }

    private static boolean loaded(String id) {
        return FabricLoader.getInstance().isModLoaded(id);
    }

    /** The file names in mods/ that start with {@code prefix}. */
    private static List<String> files(String prefix) {
        try (Stream<Path> s = Files.list(ModSync.modsDir())) {
            return s.map(p -> p.getFileName().toString()).filter(n -> n.toLowerCase().startsWith(prefix)).sorted().toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    private static void setPhase(int p) {
        try {
            Files.writeString(dir().resolve(".crystal").resolve("mods-test-phase"), Integer.toString(p));
        } catch (Exception e) {
            LOGGER.warn("phase", e);
        }
    }

    private static void click(String id, String what) {
        boolean ok = screen() != null && screen().testClick(id, what);
        if (!ok) {
            check("clicked " + what + " of " + id, false);
        }
    }

    private static void confirm(String what, Supplier<Boolean> expect) {
        boolean dialog = mc().screen instanceof ConfirmDialog;
        check(what, dialog && expect.get());
        if (mc().screen instanceof ConfirmDialog d) {
            d.testConfirm();
        }
    }

    /** Escape, like the player: some settings screens (Cloth Config's) only go back on the key or their buttons. */
    private static void escape(Screen s) {
        s.keyPressed(new net.minecraft.client.input.KeyEvent(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE, 0, 0));
        // Cloth Config asks "quit without saving?" (More Culling's screen counts as edited even untouched): Discard
        if (mc().screen instanceof net.minecraft.client.gui.screens.ConfirmScreen c) {
            line("Crystal mods: " + s.getClass().getSimpleName() + " asked to confirm quitting, pressing its first button");
            c.children().stream().filter(w -> w instanceof net.minecraft.client.gui.components.AbstractButton).findFirst()
                .map(w -> (net.minecraft.client.gui.components.AbstractButton) w)
                .ifPresent(btn -> c.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(btn.getX() + 2, btn.getY() + 2,
                    new net.minecraft.client.input.MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0)), false));
        }
    }

    private static void step(Runnable r) {
        steps.add(r);
    }

    private static void finish(boolean restart) {
        step(() -> {
            line("Crystal mods check: phase " + phase + " done, " + passed + " of " + total + " passed");
            if (restart) {
                screen().testRestart();
            } else {
                mc().stop();
            }
        });
    }

    public static void onFrame() {
        if (!enabled) {
            return;
        }
        Minecraft mc = mc();
        if (since == 0) {
            if (!(mc.screen instanceof TitleScreen) || mc.getOverlay() != null) {
                return;
            }
            since = System.nanoTime();
            return;
        }
        if (steps.isEmpty()) {
            if ((System.nanoTime() - since) / 1e9 < 2.0) {
                return;
            }
            try {
                Path f = dir().resolve(".crystal").resolve("mods-test-phase");
                phase = Files.exists(f) ? Integer.parseInt(Files.readString(f).strip()) : 1;
            } catch (Exception e) {
                phase = 1;
            }
            if (!CrystalMode.on()) {
                CrystalMode.toggle();
            }
            line("Crystal mods: phase " + phase);
            plan();
            nextAt = System.nanoTime();
        }
        if (next < steps.size() && System.nanoTime() >= nextAt) {
            try {
                again = false;
                steps.get(next++).run();
                if (again) {
                    next--;
                    if (waitingSince == 0) {
                        waitingSince = System.nanoTime();
                    } else if (System.nanoTime() - waitingSince > 90_000_000_000L) {
                        throw new IllegalStateException("waited 90 s");
                    }
                } else {
                    waitingSince = 0;
                }
            } catch (RuntimeException e) {
                LOGGER.error("Crystal mods test step failed", e);
                check("step " + next + " ran without an error (" + e + ")", false);
                line("Crystal mods check: phase " + phase + " done, " + passed + " of " + total + " passed");
                enabled = false;
                mc.stop();
                return;
            }
            nextAt = System.nanoTime() + 300_000_000L;
        }
    }

    private static void open() {
        step(() -> mc().setScreen(new ModsScreen(mc().screen instanceof TitleScreen t ? t : new TitleScreen())));
    }

    private static void plan() {
        String argfile = System.getenv("CRYSTAL_ARGFILE");
        switch (phase) {
            case 1 -> {
                open();
                step(() -> {
                    check("Performance: the 8 pack mods (" + section(ModList.Section.PERFORMANCE) + ")",
                        section(ModList.Section.PERFORMANCE).equals(Set.of("badoptimizations", "entityculling", "ferritecore", "immediatelyfast",
                            "krypton", "lithium", "moreculling", "sodium")));
                    check("Your mods: CC and Test Mod (" + section(ModList.Section.YOURS) + ")",
                        section(ModList.Section.YOURS).equals(Set.of("crystal", "testmod")));
                    check("Libraries: Fabric API, Cloth Config, Mod Menu (" + section(ModList.Section.LIBRARIES) + ")",
                        section(ModList.Section.LIBRARIES).equals(Set.of("cloth-config", "fabric-api", "modmenu")));
                    check("CC and Fabric API locked, the rest can be switched",
                        mod("crystal").lock == ModList.Lock.CRYSTAL && mod("fabric-api").lock == ModList.Lock.FABRIC_API
                            && screen().testMods().stream().filter(m -> !Set.of("crystal", "fabric-api").contains(m.id)).allMatch(ModList.Mod::toggleable));
                    check("badges: Krypton Bundled, Test Mod none", mod("krypton").badge == ModList.Badge.BUNDLED && mod("testmod").badge == ModList.Badge.NONE);
                    check("Libraries start folded, no banner", !screen().testLibrariesOpen() && screen().testChanges() == -1);
                    click("libraries", "header");
                });
                step(() -> {
                    check("a click on Libraries opens them", screen().testLibrariesOpen());
                    click("moreculling", "gear");
                });
                step(() -> {
                    Screen s = mc().screen;
                    check("More Culling's gear opens its settings through Mod Menu (" + (s == null ? null : s.getClass().getName()) + ")",
                        s != null && !(s instanceof ModsScreen) && !(s instanceof TitleScreen));
                    escape(s);
                });
                step(() -> {
                    check("its settings go back to the Mods screen", screen() != null);
                    click("sodium", "gear");
                });
                step(() -> {
                    Screen s = mc().screen;
                    check("Sodium's gear opens Sodium's own settings (" + (s == null ? null : s.getClass().getName()) + ")",
                        s != null && s.getClass().getName().contains("sodium"));
                    escape(s);
                });
                step(() -> click("crystal", "gear"));
                step(() -> {
                    check("CC's gear opens Crystal Options", mc().screen instanceof CrystalOptionsScreen);
                    escape(mc().screen);
                });
                step(() -> click("krypton", "switch"));
                step(() -> confirm("turning off Krypton asks: a performance mod, and Test Mod needs it", () -> true));
                step(() -> {
                    check("Krypton and Test Mod off, 2 changes", !mod("krypton").on && !mod("testmod").on && screen().testChanges() == 2);
                    check("their jars wait for the game to close (mods-pending.json)",
                        readPending().contains(files("krypton").get(0)) && readPending().contains("testmod.jar"));
                    click("sodium", "switch");
                });
                step(() -> {
                    check("Sodium off without asking again (the performance warning is once)", screen() != null && !mod("sodium").on
                        && screen().testChanges() == 3);
                    click("sodium", "switch");
                });
                step(() -> {
                    check("Sodium back on: nothing changes for it", mod("sodium").on && screen().testChanges() == 2
                        && !readPending().contains(files("sodium").get(0)));
                    click("cloth-config", "switch");
                });
                step(() -> confirm("turning off Cloth Config asks: More Culling needs it", () -> true));
                step(() -> {
                    check("Cloth Config and More Culling off, 4 changes", !mod("cloth-config").on && !mod("moreculling").on
                        && screen().testChanges() == 4);
                    // The top of the list for the screenshot, the mouse on the second Performance row
                    int w = mc().getWindow().getGuiScaledWidth();
                    screen().mouseScrolled(w / 2.0, 60, 0, 100);
                    ModsScreen.testMouse = new int[] {w / 2, 50 + 18 + 31 + 14};
                });
                step(() -> Screenshot.grab(mc().gameDirectory, "crystal_mods.png", mc().getMainRenderTarget(), 1, msg -> {}));
                step(() -> {
                    ModsScreen.testMouse = null;
                    setPhase(2);
                });
                finish(true);
            }
            case 2 -> {
                step(() -> {
                    check("started by the helper with an argfile, which is gone (" + argfile + ")",
                        argfile != null && !Files.exists(Path.of(argfile)) && System.getenv("CRYSTAL_RELAUNCHED") == null);
                    check("Krypton, Test Mod, Cloth Config, More Culling not loaded",
                        Stream.of("krypton", "testmod", "cloth-config", "moreculling").noneMatch(ModsAutopilot::loaded));
                    check("Sodium still loaded", loaded("sodium"));
                    check("their files end in .disabled (" + files("krypton") + files("testmod") + files("cloth") + files("moreculling") + ")",
                        Stream.of("krypton", "testmod", "cloth", "moreculling").allMatch(p -> files(p).size() == 1 && files(p).get(0).endsWith(".jar.disabled")));
                    check("nothing left waiting (mods-pending.json gone)", !Files.exists(dir().resolve(".crystal/mods-pending.json")));
                    ModSync.State st = ModSync.loadState();
                    check("the pack ones are off for CC, so nothing was downloaded again (" + st.off + ")",
                        st.off.containsAll(Set.of("krypton", "cloth-config", "moreculling")) && !st.off.contains("sodium"));
                });
                open();
                step(() -> {
                    check("the screen shows them off, no changes", !mod("krypton").on && !mod("testmod").on && screen().testChanges() == -1);
                    click("testmod", "switch");
                });
                step(() -> confirm("turning on Test Mod offers to turn on Krypton, which it needs", () -> true));
                step(() -> {
                    check("Test Mod and Krypton on now (renamed at once: not loaded), 2 changes",
                        mod("testmod").on && mod("krypton").on && files("testmod").equals(List.of("testmod.jar"))
                            && files("krypton").get(0).endsWith(".jar") && screen().testChanges() == 2);
                    click("moreculling", "switch");
                });
                step(() -> confirm("turning on More Culling offers Cloth Config", () -> true));
                step(() -> {
                    check("4 changes", mod("moreculling").on && mod("cloth-config").on && screen().testChanges() == 4);
                    click("testmod", "switch");
                });
                step(() -> {
                    check("Test Mod off again before a restart: renamed back at once, 3 changes",
                        !mod("testmod").on && files("testmod").equals(List.of("testmod.jar.disabled")) && screen().testChanges() == 3);
                    click("testmod", "switch");
                });
                step(() -> {
                    check("and on again", mod("testmod").on && screen().testChanges() == 4);
                    setPhase(3);
                });
                finish(true);
            }
            case 3 -> {
                step(() -> {
                    check("all four back and loaded", Stream.of("krypton", "testmod", "cloth-config", "moreculling").allMatch(ModsAutopilot::loaded));
                    check("no .disabled files left", Stream.of("krypton", "testmod", "cloth", "moreculling").allMatch(p -> files(p).size() == 1
                        && files(p).get(0).endsWith(".jar")));
                    check("CC's off list is empty again (" + ModSync.loadState().off + ")", ModSync.loadState().off.isEmpty());
                });
                open();
                step(() -> click("krypton", "switch"));
                step(() -> {
                    check("no performance warning the second time: only Test Mod is named", mc().screen instanceof ConfirmDialog);
                    if (mc().screen instanceof ConfirmDialog d) {
                        d.testConfirm();
                    }
                });
                step(() -> {
                    check("Krypton and Test Mod off, 2 changes", !mod("krypton").on && !mod("testmod").on && screen().testChanges() == 2);
                    setPhase(4);
                    screen().onClose(); // Done, then quit: no Restart now
                });
                step(() -> {
                    line("Crystal mods check: phase 3 done, " + passed + " of " + total + " passed");
                    mc().stop();
                });
            }
            case 4 -> {
                step(() -> {
                    check("not started by the helper this time", argfile == null);
                    check("Krypton and Test Mod renamed when the game closed", !loaded("krypton") && !loaded("testmod")
                        && files("krypton").get(0).endsWith(".jar.disabled") && files("testmod").equals(List.of("testmod.jar.disabled")));
                    try {
                        Files.delete(ModSync.modsDir().resolve(files("krypton").get(0)));
                    } catch (Exception e) {
                        check("deleted Krypton's file", false);
                    }
                });
                open();
                step(() -> {
                    ModList.Mod k = mod("krypton");
                    check("Krypton with no file: listed, off", k != null && k.file == null && !k.on);
                    click("testmod", "switch");
                });
                step(() -> confirm("turning on Test Mod offers Krypton, which has no file", () -> true));
                step(() -> check("Krypton downloads right away (Fabric would refuse Test Mod without it at the next start)",
                    screen().testBusy() || screen().testDownloadsStarted() == 1));
                step(() -> again = screen().testBusy());
                step(() -> {
                    ModList.Mod k = mod("krypton");
                    check("Krypton downloaded, recorded, and on with Test Mod: 2 changes (" + (k == null ? null : k.file) + ")",
                        k != null && k.on && k.file != null && k.file.endsWith(".jar") && mod("testmod").on
                            && ModSync.loadState().installed.containsKey("krypton") && screen().testChanges() == 2);
                    setPhase(5);
                });
                finish(true);
            }
            case 5 -> {
                step(() -> {
                    check("Krypton and Test Mod loaded, the helper's restart needed no download",
                        loaded("krypton") && loaded("testmod") && argfile != null && System.getenv("CRYSTAL_RELAUNCHED") == null);
                    // The player's own VulkanMod, switched off (a stand-in: only its fabric.mod.json)
                    try (var z = new java.util.zip.ZipOutputStream(Files.newOutputStream(ModSync.modsDir().resolve("vulkanmod-test.jar.disabled")))) {
                        z.putNextEntry(new java.util.zip.ZipEntry("fabric.mod.json"));
                        z.write("{\"schemaVersion\":1,\"id\":\"vulkanmod\",\"version\":\"0.5.5\",\"name\":\"VulkanMod\"}".getBytes(StandardCharsets.UTF_8));
                    } catch (Exception e) {
                        check("wrote the VulkanMod stand-in", false);
                    }
                });
                open();
                step(() -> {
                    ModList.Mod v = mod("vulkanmod");
                    check("VulkanMod off, badge \"Doesn't work with Sodium\", switch free (" + (v == null ? null : v.clash) + ")",
                        v != null && !v.on && v.clash != null && v.clash.kind() == dev.ranastudios.crystal.boot.ModClash.Kind.CLASH
                            && v.clash.name().equals("Sodium") && v.toggleable());
                    click("vulkanmod", "switch");
                });
                step(() -> confirm("turning VulkanMod on asks: \"VulkanMod can't run with Sodium. Turn Sodium off?\"",
                    () -> ((ConfirmDialog) mc().screen).testBody().contains("VulkanMod can't run with Sodium. Turn Sodium off?")));
                step(() -> {
                    ModList.Mod s = mod("sodium");
                    check("VulkanMod on, Sodium off with \"Replaced by VulkanMod\", 2 changes",
                        mod("vulkanmod").on && !s.on && s.clash != null && s.clash.kind() == dev.ranastudios.crystal.boot.ModClash.Kind.REPLACED
                            && screen().testChanges() == 2);
                    String p = readPending();
                    String sodium = files("sodium").get(0);
                    check("VulkanMod waits as .disabled and goes on after Sodium's rename (" + p.replace("\n", " ") + ")",
                        files("vulkanmod").equals(List.of("vulkanmod-test.jar.disabled")) && p.contains(sodium)
                            && p.indexOf(sodium) < p.indexOf("vulkanmod-test.jar.disabled"));
                    setPhase(6);
                });
                finish(true);
            }
            case 6 -> {
                step(() -> {
                    check("VulkanMod loaded, Sodium not, Sodium's file .disabled and off for CC",
                        loaded("vulkanmod") && !loaded("sodium") && files("sodium").get(0).endsWith(".jar.disabled")
                            && ModSync.loadState().off.contains("sodium"));
                });
                open();
                step(() -> {
                    ModList.Mod s = mod("sodium");
                    check("Sodium: \"Replaced by VulkanMod\", switch free", s != null && !s.on && s.clash != null
                        && s.clash.kind() == dev.ranastudios.crystal.boot.ModClash.Kind.REPLACED && s.clash.name().equals("VulkanMod") && s.toggleable());
                    screen().testShow("sodium");
                });
                step(() -> Screenshot.grab(mc().gameDirectory, "crystal_mods_clash.png", mc().getMainRenderTarget(), 1, msg -> {}));
                step(() -> click("sodium", "switch"));
                step(() -> Screenshot.grab(mc().gameDirectory, "crystal_mods_clash_ask.png", mc().getMainRenderTarget(), 1, msg -> {}));
                step(() -> confirm("turning Sodium on asks to turn VulkanMod off",
                    () -> ((ConfirmDialog) mc().screen).testBody().contains("Sodium can't run with VulkanMod. Turn VulkanMod off?")));
                step(() -> {
                    check("Sodium on, VulkanMod off, 2 changes", mod("sodium").on && !mod("vulkanmod").on && screen().testChanges() == 2);
                    setPhase(7);
                });
                finish(true);
            }
            case 7 -> step(() -> {
                check("Sodium loaded, VulkanMod not, its file .disabled, Sodium not off for CC",
                    loaded("sodium") && !loaded("vulkanmod") && files("vulkanmod").equals(List.of("vulkanmod-test.jar.disabled"))
                        && !ModSync.loadState().off.contains("sodium"));
                line("Crystal mods check: END " + passed + " of " + total + " passed");
                mc().stop();
            });
            default -> step(() -> mc().stop());
        }
    }

    private static String readPending() {
        try {
            return Files.readString(dir().resolve(".crystal/mods-pending.json"));
        } catch (Exception e) {
            return "";
        }
    }
}
