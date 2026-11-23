package dev.ranastudios.crystal.dev;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.boot.ModSync;
import dev.ranastudios.crystal.ui.ModList;
import dev.ranastudios.crystal.render.compat.SodiumCompat;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Dev-only (-Dcrystal.setupTest=true, run by tools/setup_test.py in a launcher-like production run,
 * M9 stage 1, D-61). At the title screen: every pack mod is loaded unless the player turned it off
 * or has their own copy; Sodium's patches are on exactly when Sodium is there; Mod Menu, when CC
 * added it, puts no button on the title screen. "Crystal setup check" lines; the driver checks the
 * downloads and restarts from the log.
 */
public final class SetupAutopilot {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean enabled = Boolean.getBoolean("crystal.setupTest");
    private static long since;
    private static final List<String> results = new ArrayList<>();

    private SetupAutopilot() {}

    private static void check(String what, boolean ok) {
        String line = "Crystal setup check: " + (ok ? "PASS " : "FAIL ") + what;
        results.add(line);
        LOGGER.info(line);
    }

    public static void onFrame() {
        if (!enabled) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.screen instanceof TitleScreen) || mc.getOverlay() != null) {
            return;
        }
        if (since == 0) {
            since = System.nanoTime();
            return;
        }
        if ((System.nanoTime() - since) / 1e9 < 2.0) {
            return;
        }
        enabled = false;
        ModSync.State state = ModSync.loadState();
        Set<String> missing = new TreeSet<>();
        Set<String> ours = new TreeSet<>();
        Set<String> theirs = new TreeSet<>();
        for (ModSync.PackMod m : ModSync.pack()) {
            boolean loaded = FabricLoader.getInstance().isModLoaded(m.id());
            if (state.off.contains(m.id())) {
                check(m.name() + " is off (removed by the player) and not loaded", !loaded);
                continue;
            }
            ModSync.Blocked why = state.blocked.get(m.id());
            if (why != null) {
                // Not added: Fabric would refuse it (D-63). The Mods screen shows the same reason
                ModList.Mod row = ModList.read().stream().filter(x -> x.id.equals(m.id())).findFirst().orElse(null);
                check(m.name() + " not added (" + why.kind() + " " + why.name() + ") and not loaded", !loaded);
                check(m.name() + " on the Mods screen: off, badge " + (row == null || row.clash == null ? "none" : row.clash.kind() + " " + row.clash.name())
                    + ", lock " + (row == null ? "?" : row.lock),
                    row != null && !row.on && row.clash != null && row.clash.kind().name().equals(why.kind()) && row.clash.name().equals(why.name())
                        && (row.lock == ModList.Lock.BLOCKED) == why.kind().equals("NEWER"));
                continue;
            }
            if (!loaded) {
                missing.add(m.id());
            } else if (state.installed.containsKey(m.id())) {
                ours.add(m.id());
            } else {
                theirs.add(m.id());
            }
        }
        check("every pack mod is loaded (CC's " + ours + ", the player's own " + theirs + ", missing " + missing + ")", missing.isEmpty());
        boolean sodium = FabricLoader.getInstance().isModLoaded("sodium");
        FabricLoader.getInstance().getModContainer("sodium").ifPresent(c -> LOGGER.info("Crystal setup: Sodium from {}", c.getOrigin()));
        check("Sodium's patches on exactly when Sodium is there (Sodium " + sodium + ", patches " + SodiumCompat.usable() + ")",
            sodium == SodiumCompat.usable());
        if (state.installed.containsKey("modmenu")) {
            Path cfg = FabricLoader.getInstance().getConfigDir().resolve("modmenu.json");
            boolean quiet = false;
            try {
                JsonObject o = JsonParser.parseString(Files.readString(cfg)).getAsJsonObject();
                quiet = !o.get("modify_title_screen").getAsBoolean() && !o.get("modify_game_menu").getAsBoolean() && !o.get("update_checker").getAsBoolean();
            } catch (Exception ignored) {
                // FAIL below
            }
            check("Mod Menu added by CC: its buttons and update checker are off in modmenu.json", quiet);
            boolean button = mc.screen.children().stream().anyMatch(c -> c instanceof AbstractWidget w
                && w.getMessage().getContents() instanceof TranslatableContents t && t.getKey().startsWith("modmenu."));
            check("no Mod Menu button on the title screen", !button);
        }
        Screenshot.grab(mc.gameDirectory, "crystal_setup_title.png", mc.getMainRenderTarget(), 1, msg -> {});
        LOGGER.info("Crystal setup check: {} of {} passed", results.stream().filter(r -> r.contains("PASS")).count(), results.size());
        mc.stop();
    }
}
