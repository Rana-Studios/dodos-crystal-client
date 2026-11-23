package dev.ranastudios.crystal.boot;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turning mods on and off from the Mods screen (M9 stage 2, D-62). A mod is off when its file in
 * {@code mods/} ends in {@code .jar.disabled} (Fabric skips it; the usual convention, so other
 * launchers show it as off too).
 * <ul>
 *   <li>A mod the game has loaded can't be renamed while it runs (Windows keeps the jar open), so
 *       turning it off is a rename that waits: listed in {@code .crystal/mods-pending.json} and
 *       done by the exit helper ({@link FileSwap}) once the game has closed.</li>
 *   <li>A file the game hasn't loaded is renamed at once (turning a mod on, or undoing a change
 *       made earlier in the same game).</li>
 *   <li>If the helper couldn't do a rename, the next launch does it before Minecraft starts and
 *       restarts once ({@link #leftovers}).</li>
 *   <li>A mod turned on in place of one it can't run with that is still running (D-63) waits too,
 *       listed after it: if its file went live first and the game were killed before the other's
 *       rename, both would be on and Fabric would refuse to start. The renames run in order and
 *       stop at the first that fails.</li>
 * </ul>
 * Pack mods also go in and out of ModSync's "off" list, so CC doesn't download one the player
 * turned off, and does download one they turned back on whose file is gone.
 */
public final class ModToggles {
    private static final Logger LOGGER = LogManager.getLogger("Crystal");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final String DISABLED = ".disabled";
    /** File names in mods/, renamed in this order when the game closes: a loaded jar to its .disabled name, or a .disabled file waiting to go on. */
    private static Map<String, String> pending;

    private ModToggles() {}

    private static Path listFile() {
        return ModSync.stateFile().resolveSibling("mods-pending.json");
    }

    /** Waiting renames, file name to file name (both in mods/). */
    public static synchronized Map<String, String> pending() {
        if (pending == null) {
            pending = new LinkedHashMap<>();
            Path f = listFile();
            if (Files.isRegularFile(f)) {
                try {
                    Map<String, String> m = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8),
                        new TypeToken<LinkedHashMap<String, String>>() {}.getType());
                    if (m != null) {
                        pending.putAll(m);
                    }
                } catch (IOException | RuntimeException e) {
                    LOGGER.warn("Crystal: unreadable {}, ignoring it", f, e);
                }
            }
        }
        return pending;
    }

    private static void savePending() {
        Path f = listFile();
        Path mods = ModSync.modsDir();
        Map<Path, Path> abs = new LinkedHashMap<>();
        pending.forEach((from, to) -> abs.put(mods.resolve(from), mods.resolve(to)));
        try {
            if (pending.isEmpty()) {
                Files.deleteIfExists(f);
            } else {
                Files.createDirectories(f.getParent());
                Files.writeString(f, GSON.toJson(pending));
            }
        } catch (IOException e) {
            LOGGER.warn("Crystal: couldn't save the Mods screen's changes", e);
        }
        FileSwap.setMoves(abs, f);
    }

    /**
     * Turns the mod in {@code file} (a name in mods/) off. {@code loaded}: the game is running it,
     * so the rename waits for the game to close. {@code packId}: a pack mod's id, or null.
     */
    public static synchronized void turnOff(String file, boolean loaded, String packId) throws IOException {
        Path mods = ModSync.modsDir();
        if (file != null && file.endsWith(DISABLED) && pending().remove(file) != null) {
            savePending(); // was waiting to go on: it stays off
        } else if (file != null && !file.endsWith(DISABLED)) {
            if (loaded) {
                pending().put(file, file + DISABLED);
                savePending();
            } else {
                Files.move(mods.resolve(file), mods.resolve(file + DISABLED));
            }
        }
        if (packId != null) {
            ModSync.State s = ModSync.loadState();
            s.off.add(packId);
            ModSync.saveState(s);
        }
    }

    /**
     * Turns the mod in {@code file} (a name in mods/, or null for a pack mod with no file) on.
     * {@code later}: it replaces a mod that is still running, so it goes on after that one's rename.
     */
    public static synchronized void turnOn(String file, String packId, boolean later) throws IOException {
        Path mods = ModSync.modsDir();
        if (file != null) {
            if (pending().remove(file) != null) {
                savePending(); // turned off earlier in this game, not renamed yet: nothing to do
            } else if (file.endsWith(DISABLED)) {
                String jar = file.substring(0, file.length() - DISABLED.length());
                if (Files.exists(mods.resolve(jar))) {
                    throw new IOException(jar + " is already there");
                }
                if (later) {
                    pending().put(file, jar);
                    savePending();
                } else {
                    Files.move(mods.resolve(file), mods.resolve(jar));
                }
            }
        }
        if (packId != null) {
            ModSync.State s = ModSync.loadState();
            s.off.remove(packId);
            if (file == null) {
                // Its file is gone: forget it, so ModSync downloads it again (the Mods screen
                // downloads it first, ModSync.downloadNow; this is the fallback)
                s.installed.remove(packId);
            }
            ModSync.saveState(s);
        }
    }

    /** True if {@code file} (a name in mods/) is a loaded mod waiting to be turned off. */
    public static synchronized boolean turningOff(String file) {
        return !file.endsWith(DISABLED) && pending().containsKey(file);
    }

    /** True if {@code file} (a {@code .disabled} name in mods/) waits to go on when the game closes. */
    public static synchronized boolean turningOn(String file) {
        return file.endsWith(DISABLED) && pending().containsKey(file);
    }

    /**
     * preLaunch: renames the exit helper didn't get to (the game was killed, say). True if one
     * was done, so the game restarts without that mod. One that still can't be done (Windows
     * keeps the loaded jar open) waits for this game's exit instead.
     */
    static boolean leftovers() {
        try {
            Map<String, String> p = pending();
            if (p.isEmpty()) {
                return false;
            }
            Path mods = ModSync.modsDir();
            boolean changed = false;
            for (var it = p.entrySet().iterator(); it.hasNext(); ) {
                var e = it.next();
                Path from = mods.resolve(e.getKey());
                if (!Files.exists(from)) {
                    it.remove();
                    continue;
                }
                try {
                    Files.move(from, mods.resolve(e.getValue()));
                    it.remove();
                    changed = true;
                    LOGGER.info("Crystal: renamed {} to {} (left over from the Mods screen)", e.getKey(), e.getValue());
                } catch (IOException ex) {
                    // The rest wait too: one may be a mod that can't run next to this one
                    LOGGER.warn("Crystal: {} is still in use, renaming it and the rest when the game closes", e.getKey());
                    break;
                }
            }
            synchronized (ModToggles.class) {
                savePending();
            }
            return changed;
        } catch (RuntimeException e) {
            LOGGER.error("Crystal: couldn't apply the Mods screen's changes", e);
            return false;
        }
    }
}
