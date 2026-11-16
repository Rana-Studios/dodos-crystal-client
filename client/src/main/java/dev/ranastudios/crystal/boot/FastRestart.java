package dev.ranastudios.crystal.boot;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Restarts the game before its window opens when the mod set has to change
 * (first-launch downloads, Replaced by X, Mods screen toggles). preLaunch runs
 * after Fabric has picked the mods but before Minecraft starts, so the restart
 * costs one JVM + Fabric start and nothing on screen.
 *
 * The first process stays alive as a thin wrapper: launchers watch it, so it
 * waits for the new game process, shares its console, and exits with its code.
 */
public final class FastRestart implements PreLaunchEntrypoint {
    private static final Logger LOGGER = LogManager.getLogger("Crystal");
    private static final String ENV_CHILD = "CRYSTAL_RELAUNCHED";
    private static final String ENV_ARGFILE = "CRYSTAL_ARGFILE";
    private static final String ENV_T0 = "CRYSTAL_RELAUNCH_T0";
    private static final String KNOT_CLIENT = "net.fabricmc.loader.impl.launch.knot.KnotClient";

    @Override
    public void onPreLaunch() {
        Map<String, String> env = System.getenv();
        if (env.containsKey(ENV_CHILD)) {
            onChild(env);
            return;
        }
        // M0: the trigger is a dev flag; the mod sync (M6) decides this for real
        if (Boolean.getBoolean("crystal.testRelaunch")) {
            relaunch();
        }
    }

    private static void onChild(Map<String, String> env) {
        // The argfile can hold the session token: gone as soon as the JVM has read it
        Optional.ofNullable(env.get(ENV_ARGFILE)).ifPresent(f -> deleteQuietly(Path.of(f)));
        // If the launcher kills the wrapper, the game goes with it, like vanilla. Polled on our
        // own thread: ProcessHandle.onExit runs on the JDK's tiny-stack reaper thread, which
        // overflows when Knot loads classes on it
        ProcessHandle.current().parent().ifPresent(parent -> {
            Thread watch = new Thread(() -> {
                while (parent.isAlive()) {
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                Runtime.getRuntime().halt(1);
            }, "crystal-wrapper-watch");
            watch.setDaemon(true);
            watch.start();
        });
        long t0 = Long.parseLong(env.getOrDefault(ENV_T0, "0"));
        long jvmUp = System.currentTimeMillis() - ManagementFactory.getRuntimeMXBean().getStartTime();
        LOGGER.info("Crystal fast restart: +{} ms (new JVM to preLaunch {} ms)",
            t0 == 0 ? -1 : System.currentTimeMillis() - t0, jvmUp);
    }

    private static void relaunch() {
        long t0 = System.currentTimeMillis();
        Path argfile = null;
        try {
            List<String> args = childArguments();
            Path tmp = FabricLoader.getInstance().getGameDir().resolve(".crystal").resolve("tmp");
            Files.createDirectories(tmp);
            argfile = Files.createTempFile(tmp, "relaunch", ".args");
            ownerOnly(argfile);
            Files.writeString(argfile, toArgfile(args));

            String java = ProcessHandle.current().info().command().orElseThrow(() -> new IOException("no java path"));
            ProcessBuilder pb = new ProcessBuilder(java, "@" + argfile).inheritIO();
            pb.environment().put(ENV_CHILD, "1");
            pb.environment().put(ENV_ARGFILE, argfile.toString());
            pb.environment().put(ENV_T0, Long.toString(t0));

            LOGGER.info("Crystal: mod set changed, restarting before the window opens (this JVM took {} ms to get here)",
                t0 - ManagementFactory.getRuntimeMXBean().getStartTime());
            // Release latest.log so the new process can rotate it (Windows locks open files)
            LogManager.shutdown();
            Process child = pb.start();
            Runtime.getRuntime().addShutdownHook(new Thread(child::destroy, "crystal-relaunch-kill"));
            System.gc();
            int code = child.waitFor();
            deleteQuietly(argfile);
            System.exit(code);
        } catch (IOException | RuntimeException e) {
            // Never block the launch: carry on in this process with the old mod set
            if (argfile != null) {
                deleteQuietly(argfile);
            }
            LOGGER.error("Crystal: fast restart failed, continuing without it", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.exit(1);
        }
    }

    /**
     * Same JVM flags, classpath and game arguments, but always started through
     * Knot: launchers that wrap the game (Prism reads its launch script from
     * stdin) would hang if re-entered through their own main class.
     */
    static List<String> childArguments() {
        List<String> args = new ArrayList<>();
        List<String> jvm = ManagementFactory.getRuntimeMXBean().getInputArguments();
        for (String a : jvm) {
            // A second debugger on the same port would fail to bind
            if (!a.startsWith("-agentlib:jdwp") && !a.startsWith("-Xrunjdwp")) {
                args.add(a);
            }
        }
        // Properties set at runtime by a launcher wrapper (dev launch injector) aren't in the input args
        System.getProperties().forEach((k, v) -> {
            String key = k.toString();
            if ((key.startsWith("fabric.") || key.startsWith("log4j")) && jvm.stream().noneMatch(a -> a.startsWith("-D" + key + "="))) {
                args.add("-D" + key + "=" + v);
            }
        });
        args.add("-cp");
        args.add(System.getProperty("java.class.path"));
        args.add(KNOT_CLIENT);
        args.addAll(List.of(FabricLoader.getInstance().getLaunchArguments(false)));
        return args;
    }

    /** Java argfile syntax: every argument quoted, backslash and quote escaped. */
    static String toArgfile(List<String> args) {
        StringBuilder sb = new StringBuilder();
        for (String a : args) {
            sb.append('"').append(a.replace("\\", "\\\\").replace("\"", "\\\"")).append("\"\n");
        }
        return sb.toString();
    }

    private static void ownerOnly(Path file) {
        var f = file.toFile();
        f.setReadable(false, false);
        f.setWritable(false, false);
        f.setReadable(true, true);
        f.setWritable(true, true);
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // The parent retries after the child exits
        }
    }
}
