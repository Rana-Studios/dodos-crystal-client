package dev.ranastudios.crystal.boot;

import net.fabricmc.loader.api.FabricLoader;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Work on the mods folder that has to wait until the game has closed (M9, D-61, D-62). Windows
 * won't rename or delete a mod jar the game has open, so a tiny helper ({@link FileSwapHelper},
 * only JDK classes, run from CC's own jar) is started as the game exits. It waits for the game
 * (and the fast-restart wrapper around it) to be gone, then:
 * <ul>
 *   <li>swaps in pack updates waiting as {@code <file>.crystal-next} (ModSync);</li>
 *   <li>renames mods the player turned off on the Mods screen to {@code .jar.disabled}, then
 *       deletes the list of them ({@link ModToggles});</li>
 *   <li>after Restart now, starts the game again with the same launch command.</li>
 * </ul>
 * Anything it couldn't do, the next launch tries again (ModSync, ModToggles.leftovers).
 */
public final class FileSwap {
    private static final Logger LOGGER = LogManager.getLogger("Crystal");
    private static final List<String[]> swaps = new ArrayList<>();
    private static final Map<Path, Path> moves = new LinkedHashMap<>();
    private static Path movesList;
    private static Path relaunch;
    private static boolean hooked;

    private FileSwap() {}

    /** Each swap: old jar, the waiting new file, its final name. */
    static synchronized void atExit(List<String[]> more) {
        swaps.addAll(more);
        hook();
    }

    /** The Mods screen's renames, replacing earlier ones; {@code list} is deleted once all are done. */
    static synchronized void setMoves(Map<Path, Path> renames, Path list) {
        moves.clear();
        moves.putAll(renames);
        movesList = list;
        hook();
    }

    /** Restart now: the helper starts the game again from this argfile once the renames are done. */
    static synchronized void relaunchFrom(Path argfile) {
        relaunch = argfile;
        hook();
    }

    /** True when a helper can run (a jar or classes folder to start it from, a java to run it). */
    static boolean available() {
        return java() != null && classpath() != null;
    }

    private static void hook() {
        if (!hooked) {
            hooked = true;
            Runtime.getRuntime().addShutdownHook(new Thread(FileSwap::start, "crystal-file-swap"));
        }
    }

    private static String java() {
        return ProcessHandle.current().info().command().orElse(null);
    }

    private static String classpath() {
        try {
            Path p = Path.of(FileSwapHelper.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (Files.exists(p)) {
                return p.toString();
            }
        } catch (Exception ignored) {
            // Below
        }
        return FabricLoader.getInstance().getModContainer("crystal")
            .flatMap(c -> c.getOrigin().getPaths().stream().findFirst()).filter(Files::exists).map(Path::toString).orElse(null);
    }

    private static synchronized void start() {
        if (swaps.isEmpty() && moves.isEmpty() && relaunch == null) {
            return;
        }
        String java = java();
        String cp = classpath();
        if (java == null || cp == null) {
            return; // the next launch tries again
        }
        try {
            StringBuilder ops = new StringBuilder();
            ops.append("wait\t").append(ProcessHandle.current().pid()).append('\n');
            if (System.getenv(FastRestart.ENV_CHILD) != null) {
                // The fast-restart wrapper has the same jars open and exits right after this process
                ProcessHandle.current().parent().ifPresent(p -> ops.append("wait\t").append(p.pid()).append('\n'));
            }
            for (String[] s : swaps) {
                ops.append("swap\t").append(String.join("\t", s)).append('\n');
            }
            moves.forEach((from, to) -> ops.append("move\t").append(from).append('\t').append(to).append('\n'));
            if (movesList != null) {
                ops.append("clear\t").append(movesList).append('\n');
            }
            if (relaunch != null) {
                ops.append("launch\t").append(java).append('\t').append(relaunch).append('\n');
            }
            Path tmp = FabricLoader.getInstance().getGameDir().resolve(".crystal").resolve("tmp");
            Files.createDirectories(tmp);
            Path file = Files.createTempFile(tmp, "exit", ".ops");
            Files.writeString(file, ops);
            new ProcessBuilder(java, "-cp", cp, FileSwapHelper.class.getName(), file.toString())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        } catch (Exception e) {
            LOGGER.warn("Crystal: couldn't start the exit helper", e);
        }
    }
}
