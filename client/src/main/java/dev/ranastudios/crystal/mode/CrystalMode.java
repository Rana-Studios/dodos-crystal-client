package dev.ranastudios.crystal.mode;

import com.mojang.blaze3d.platform.InputConstants;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.ui.anim.Spring;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Crystal mode on/off, its persisted state, and the shared spring that every
 * crystal-mode transition (title buttons, panorama) reads from.
 */
public final class CrystalMode {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int VERSION = 1;

    /** On-disk shape of .crystal/mode.json. */
    private static final class State {
        int version = VERSION;
        boolean on = false;
        /** Before M5; moved to config.json (Crystal Options) and only read to migrate. */
        int toggleKey = InputConstants.KEY_RSHIFT;
    }

    private static State state = new State();
    private static Spring spring = new Spring(0.0, Spring.TITLE_STIFFNESS, Spring.TITLE_DAMPING);
    private static long lastFrameNanos;

    private CrystalMode() {}

    public static Path dir() {
        return FabricLoader.getInstance().getGameDir().resolve(".crystal");
    }

    private static Path file() {
        return dir().resolve("mode.json");
    }

    public static void load() {
        Path file = file();
        if (Files.exists(file)) {
            try {
                State read = GSON.fromJson(Files.readString(file), State.class);
                if (read != null) {
                    state = read;
                }
            } catch (IOException | JsonParseException e) {
                LOGGER.warn("Crystal: unreadable {}, starting with crystal mode off", file, e);
            }
        }
        // Crystal Options: config.json, filled from mode.json's toggle key the first time
        CrystalConfig.load(dir().resolve("config.json"), v -> {
            if (state.toggleKey != InputConstants.KEY_RSHIFT) {
                v.addProperty(Settings.TOGGLE_KEY.id(), state.toggleKey);
            }
        });
        switch (CrystalConfig.s(Settings.START_MODE)) {
            case "on" -> state.on = true;
            case "off" -> state.on = false;
            default -> { }
        }
        spring = new Spring(state.on ? 1.0 : 0.0, Spring.TITLE_STIFFNESS, Spring.TITLE_DAMPING);
    }

    public static boolean on() {
        return state.on;
    }

    /** Rebound in Crystal Options; never a vanilla keybind, so it never shows in Controls. */
    public static int toggleKey() {
        return CrystalConfig.get(Settings.TOGGLE_KEY);
    }

    public static void toggle() {
        state.on = !state.on;
        spring.setTarget(state.on ? 1.0 : 0.0);
        save();
    }

    /** 0 = fully off, 1 = fully on. Advances the spring once per frame however often it is read. */
    public static float progress() {
        long now = System.nanoTime();
        if (lastFrameNanos != 0L) {
            spring.update((now - lastFrameNanos) / 1e9);
        }
        lastFrameNanos = now;
        return (float) spring.position();
    }

    public static boolean animating() {
        return spring.moving();
    }

    private static void save() {
        Path file = file();
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("mode.json.tmp");
            Files.writeString(tmp, GSON.toJson(state));
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOGGER.warn("Crystal: could not save {}", file, e);
        }
    }
}
